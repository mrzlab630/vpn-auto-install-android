#!/usr/bin/env bash
set -Eeuo pipefail
umask 077
export LC_ALL=C
stage=preflight
workdir=
backup_path=
candidate=
service=xray.service
binary=/usr/local/bin/xray
config_dir=/usr/local/etc/xray
dropins=/etc/systemd/system/xray.service.d
dropin=$dropins/99-vless.conf
bbr_file=/etc/sysctl.d/99-xray-vless.conf
# ___HY2_COMMON___

# All messages are fixed literals. Never include a command, config, or service journal.
reject() {
    trap - ERR
    printf '\n___HY2_RESULT_BEGIN___\n'
    printf '{"ok":false,"stage":"%s","message":"%s","backup_path":"%s"}\n' \
        "$stage" "$1" "$backup_path"
    printf '___HY2_RESULT_END___\n'
    exit 1
}
trap 'reject "Ошибка выполнения команды на сервере."' ERR

check_dropin() {
    [[ ! -e $dropins || -d $dropins ]] && can_install_file "$dropin" ||
        reject "Нельзя заменить xray.service.d/99-vless.conf: чужой файл или ссылка."
}

preflight() {
    require_root
    preflight_os check_disk
}

listening() {
    ss -H -tlnp 2>/dev/null | awk -v port="$1" '
        $4 ~ (":" port "$") && /"xray",/ {found=1}
        END {exit !found}'
}

xray_version() {
    local version
    version=$("$binary" version 2>/dev/null | awk 'NR==1 && $1=="Xray" {print $2}') || version=
    [[ $version =~ ^[0-9a-zA-Z._+-]{1,32}$ ]] || version=
    printf '%s' "$version"
}

# SSH check, status and removal are streamed over stdin without an upload.
if [[ ${1:-} == --check && $# == 1 ]]; then
    preflight
    printf '___HY2_RESULT_BEGIN___\n{"ok":true}\n___HY2_RESULT_END___\n'
    exit 0
fi

if [[ ${1:-} == --status && $# -le 2 ]]; then
    stage=status
    preflight
    port=${2-443}
    valid_port "$port" || reject "Неверный порт TCP."
    active=false
    listening=false
    if systemctl is-active --quiet "$service"; then active=true; fi
    if listening "$port"; then listening=true; fi
    printf '___HY2_RESULT_BEGIN___\n'
    printf '{"ok":true,"active":%s,"listening":%s,"port_hopping":false,"version":"%s"}\n' \
        "$active" "$listening" "$(xray_version)"
    printf '___HY2_RESULT_END___\n'
    exit 0
fi

if [[ ${1:-} == --uninstall && $# == 1 ]]; then
    stage=uninstall
    preflight
    [[ ! -L $config_dir ]] || reject "Каталог Xray не должен быть ссылкой."
    if systemctl cat "$service" >/dev/null 2>&1 || systemctl is-active --quiet "$service"; then
        systemctl disable --now "$service"
    fi
    rm -rf -- /usr/local/etc/xray /usr/local/bin/xray \
        /etc/systemd/system/xray.service /etc/systemd/system/xray@.service
    if is_managed "$dropin"; then rm -f -- "$dropin"; fi
    rmdir -- "$dropins" 2>/dev/null || true
    if is_managed "$bbr_file"; then rm -f -- "$bbr_file"; fi
    systemctl daemon-reload
    printf '___HY2_RESULT_BEGIN___\n{"ok":true,"removed":true}\n___HY2_RESULT_END___\n'
    exit 0
fi

prepare_staging remote_install_xray.sh config.json '' "$@"

LISTEN_PORT=
REINSTALL=
REALITY_DEST=
REALITY_DEST_PORT=
REALITY_SNI=
while IFS= read -r entry || [[ -n $entry ]]; do
    [[ $entry =~ ^([A-Z_]+)=([a-zA-Z0-9.-]+)$ ]] || reject "Ошибка формата install.env."
    key=${BASH_REMATCH[1]}
    value=${BASH_REMATCH[2]}
    case "$key" in
        LISTEN_PORT)
            [[ -z $LISTEN_PORT ]] && valid_port "$value" || reject "Неверный порт TCP."
            LISTEN_PORT=$value ;;
        REALITY_DEST)
            [[ -z $REALITY_DEST ]] && valid_dns "$value" || reject "Неверная цель REALITY."
            REALITY_DEST=$value ;;
        REALITY_DEST_PORT)
            [[ -z $REALITY_DEST_PORT ]] && valid_port "$value" || reject "Неверный порт REALITY."
            REALITY_DEST_PORT=$value ;;
        REALITY_SNI)
            [[ -z $REALITY_SNI ]] && valid_dns "$value" || reject "Неверный SNI REALITY."
            REALITY_SNI=$value ;;
        REINSTALL)
            [[ -z $REINSTALL && $value =~ ^[01]$ ]] || reject "Неверный флаг переустановки."
            REINSTALL=$value ;;
        *) reject "Неизвестный параметр install.env." ;;
    esac
done < install.env
[[ -n $LISTEN_PORT && -n $REINSTALL && -n $REALITY_DEST && -n $REALITY_DEST_PORT &&
    -n $REALITY_SNI ]] || reject "Не все параметры install.env переданы."

check_dropin
[[ ! -L $config_dir && ! -L $config_dir/config.json ]] ||
    reject "Каталог и конфигурация Xray не должны быть ссылками."
if [[ -e $config_dir/config.json ]]; then
    [[ $REINSTALL == 1 ]] || reject "Xray уже установлен. Включите переустановку с резервной копией."
    candidate="/usr/local/etc/xray.bak.$(date -u +%Y%m%dT%H%M%SZ)"
    [[ ! -e $candidate && ! -L $candidate ]] || reject "Резервная копия уже существует."
fi
check_port TCP "$LISTEN_PORT" xray
if [[ $REINSTALL != 1 ]] && systemctl is-active --quiet "$service"; then
    reject "Xray уже запущен. Включите переустановку."
fi
stage=packages
printf '[STEP 2/6] Системные пакеты и проверка сайта REALITY с VPS\n'
apt_install --no-install-recommends curl ca-certificates unzip iproute2 openssl

stage=reality
timeout 12 openssl s_client -connect "$REALITY_DEST:$REALITY_DEST_PORT" \
    -servername "$REALITY_SNI" -verify_hostname "$REALITY_SNI" -verify_return_error \
    -tls1_3 -alpn h2 </dev/null 2>/dev/null |
    awk '/^New, TLSv1\.3, Cipher is [^ (]/ {tls=1}
         /^ALPN protocol: h2$/ {h2=1}
         END {exit !(tls && h2)}' ||
    reject "С VPS не удалось проверить сертификат, TLS 1.3 и ALPN h2 сайта REALITY. Проверьте цель и SNI."

# The official installer may restart an already running instance.
stage=preflight
if systemctl is-active --quiet "$service"; then
    [[ $REINSTALL == 1 ]] || reject "Xray уже запущен. Включите переустановку."
    systemctl stop "$service"
fi
if [[ -n $candidate ]]; then
    chmod 700 "$config_dir"
    mv -T -- "$config_dir" "$candidate"
    backup_path=$candidate
    printf 'Резервная копия: %s\n' "$backup_path"
fi

stage=install
printf '[STEP 3/6] Установка Xray-core\n'
curl -fsSL --proto '=https' --proto-redir '=https' --retry 3 --max-time 120 \
    https://github.com/XTLS/Xray-install/raw/main/install-release.sh -o install-release.sh
bash install-release.sh install --without-geodata </dev/null >/dev/null 2>&1 ||
    reject "Официальный установщик Xray завершился с ошибкой."

stage=config
printf '[STEP 4/6] Конфигурация VLESS + REALITY\n'
install -d -o root -g root -m 700 "$config_dir"
install -o root -g root -m 600 config.json /usr/local/etc/xray/config.json
"$binary" run -test -config /usr/local/etc/xray/config.json >/dev/null 2>&1 ||
    reject "Xray отклонил конфигурацию. Служба не перезапущена."

# Pin the unit even if the vendor installer kept a prior unprivileged user.
check_dropin
[[ -d $dropins ]] || install -d -m 755 "$dropins"
cat > vless.conf <<UNIT
$managed_marker
[Service]
User=root
Group=root
ExecStart=
ExecStart=/usr/local/bin/xray run -config /usr/local/etc/xray/config.json
CapabilityBoundingSet=
CapabilityBoundingSet=CAP_NET_BIND_SERVICE
AmbientCapabilities=
NoNewPrivileges=true
LimitCORE=0
LimitNOFILE=65536
UNIT
install -T -o root -g root -m 644 vless.conf "$dropin"

stage=network
printf '[STEP 5/6] TCP BBR и файрвол\n'
install_bbr_sysctl "$bbr_file"
if command -v ufw >/dev/null && ufw status | grep '^Status: active' >/dev/null; then
    ufw allow "$LISTEN_PORT/tcp"
fi

stage=verify
printf '[STEP 6/6] Запуск и проверка службы Xray\n'
systemctl daemon-reload
systemctl enable "$service"
systemctl restart "$service"
ready=false
for attempt in {1..8}; do
    sleep 1
    if systemctl is-active --quiet "$service" && listening "$LISTEN_PORT"; then
        ready=true
        break
    fi
done
[[ $ready == true ]] || reject "Xray не открыл порт TCP за 8 секунд."
read_public_ip
printf '\n___HY2_RESULT_BEGIN___\n'
printf '{"ok":true,"version":"%s","backup_path":"%s","public_ip":"%s"}\n' \
    "$(xray_version)" "$backup_path" "$public_ip"
printf '___HY2_RESULT_END___\n'
