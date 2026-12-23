#!/usr/bin/env bash
set -euo pipefail

export JAVA_HOME="${JAVA_HOME:-/usr/lib/jvm/java-17-openjdk-amd64}"
export ANDROID_HOME="${ANDROID_HOME:-${ANDROID_SDK_ROOT:-$HOME/Android/Sdk}}"
export PATH="$JAVA_HOME/bin:$ANDROID_HOME/platform-tools:$ANDROID_HOME/emulator:$PATH"
cd "$(dirname "${BASH_SOURCE[0]}")/../.."

avds=(vpnai_compact vpnai_pixel6 vpnai_tablet)
logs=$(mktemp -d "${TMPDIR:-/tmp}/vpnai-avd.XXXXXXXX")
printf 'Matrix logs: %s\n' "$logs"
adb start-server

run_avd() (
    set -euo pipefail
    local name=$1 port=$2 serial="emulator-$2"
    local pid confirmed=false booted=false deadline
    printf '\n=== %s (%s) ===\n' "$name" "$serial"
    if adb devices | grep -q "^$serial[[:space:]]"; then
        printf '%s already in use; refusing to attach to an existing emulator.\n' "$serial" >&2
        exit 1
    fi

    stop_emulator() {
        if kill -0 "$pid" 2>/dev/null; then
            if [[ $confirmed == true ]]; then
                timeout 10 adb -s "$serial" emu kill >/dev/null 2>&1 || true
            fi
            kill "$pid" 2>/dev/null || true
            timeout 15 tail --pid="$pid" -f /dev/null || kill -KILL "$pid" 2>/dev/null || true
        fi
        wait "$pid" 2>/dev/null || true
    }

    emulator -avd "$name" -no-window -no-audio -no-snapshot -gpu swiftshader_indirect -port "$port" \
        >"$logs/$name-emulator.log" 2>&1 &
    pid=$!
    trap stop_emulator EXIT
    trap 'exit 130' INT
    trap 'exit 143' TERM
    deadline=$((SECONDS + 360))
    while (( SECONDS < deadline )) && kill -0 "$pid" 2>/dev/null; do
        if [[ $(timeout 10 adb -s "$serial" shell getprop sys.boot_completed 2>/dev/null | tr -d '\r') == 1 ]]; then
            booted=true
            break
        fi
        sleep 2
    done
    if [[ $booted != true ]]; then
        printf 'Boot failed for %s. See %s/%s-emulator.log\n' "$name" "$logs" "$name" >&2
        tail -n 20 "$logs/$name-emulator.log"
        exit 1
    fi
    if ! timeout 10 adb -s "$serial" emu avd name | tr -d '\r' | grep -Fx "$name" >/dev/null; then
        printf 'Unexpected emulator on %s\n' "$serial" >&2
        exit 1
    fi
    confirmed=true
    for scale in window_animation_scale transition_animation_scale animator_duration_scale; do
        adb -s "$serial" shell settings put global "$scale" 0
    done
    if [[ $name == vpnai_pixel6 ]]; then
        adb -s "$serial" shell settings put system font_scale 1.3
    fi
    adb -s "$serial" shell wm dismiss-keyguard
    adb -s "$serial" shell wm size
    adb -s "$serial" shell wm density
    adb -s "$serial" shell settings get system font_scale
    ANDROID_SERIAL="$serial" ./gradlew :app:connectedDebugAndroidTest --console=plain 2>&1 | tee "$logs/$name-tests.log"
)

results=()
failed=0
for index in "${!avds[@]}"; do
    # Keep errexit inside run_avd; a conditional invocation would disable it throughout the function.
    set +e
    run_avd "${avds[index]}" "$((5560 + 2 * index))"
    status=$?
    set -e
    case $status in
        0) results+=(PASS) ;;
        130|143) exit "$status" ;;
        *) results+=(FAIL); failed=1 ;;
    esac
done

printf '\n%-20s %s\n' AVD RESULT
for index in "${!avds[@]}"; do
    printf '%-20s %s\n' "${avds[index]}" "${results[index]}"
done
exit "$failed"
