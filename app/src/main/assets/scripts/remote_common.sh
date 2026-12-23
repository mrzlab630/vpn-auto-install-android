#!/usr/bin/env bash
# Inlined by ssh.installer_script. Each template defines its own reject and preflight.

managed_marker='# managed-by: hy2-autoinstall'

cleanup() {
    if [[ $workdir =~ ^/tmp/hy2-autoinstall-[0-9a-f]{32}$ ]]; then
        rm -rf -- "$workdir"
    fi
}
trap cleanup EXIT

require_root() {
    [[ $(id -u) == 0 ]] || reject "Нужны права root."
}

preflight_os() {
    [[ -r /etc/os-release ]] || reject "Не удалось определить ОС."
    local os version
    os=$(awk -F= '$1=="ID" {gsub(/"/,"",$2); print $2}' /etc/os-release)
    version=$(awk -F= '$1=="VERSION_ID" {gsub(/"/,"",$2); print $2}' /etc/os-release)
    if [[ $os == ubuntu ]] && dpkg --compare-versions "$version" ge 20.04; then
        :
    elif [[ $os == debian ]] && dpkg --compare-versions "$version" ge 11; then
        :
    else
        reject "Требуется Ubuntu 20.04+ или Debian 11+."
    fi
    command -v systemctl >/dev/null && [[ -d /run/systemd/system ]] ||
        reject "Требуется запущенный systemd."
    if [[ $1 == report ]]; then
        printf 'ОС: %s %s · root · systemd\n' "$os" "$version"
    elif [[ $1 == check_disk && $stage == preflight ]]; then
        df -Pk /usr/local | awk 'NR==2 && $4 >= 204800 {ok=1} END {exit !ok}' ||
            reject "Недостаточно места в /usr/local (нужно 200 МиБ)."
    fi
}

apt_install() {
    export DEBIAN_FRONTEND=noninteractive
    apt-get -o DPkg::Lock::Timeout=120 -q update
    apt-get -o DPkg::Lock::Timeout=120 -qy install "$@"
}

# Never follow a link to decide ownership, even if its target carries our marker.
is_managed() {
    [[ ! -L ${1%/*} && ! -L $1 && -f $1 ]] && grep -Fxq -- "$managed_marker" "$1"
}

can_install_file() {
    [[ ! -L ${1%/*} && ! -L $1 && ! -e $1 ]] || is_managed "$1"
}

check_port() {
    local flags=-tlnp sockets
    if [[ $1 == UDP ]]; then flags=-ulnp; fi
    sockets=$(ss -H "$flags" 2>/dev/null) ||
        reject "Не удалось проверить порт $1 $2. Проверьте доступность ss (iproute2)."
    awk -v port="$2" -v reinstall="$REINSTALL" -v process="\"$3\"," '
        $4 ~ (":" port "$") {
            if (reinstall != 1 || !gsub(process, "") || /"/) exit 1
        }' <<< "$sockets" || reject "Порт $1 $2 занят. Освободите порт или выберите другой."
}

valid_port() {
    # Optional second argument reserves a port (NaiveProxy uses 80 for ACME).
    [[ $1 =~ ^[1-9][0-9]{0,4}$ && $1 != "${2:-}" ]] && (( $1 <= 65535 ))
}

valid_dns_name() {
    [[ ${#1} -le 253 && $1 == *.* && $1 != *. && ! $1 =~ \.[0-9]+$ ]]
}

valid_dns_labels() {
    local label
    local -a labels
    IFS=. read -ra labels <<< "$1"
    for label in "${labels[@]}"; do
        [[ $label =~ ^[a-zA-Z0-9]([a-zA-Z0-9-]{0,61}[a-zA-Z0-9])?$ ]] || return 1
    done
}

valid_dns() {
    valid_dns_name "$1" && valid_dns_labels "$1"
}

check_upload() {
    local file=$1 attrs
    [[ ! -L $file && -f $file && -s $file ]] || reject "Неверный загруженный файл."
    attrs=$(stat -c %u:%a:%h "$file")
    [[ $attrs == 0:600:1 || $attrs == "$upload_uid:600:1" ]] ||
        reject "Проверьте права на загруженные файлы."
}

# Fixed script, config and optional page names precede the original command arguments.
# Under sudo Bash reads the trusted installer from SSH, never from a writable upload.
prepare_staging() {
    local script=$1 config=$2 page=$3 dir owner file
    shift 3
    upload_uid=0
    if [[ $# == 2 && $1 == --install && ${SUDO_UID:-} =~ ^[0-9]+$ ]]; then
        dir=$2
        upload_uid=$SUDO_UID
    else
        [[ $# == 0 ]] || reject "Неизвестный режим."
        [[ $0 =~ ^/tmp/hy2-autoinstall-[0-9a-f]{32}/"$script"$ ]] ||
            reject "Неверный временный каталог."
        dir=${0%/*}
    fi
    [[ $dir =~ ^/tmp/hy2-autoinstall-[0-9a-f]{32}$ && ! -L $dir && -d $dir ]] ||
        reject "Небезопасный каталог."
    cd -P -- "$dir"
    owner=$(stat -c %u:%a .)
    [[ ! -L $dir && . -ef $dir && ( $owner == 0:700 || $owner == "$upload_uid:700" ) ]] ||
        reject "Небезопасный каталог."
    # Pin the directory before changing ownership. The sticky /tmp then protects its name.
    if [[ $owner != 0:700 ]]; then
        chown root:root .
        [[ ! -L $dir && . -ef $dir && $(stat -c %u:%a .) == 0:700 ]] ||
            reject "Не удалось защитить каталог."
    fi
    workdir=$dir
    printf '[STEP 1/6] Проверка сервера и настроек\n'
    preflight
    local -a uploads=(install.env "$config" "$script")
    if [[ -n $page && ( -e $page || -L $page ) ]]; then uploads+=("$page"); fi
    for file in "${uploads[@]}"; do
        check_upload "$file"
    done
    if [[ $upload_uid != 0 ]]; then
        # Fresh inodes isolate both retained write handles and unexpected upload entries.
        mkdir -m 700 .private
        install -o root -g root -m 600 -- "${uploads[@]}" .private/
        cd .private
    fi
}

install_bbr_sysctl() {
    printf '%s\n' "$managed_marker" 'net.core.default_qdisc=fq' 'net.ipv4.tcp_congestion_control=bbr' > bbr.conf
    if [[ ${2:-} == quic ]]; then
        printf '%s\n' 'net.core.rmem_max=16777216' 'net.core.wmem_max=16777216' >> bbr.conf
    fi
    if ! can_install_file "$1"; then
        printf 'Предупреждение: %s не принадлежит установщику. Настройка BBR пропущена.\n' "$1"
    elif ! install -T -o root -g root -m 644 bbr.conf "$1" ||
        ! sysctl -p "$1" >/dev/null 2>&1; then
        printf 'Предупреждение: ядро не разрешило включить BBR.\n'
    fi
}

read_public_ip() {
    read -r _ _ public_ip _ <<< "${SSH_CONNECTION:-}"
    # Only Hysteria passes this value through a JSON string encoder.
    [[ ${1:-} == escaped || $public_ip =~ ^[0-9a-fA-F:.]+$ ]] || public_ip=
}
