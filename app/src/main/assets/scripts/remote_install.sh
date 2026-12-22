#!/usr/bin/env bash
set -euo pipefail
set -E
umask 077
export LC_ALL=C
stage=preflight
workdir=
backup_path=
pin_sha256=
service=hysteria-server.service
hop_service=hysteria-porthopping.service
unit=/etc/systemd/system/$hop_service

# ___HY2_COMMON___

json_string() {
    local value
    value=$(printf '%s' "$1" | tr -d '\000-\010\013\014\016-\037')
    value=${value//\\/\\\\}
    value=${value//\"/\\\"}
    value=${value//$'\n'/\\n}
    value=${value//$'\r'/\\r}
    value=${value//$'\t'/\\t}
    printf '"%s"' "$value"
}

failure() {
    trap - ERR
    set +e
    local message=$1 line=$2 command=${3%% *} journal=
    # Only the program name, never arguments or variable expansions.
    [[ $command =~ ^[a-zA-Z0-9_.-]+$ ]] || command=check
    if [[ $stage == verify || $stage == install || $stage == network || $stage == tls ]]; then
        # Also filter unlabelled values from our generated YAML. The patterns
        # are read from a private file, never passed in a process argument.
        journal=$(journalctl -u hysteria-server.service --no-pager -n 25 2>/dev/null |
            awk 'NR == FNR {
                    if ($0 ~ /^    /) {
                        value = $NF
                        gsub(/[^a-zA-Z0-9_-]/, "", value)
                        if (length(value) == 24) sensitive[value] = 1
                    }
                    next
                 }
                 tolower($0) ~ /password|passphrase|userpass|secret|obfs|token|:\/\/|authorization|credential/ {next}
                 {for (value in sensitive) if (index($0, value)) next; print substr($0,1,512)}' config.yaml -)
    fi
    printf '\n___HY2_RESULT_BEGIN___\n'
    printf '{"ok":false,"stage":"%s","message":%s,"line":%d,"command":%s,"journal":%s,"backup_path":%s}\n' \
        "$stage" "$(json_string "$message")" "$line" "$(json_string "$command")" \
        "$(json_string "$journal")" "$(json_string "$backup_path")"
    printf '___HY2_RESULT_END___\n'
    exit 1
}
trap 'failure "Ошибка выполнения команды на сервере." "$LINENO" "$BASH_COMMAND"' ERR

reject() {
    failure "$1" "${BASH_LINENO[0]}" check
}

preflight() {
    require_root
    preflight_os report
}

# Delete only our own rules, highest rule number first so numbering stays valid.
clear_rules() {
    local tool=$1 numbers n
    command -v "$tool" >/dev/null || return 0
    numbers=$("$tool" -w -t nat -S PREROUTING |
        awk '$1 == "-A" && $2 == "PREROUTING" {
            n++
            if (/[[:space:]]--comment[[:space:]]+"?hy2-autoinstall"?([[:space:]]|$)/) print n
        }' |
        sort -rn) || return 1
    for n in $numbers; do
        "$tool" -w -t nat -D PREROUTING "$n" || return 1
    done
}

# SSH check reads this exact script from stdin without uploading credentials.
if [[ ${1:-} == --check ]]; then
    preflight
    printf '___HY2_RESULT_BEGIN___\n{"ok":true}\n___HY2_RESULT_END___\n'
    exit 0
fi

if [[ ${1:-} == --status ]]; then
    stage=status
    preflight
    active=false
    port_hopping=false
    listening=false
    if systemctl is-active --quiet "$service"; then active=true; fi
    if systemctl is-active --quiet "$hop_service"; then port_hopping=true; fi
    if ss -H -ulnp 2>/dev/null | grep -F '"hysteria"' >/dev/null; then
        listening=true
    fi
    version=$(hysteria version 2>/dev/null |
        awk 'tolower($1) == "version:" && !found {print $2; found=1}') || version=
    printf '___HY2_RESULT_BEGIN___\n'
    printf '{"ok":true,"active":%s,"listening":%s,"port_hopping":%s,"version":%s}\n' \
        "$active" "$listening" "$port_hopping" "$(json_string "$version")"
    printf '___HY2_RESULT_END___\n'
    exit 0
fi

if [[ ${1:-} == --uninstall ]]; then
    stage=uninstall
    preflight
    [[ ! -L /etc/hysteria ]] || reject "Каталог /etc/hysteria не должен быть ссылкой."
    printf 'Остановка служб Hysteria…\n'
    for name in "$service" "$hop_service"; do
        if systemctl cat "$name" >/dev/null 2>&1 || systemctl is-active --quiet "$name"; then
            systemctl disable --now "$name"
        fi
    done
    printf 'Очистка правил смены портов…\n'
    clear_rules iptables
    clear_rules ip6tables || printf 'Предупреждение: IPv6 NAT недоступен.\n'
    printf 'Удаление файлов Hysteria…\n'
    rm -rf -- /etc/hysteria /etc/sysctl.d/99-hysteria2.conf /usr/local/bin/hysteria \
        /etc/systemd/system/hysteria-server.service /etc/systemd/system/hysteria-server@.service \
        /etc/systemd/system/hysteria-server.service.d /etc/systemd/system/hysteria-porthopping.service
    systemctl daemon-reload
    printf '___HY2_RESULT_BEGIN___\n{"ok":true,"removed":true}\n___HY2_RESULT_END___\n'
    exit 0
fi

prepare_staging remote_install.sh config.yaml '' "$@"

declare -A seen=()
while IFS= read -r entry || [[ -n $entry ]]; do
    [[ $entry =~ ^([A-Z_]+)=([a-zA-Z0-9._-]+)$ ]] || reject "Ошибка формата install.env."
    key=${BASH_REMATCH[1]}
    value=${BASH_REMATCH[2]}
    [[ ! -v seen[$key] ]] || reject "Повтор параметра install.env."
    case "$key" in
        TLS_MODE) [[ $value == acme || $value == self_signed ]] || reject "Неверный режим TLS." ;;
        DOMAIN)
            valid_dns_name "$value" || reject "Неверное имя DNS."
            valid_dns_labels "$value" || reject "Неверная метка DNS."
            ;;
        LISTEN_PORT|HOP_START|HOP_END) valid_port "$value" || reject "Неверный порт." ;;
        PORT_HOPPING|REINSTALL) [[ $value == 0 || $value == 1 ]] || reject "Неверный флаг." ;;
        *) reject "Неизвестный параметр install.env." ;;
    esac
    seen[$key]=1
    printf -v "$key" '%s' "$value"
done < install.env
[[ ${#seen[@]} == 7 ]] || reject "Не все параметры install.env переданы."
(( HOP_START < HOP_END )) || reject "Неверный диапазон портов."

check_port UDP "$LISTEN_PORT" hysteria
if [[ $TLS_MODE == acme ]]; then
    check_port TCP 80 hysteria
    check_port TCP "$LISTEN_PORT" hysteria
fi

[[ ! -L /etc/hysteria ]] || reject "Каталог /etc/hysteria не должен быть ссылкой."
if [[ -e /etc/hysteria/config.yaml || -L /etc/hysteria/config.yaml ]]; then
    [[ $REINSTALL == 1 ]] || reject "Hysteria уже установлена. Включите переустановку с резервной копией."
    candidate="/etc/hysteria.bak.$(date -u +%Y%m%dT%H%M%SZ)"
    [[ ! -e $candidate && ! -L $candidate ]] || reject "Резервная копия уже существует."
    if systemctl is-active --quiet "$service"; then
        systemctl stop "$service"
    fi
    chmod 700 /etc/hysteria
    mv -T -- /etc/hysteria "$candidate"
    backup_path=$candidate
    printf 'Резервная копия: %s\n' "$backup_path"
fi

stage=packages
printf '[STEP 2/6] Установка системных пакетов\n'
packages=(curl openssl ca-certificates)
if [[ $PORT_HOPPING == 1 ]]; then packages+=(iptables); fi
apt_install "${packages[@]}"

stage=install
printf '[STEP 3/6] Установка Hysteria 2\n'
curl -fsSL --proto '=https' --proto-redir '=https' --retry 2 --max-time 120 https://get.hy2.sh/ -o official.sh
HYSTERIA_USER=root bash official.sh </dev/null >/dev/null
install -d -o root -g root -m 700 /etc/hysteria
chmod 700 /etc/hysteria
[[ $(stat -c %a /etc/hysteria) == 700 ]] || reject "Права /etc/hysteria не установлены."

stage=tls
printf '[STEP 4/6] Настройка TLS и доступа\n'
if [[ $TLS_MODE == self_signed ]]; then
    openssl req -x509 -newkey ec -pkeyopt ec_paramgen_curve:prime256v1 -nodes -days 3650 \
        -subj "/CN=${DOMAIN:0:64}" -addext "subjectAltName=DNS:$DOMAIN" \
        -keyout /etc/hysteria/server.key -out /etc/hysteria/server.crt
    chmod 600 /etc/hysteria/server.key
    fingerprint=$(openssl x509 -in /etc/hysteria/server.crt -noout -fingerprint -sha256)
    pin_sha256=${fingerprint#*=}
    pin_sha256=${pin_sha256//:/}
    pin_sha256=${pin_sha256^^}
    [[ $pin_sha256 =~ ^[0-9A-F]{64}$ ]] || reject "Некорректный отпечаток сертификата."
fi
install -o root -g root -m 600 config.yaml /etc/hysteria/config.yaml

stage=network
printf '[STEP 5/6] Буферы QUIC, UFW и UDP-порты\n'
if cat > /etc/sysctl.d/99-hysteria2.conf <<'SYSCTL'
net.core.rmem_max=16777216
net.core.wmem_max=16777216
SYSCTL
then
    sysctl -p /etc/sysctl.d/99-hysteria2.conf ||
        printf 'Предупреждение: ядро не разрешило изменить буферы QUIC.\n'
else
    printf 'Предупреждение: ядро не разрешило изменить буферы QUIC.\n'
fi

if command -v ufw >/dev/null && ufw status | grep '^Status: active' >/dev/null; then
    ufw allow "$LISTEN_PORT/udp"
    if [[ $TLS_MODE == acme ]]; then
        ufw allow "$LISTEN_PORT/tcp"
        ufw allow 80/tcp
    fi
    if [[ $PORT_HOPPING == 1 ]]; then ufw allow "$HOP_START:$HOP_END/udp"; fi
fi

if [[ -f $unit ]]; then
    systemctl disable --now "$hop_service"
    rm -f -- "$unit"
    systemctl daemon-reload
fi
if [[ $PORT_HOPPING == 1 || $REINSTALL == 1 ]]; then
    clear_rules iptables
    clear_rules ip6tables || printf 'Предупреждение: IPv6 NAT недоступен.\n'
fi
if [[ $PORT_HOPPING == 1 ]]; then
    iptables_bin=$(command -v iptables)
    ip6tables_bin=$(command -v ip6tables || true)
    rule="PREROUTING -p udp --dport $HOP_START:$HOP_END -m comment --comment hy2-autoinstall -j REDIRECT --to-ports $LISTEN_PORT"
    cat > "$unit" <<UNIT
[Unit]
Description=Hysteria 2 UDP port hopping
After=network.target ufw.service
Before=hysteria-server.service

[Service]
Type=oneshot
RemainAfterExit=yes
ExecStartPre=-$iptables_bin -w -t nat -D $rule
${ip6tables_bin:+ExecStartPre=-$ip6tables_bin -w -t nat -D $rule}
ExecStart=$iptables_bin -w -t nat -A $rule
${ip6tables_bin:+ExecStart=-$ip6tables_bin -w -t nat -A $rule}
ExecStop=-$iptables_bin -w -t nat -D $rule
${ip6tables_bin:+ExecStop=-$ip6tables_bin -w -t nat -D $rule}

[Install]
WantedBy=multi-user.target
UNIT
    chmod 644 "$unit"
    systemctl daemon-reload
    systemctl enable --now "$hop_service"
fi

stage=verify
printf '[STEP 6/6] Запуск и проверка службы\n'
systemctl daemon-reload
systemctl enable "$service"
systemctl restart "$service"
active=0
for attempt in {1..8}; do
    sleep 1
    if systemctl is-active --quiet "$service"; then
        active=1
        break
    fi
done
[[ $active == 1 ]] || reject "Служба Hysteria не запустилась за 8 секунд."
version=$(hysteria version)
version=$(printf '%s\n' "$version" | awk 'tolower($1) == "version:" {print $2; found=1; exit}
    NF && !first {first=$0} END {if (!found) print first}')
read_public_ip escaped
printf '\n___HY2_RESULT_BEGIN___\n'
printf '{"ok":true,"version":%s,"pin_sha256":"%s","backup_path":%s,"public_ip":%s}\n' \
    "$(json_string "$version")" "$pin_sha256" "$(json_string "$backup_path")" "$(json_string "$public_ip")"
printf '___HY2_RESULT_END___\n'
