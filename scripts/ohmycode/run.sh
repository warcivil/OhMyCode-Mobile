#!/usr/bin/env bash
# Host side. Start after onboarding with just OpenCode in a clean emulator.
set -euo pipefail
core=$(realpath "${1:?Supply the output directory from build-node.ts}")
cd "$(dirname "$0")"
serial=${ANDROID_SERIAL:?Set ANDROID_SERIAL to the disposable emulator ID}
[[ $serial == emulator-* ]] || exit 1
device() { adb -s "$serial" "$@"; }
[[ $(device shell getprop ro.kernel.qemu | tr -d '\r') == 1 ]]
[[ $(device shell getprop ro.product.cpu.abi | tr -d '\r') == x86_64 ]]
[[ -f $core/opencode.mjs && -d $core/assets ]]
dir=$(mktemp -d)
ports=()
pids=()
cleanup() {
    for port in "${ports[@]}"; do device reverse --remove "tcp:$port" || true; done
    for pid in "${pids[@]}"; do kill "$pid" 2>/dev/null || true; done
    rm -rf -- "$dir"
}
trap cleanup EXIT
trap 'exit 130' INT TERM
tar --mtime=@0 -C "$core" -czf "$dir/core.tgz" opencode.mjs assets
cp probe-config.json "$dir/config"
digest() { sha256sum "$1" | cut -d' ' -f1; }
sed -e "s/@CORE_SHA@/$(digest "$dir/core.tgz")/" \
    -e "s/@CONFIG_SHA@/$(digest "$dir/config")/" stage.sh > "$dir/setup"
python3 -u -m http.server 18453 --bind 127.0.0.1 --directory "$dir" &
pids+=("$!")
python3 -u probe.py &
pids+=("$!")
sleep 1
for pid in "${pids[@]}"; do kill -0 "$pid"; done
for port in 18453 18454; do
    device reverse --no-rebind "tcp:$port" "tcp:$port"
    ports+=("$port")
done
echo 'In the AntiGem terminal run the following command'
echo "curl -fsS http://127.0.0.1:18453/setup -o stage.sh && echo '$(digest "$dir/setup")  stage.sh' | sha256sum -c - && bash stage.sh"
wait -n
