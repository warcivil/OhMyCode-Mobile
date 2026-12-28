#!/usr/bin/env bash
# For a disposable Termux instance only. run.sh pins both download hashes.
set -euo pipefail
umask 077
cd "$HOME"
[[ -n ${PREFIX:-} && $(uname -m) == x86_64 && $(getprop ro.kernel.qemu) == 1 ]] || {
    echo 'Only for a fresh x86_64 Android emulator with Termux' >&2
    exit 1
}
node -e 'if (!require("node:sqlite").DatabaseSync) process.exit(1)'
for target in .opencode/bin/opencode .local/bin/opencode .config/opencode/opencode.json mobile-core ohmytest; do
    if [[ -e "$target" || -L "$target" ]]; then
        echo "Refusing to overwrite $target" >&2
        exit 1
    fi
done
stage=$(mktemp -d "$HOME/.ohmycode.XXXXXX")
trap 'rm -rf -- "$stage"' EXIT
cd "$stage"
curl -fsS http://127.0.0.1:18453/core.tgz -o core.tgz
echo '@CORE_SHA@  core.tgz' | sha256sum -c -
curl -fsS http://127.0.0.1:18453/config -o config
echo '@CONFIG_SHA@  config' | sha256sum -c -
mkdir mobile-core
tar -xzf core.tgz -C mobile-core
"$PREFIX/bin/node" mobile-core/opencode.mjs --version
cat > launch <<'SH'
#!/system/bin/sh
exec "$PREFIX/bin/node" --disable-warning=ExperimentalWarning "$HOME/mobile-core/opencode.mjs" "$@"
SH
chmod 700 launch
git init -q ohmytest
echo 'mobile-40-ready' > ohmytest/demo.txt
git -C ohmytest add demo.txt
git -C ohmytest -c user.name=Smoke -c user.email=smoke@example.invalid commit -qm initial
mkdir -p "$HOME/.local/bin" "$HOME/.config/opencode"
mv ohmytest mobile-core "$HOME/"
mv config "$HOME/.config/opencode/opencode.json"
mv launch "$HOME/.local/bin/opencode"
echo 'Ready. Restart AntiGem.'
