#!/usr/bin/env bash
set -Eeuo pipefail
umask 077
export LC_ALL=C
stage=preflight
workdir=
backup_path=
service=naiveproxy.service
unit=/etc/systemd/system/naiveproxy.service
binary=/usr/local/bin/naive-caddy
config_dir=/etc/naiveproxy
state_dir=/var/lib/naiveproxy
site_dir=/var/www/naiveproxy
site_file=/var/www/naiveproxy/index.html
bbr_file=/etc/sysctl.d/99-naiveproxy-bbr.conf
# ___HY2_COMMON___

# Only fixed messages: Caddy diagnostics and service logs may contain credentials.
reject() {
    trap - ERR
    printf '\n___HY2_RESULT_BEGIN___\n'
    printf '{"ok":false,"stage":"%s","message":"%s","backup_path":"%s"}\n' \
        "$stage" "$1" "$backup_path"
    printf '___HY2_RESULT_END___\n'
    exit 1
}
trap 'reject "Ошибка выполнения команды на сервере."' ERR

preflight() {
    require_root
    [[ $(uname -m) == x86_64 ]] || reject "Для NaiveProxy требуется сервер x86_64."
    preflight_os check_disk
}

check_unit() {
    local fragment
    can_install_file "$unit" || reject "Нельзя заменить naiveproxy.service: чужой файл или ссылка."
    # Do not shadow a vendor unit under another systemd search path.
    fragment=$(systemctl show -p FragmentPath --value "$service" 2>/dev/null) || fragment=
    [[ -z $fragment || $fragment == "$unit" ]] ||
        reject "Служба naiveproxy.service установлена в другом каталоге."
}

check_paths() {
    check_unit
    [[ ! -L $config_dir && ( ! -e $config_dir || -d $config_dir ) &&
       ! -L $config_dir/config.json && ( ! -e $config_dir/config.json || -f $config_dir/config.json ) &&
       ! -L $state_dir && ( ! -e $state_dir || -d $state_dir ) ]] ||
        reject "Проверьте каталоги и конфигурацию NaiveProxy: ссылки недопустимы."
    [[ ! -L $site_dir && ( ! -e $site_dir || -d $site_dir ) &&
       ! -L $site_file && ( ! -e $site_file || -f $site_file ) ]] ||
        reject "Проверьте каталог сайта и index.html: ссылки недопустимы."
    [[ ! -L $binary && ( ! -e $binary || -f $binary ) ]] ||
        reject "Файл naive-caddy не должен быть ссылкой или каталогом."
}

socket_open() {
    ss -H "$1" 2>/dev/null | awk -v port="$2" '
        $4 ~ (":" port "$") && /"naive-caddy",/ {found=1}
        END {exit !found}'
}

listening() {
    socket_open -tlnp "$1" && { [[ $2 == https ]] || socket_open -ulnp "$1"; }
}

caddy_version() {
    local version
    [[ -x $binary && ! -L $binary ]] || return 0
    version=$("$binary" version 2>/dev/null | awk 'NR==1 {print $1}') || version=
    [[ $version =~ ^[0-9a-zA-Z._+-]{1,32}$ ]] || version=
    printf '%s' "$version"
}

# SSH check, status and removal are streamed over stdin without an upload.
if [[ ${1:-} == --check && $# == 1 ]]; then
    preflight
    printf '___HY2_RESULT_BEGIN___\n{"ok":true}\n___HY2_RESULT_END___\n'
    exit 0
fi

if [[ ${1:-} == --status && ( $# == 2 || $# == 3 ) ]]; then
    stage=status
    preflight
    port=$2
    transport=${3-https}
    valid_port "$port" 80 || reject "Неверный порт NaiveProxy."
    [[ $transport == https || $transport == quic ]] || reject "Неверный транспорт NaiveProxy."
    active=false
    listening=false
    if systemctl is-active --quiet "$service"; then active=true; fi
    if listening "$port" "$transport"; then listening=true; fi
    printf '___HY2_RESULT_BEGIN___\n'
    printf '{"ok":true,"active":%s,"listening":%s,"port_hopping":false,"version":"%s"}\n' \
        "$active" "$listening" "$(caddy_version)"
    printf '___HY2_RESULT_END___\n'
    exit 0
fi

if [[ ${1:-} == --uninstall && $# == 1 ]]; then
    stage=uninstall
    preflight
    check_paths
    if is_managed "$unit"; then
        systemctl disable --now "$service"
        rm -f -- "$unit"
    elif systemctl is-active --quiet "$service"; then
        reject "Запущенная служба NaiveProxy не принадлежит установщику."
    fi
    rm -f -- /usr/local/bin/naive-caddy
    rm -rf -- /etc/naiveproxy /var/lib/naiveproxy "$site_dir"
    if is_managed "$bbr_file"; then rm -f -- "$bbr_file"; fi
    systemctl daemon-reload
    printf '___HY2_RESULT_BEGIN___\n{"ok":true,"removed":true}\n___HY2_RESULT_END___\n'
    exit 0
fi

prepare_staging remote_install_naive.sh config.json index.html "$@"

LISTEN_PORT=
DOMAIN=
TRANSPORT=
CAMOUFLAGE=
REINSTALL=
while IFS= read -r entry || [[ -n $entry ]]; do
    [[ $entry =~ ^([A-Z_]+)=([a-zA-Z0-9._-]+)$ ]] || reject "Ошибка формата install.env."
    key=${BASH_REMATCH[1]}
    value=${BASH_REMATCH[2]}
    case "$key" in
        LISTEN_PORT)
            [[ -z $LISTEN_PORT ]] && valid_port "$value" 80 || reject "Неверный порт NaiveProxy."
            LISTEN_PORT=$value ;;
        DOMAIN)
            [[ -z $DOMAIN ]] && valid_dns "$value" || reject "Неверное имя DNS для ACME."
            DOMAIN=$value ;;
        TRANSPORT)
            [[ -z $TRANSPORT && ( $value == https || $value == quic ) ]] ||
                reject "Неверный транспорт NaiveProxy."
            TRANSPORT=$value ;;
        CAMOUFLAGE)
            [[ -z $CAMOUFLAGE && ( $value == static || $value == reverse_proxy ) ]] ||
                reject "Неверный режим маскировки NaiveProxy."
            CAMOUFLAGE=$value ;;
        REINSTALL)
            [[ -z $REINSTALL && $value =~ ^[01]$ ]] || reject "Неверный флаг переустановки."
            REINSTALL=$value ;;
        *) reject "Неизвестный параметр install.env." ;;
    esac
done < install.env
[[ -n $LISTEN_PORT && -n $DOMAIN && -n $TRANSPORT && -n $CAMOUFLAGE && -n $REINSTALL ]] ||
    reject "Не все параметры install.env переданы."
if [[ $CAMOUFLAGE == static ]]; then
    check_upload index.html
fi

check_paths
[[ ! -e $config_dir/config.json || $REINSTALL == 1 ]] ||
    reject "NaiveProxy уже установлен. Включите переустановку с резервной копией."
candidate=
if [[ -d $config_dir && $REINSTALL == 1 ]]; then
    candidate="/etc/naiveproxy.bak.$(date -u +%Y%m%dT%H%M%SZ)"
    [[ ! -e $candidate && ! -L $candidate ]] || reject "Резервная копия уже существует."
fi
check_port TCP "$LISTEN_PORT" naive-caddy
check_port TCP 80 naive-caddy
if [[ $TRANSPORT == quic ]]; then check_port UDP "$LISTEN_PORT" naive-caddy; fi
if systemctl is-active --quiet "$service"; then
    [[ $REINSTALL == 1 ]] || reject "NaiveProxy уже запущен. Включите переустановку."
    systemctl stop "$service"
fi
if [[ -n $candidate ]]; then
    chmod 700 "$config_dir"
    mv -T -- "$config_dir" "$candidate"
    backup_path=$candidate
    printf 'Резервная копия: %s\n' "$backup_path"
fi

stage=packages
printf '[STEP 2/6] Системные пакеты\n'
apt_install --no-install-recommends curl ca-certificates tar xz-utils iproute2 openssl

stage=install
printf '[STEP 3/6] Установка Caddy NaiveProxy\n'
curl -fsSL --proto '=https' --proto-redir '=https' --retry 3 --max-time 120 \
    https://github.com/klzgrad/forwardproxy/releases/latest/download/caddy-forwardproxy-naive.tar.xz \
    -o caddy.tar.xz
# Stream only this member into a private file; never recreate paths or links from the archive.
tar -xJOf caddy.tar.xz --no-recursion -- caddy-forwardproxy-naive/caddy > naive-caddy
[[ -s naive-caddy ]] || reject "В архиве отсутствует бинарный файл Caddy."
install -T -o root -g root -m 755 naive-caddy "$binary"
version=$(caddy_version)
[[ -n $version ]] || reject "Не удалось определить версию Caddy."
"$binary" list-modules 2>/dev/null | grep -Fx 'http.handlers.forward_proxy' >/dev/null ||
    reject "В Caddy нет модуля forward_proxy."

stage=config
printf '[STEP 4/6] Конфигурация NaiveProxy и службы\n'
check_paths
install -d -o root -g root -m 700 "$config_dir" "$state_dir"
install -T -o root -g root -m 600 config.json /etc/naiveproxy/config.json
if [[ $CAMOUFLAGE == static ]]; then
    install -d -o root -g root -m 755 "$site_dir"
    install -T -o root -g root -m 644 index.html "$site_file"
elif [[ $REINSTALL == 1 ]]; then
    rm -rf -- "$site_dir"
fi
HOME="$state_dir" XDG_DATA_HOME="$state_dir" XDG_CONFIG_HOME="$state_dir" \
    "$binary" validate --config /etc/naiveproxy/config.json >/dev/null 2>&1 ||
    reject "Caddy отклонил конфигурацию. Служба не перезапущена."
cat > naiveproxy.service <<UNIT
$managed_marker
[Unit]
Description=NaiveProxy (Caddy)
After=network-online.target
Wants=network-online.target

[Service]
User=root
Group=root
Environment=HOME=/var/lib/naiveproxy
Environment=XDG_DATA_HOME=/var/lib/naiveproxy
Environment=XDG_CONFIG_HOME=/var/lib/naiveproxy
Environment=XDG_CACHE_HOME=/var/lib/naiveproxy
ExecStart=/usr/local/bin/naive-caddy run --config /etc/naiveproxy/config.json
Restart=on-failure
UMask=0077
CapabilityBoundingSet=CAP_NET_BIND_SERVICE
AmbientCapabilities=
NoNewPrivileges=true
LimitCORE=0
LimitNOFILE=65536
PrivateTmp=true
ProtectHome=true
ProtectSystem=strict
ReadWritePaths=/var/lib/naiveproxy

[Install]
WantedBy=multi-user.target
UNIT
check_unit
install -T -o root -g root -m 644 naiveproxy.service "$unit"

stage=network
printf '[STEP 5/6] TCP BBR и файрвол\n'
install_bbr_sysctl "$bbr_file" "$TRANSPORT"
if command -v ufw >/dev/null && ufw status | grep '^Status: active' >/dev/null; then
    ufw allow "$LISTEN_PORT/tcp"
    ufw allow 80/tcp
    if [[ $TRANSPORT == quic ]]; then ufw allow "$LISTEN_PORT/udp"; fi
fi

stage=verify
printf '[STEP 6/6] Запуск и проверка службы NaiveProxy\n'
systemctl daemon-reload
systemctl enable "$service"
systemctl restart "$service"
ready=false
for attempt in {1..8}; do
    sleep 1
    if systemctl is-active --quiet "$service" && listening "$LISTEN_PORT" "$TRANSPORT"; then
        ready=true
        break
    fi
done
[[ $ready == true ]] || reject "NaiveProxy не открыл необходимые порты за 8 секунд."
tls_ready=false
deadline=$((SECONDS + 20))
for attempt in {1..20}; do
    if timeout 2 openssl s_client -connect "127.0.0.1:$LISTEN_PORT" -servername "$DOMAIN" \
        -verify_hostname "$DOMAIN" -verify_return_error </dev/null 2>/dev/null |
        awk '/^New, TLSv[0-9.]+, Cipher is [^ (]/ {tls=1}
             /Verify return code: 0 \(ok\)/ {verified=1}
             END {exit !(tls && verified)}'; then
        tls_ready=true
        break
    fi
    if (( SECONDS >= deadline )); then break; fi
    sleep 1
done
[[ $tls_ready == true ]] ||
    reject "ACME не завершил выдачу сертификата TLS. Проверьте DNS, порт TCP 80 и облачный файрвол."
read_public_ip
printf '\n___HY2_RESULT_BEGIN___\n'
printf '{"ok":true,"version":"%s","backup_path":"%s","public_ip":"%s"}\n' \
    "$version" "$backup_path" "$public_ip"
printf '___HY2_RESULT_END___\n'
