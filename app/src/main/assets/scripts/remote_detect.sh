#!/usr/bin/env bash
# Read-only evidence. Never inspect service configuration or diagnostic output.
set -u
export LC_ALL=C
[[ $# == 1 && $1 == --detect ]] || exit 2
exec 2>/dev/null

unit_present() {
    case "$(systemctl show -p LoadState --value "$1")" in
        loaded|masked|error|bad-setting|merged) return 0 ;;
        *) return 1 ;;
    esac
}

active() {
    if systemctl is-active --quiet "$1"; then printf true; else printf false; fi
}

# Keep only numeric local ports belonging to an exact process name.
listeners() {
    ss "$1" | awk -v net="$2" '
        /"hysteria",/    { emit("hysteria2") }
        /"xray",/        { emit("vless_reality") }
        /"naive-caddy",/ { emit("naiveproxy") }
        function emit(service, port) {
            port = $4
            sub(/^.*:/, "", port)
            if (port ~ /^[1-9][0-9]*$/ && port + 0 <= 65535 &&
                count[service] < 16 && !seen[service,port]++) {
                print service, net ":" port
                count[service]++
            }
        }'
}
sockets=$(listeners -Hulnp udp; listeners -Htlpn tcp)

service() {
    local protocol=$1 unit=$2 dir=$3 version=$4 hopping=$5
    local config=false present=false ports
    [[ -d $dir ]] && config=true
    unit_present "$unit" && present=true
    [[ $version =~ ^v?[0-9A-Za-z._+-]{1,32}$ ]] || version=
    ports=$(printf '%s\n' "$sockets" | awk -v name="$protocol" '
        $1 == name {printf "%s\"%s\"", sep, $2; sep=","}')
    printf '"%s":{"config_present":%s,"unit_present":%s,"active":%s,' \
        "$protocol" "$config" "$present" "$(active "$unit")"
    printf '"listening_ports":[%s],"version":"%s","port_hopping":%s}' \
        "$ports" "$version" "$hopping"
}

# Also recognize the spelling used by existing installer releases.
hop=false
for unit in hysteria-port-hopping.service hysteria-porthopping.service; do
    if unit_present "$unit" && [[ $(active "$unit") == true ]]; then
        hop=true
        break
    fi
done
hy=$(hysteria version | awk 'tolower($1)=="version:" {print $2; exit}')
xr=$(xray version | awk 'NR==1 && $1=="Xray" {print $2; exit}')
nv=$(/usr/local/bin/naive-caddy version | awk 'NR==1 {print $1; exit}')
printf '%s\n' '___HY2_RESULT_BEGIN___' '{"ok":true,"services":{'
service hysteria2 hysteria-server.service /etc/hysteria "$hy" "$hop"
printf ',\n'
service vless_reality xray.service /usr/local/etc/xray "$xr" false
printf ',\n'
service naiveproxy naiveproxy.service /etc/naiveproxy "$nv" false
printf '\n%s\n%s\n' '}}' '___HY2_RESULT_END___'
