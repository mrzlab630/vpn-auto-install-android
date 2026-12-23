#!/usr/bin/env bash
set -euo pipefail

export JAVA_HOME="${JAVA_HOME:-/usr/lib/jvm/java-17-openjdk-amd64}"
export ANDROID_HOME="${ANDROID_HOME:-${ANDROID_SDK_ROOT:-$HOME/Android/Sdk}}"
export PATH="$JAVA_HOME/bin:$ANDROID_HOME/cmdline-tools/latest/bin:$PATH"

image='system-images;android-35;google_apis_playstore;x86_64'
avd_home="${ANDROID_AVD_HOME:-${ANDROID_USER_HOME:-${ANDROID_SDK_HOME:-$HOME}/.android}/avd}"

create_avd() {
    local name=$1 width=$2 height=$3 density=$4
    shift 4
    local config="$avd_home/$name.avd/config.ini"
    local -a profile=()
    if [[ -e "$avd_home/$name.ini" || -e "$avd_home/$name.avd" ]]; then
        printf 'SKIP %s (already exists)\n' "$name"
        return
    fi
    if [[ ! -f "$ANDROID_HOME/system-images/android-35/google_apis_playstore/x86_64/package.xml" ]]; then
        sdkmanager "$image"
    fi
    if [[ $name == vpnai_pixel6 ]]; then
        profile=(--device pixel_6)
    fi
    avdmanager create avd --name "$name" --package "$image" "${profile[@]}" <<<no
    if [[ ! -f "$config" ]]; then
        printf 'Missing configuration: %s\n' "$config" >&2
        exit 1
    fi
    # Change only a newly created AVD. Replace profile defaults rather than appending duplicate keys.
    local entry key
    for entry in "hw.lcd.width=$width" "hw.lcd.height=$height" "hw.lcd.density=$density" \
        "skin.name=${width}x${height}" "skin.path=${width}x${height}" "showDeviceFrame=no" "$@"; do
        key=${entry%%=*}
        sed -i "/^${key//./[.]}[[:space:]]*=/d" "$config"
        printf '%s\n' "$entry" >>"$config"
    done
    printf 'CREATED %s (%sx%s, %s dpi)\n' "$name" "$width" "$height" "$density"
}

create_avd vpnai_compact 720 1280 320 hw.ramSize=1536 hw.cpu.ncore=2
create_avd vpnai_pixel6 1080 2400 420
create_avd vpnai_tablet 1920 1200 240 hw.initialOrientation=landscape
