"""Verify the assembled OhMyCode Mobile debug APK without installing it."""
import argparse
from hashlib import sha256
import json
import lzma
from pathlib import Path
import re
import subprocess
from zipfile import ZipFile


def require(valid, message):
    if not valid:
        raise SystemExit(message)


def verify(apk, build_tools, arch, bundle):
    subprocess.run([build_tools / "apksigner", "verify", str(apk)], check=True)
    metadata = subprocess.check_output([build_tools / "aapt2", "dump", "badging", str(apk)], text=True)
    require("package: name='ru.omc.app'" in metadata, "unexpected Android package")
    require("application-label:'OhMyCode Mobile'" in metadata, "unexpected app name")
    abi, machine = {"arm64": ("arm64-v8a", 183), "x64": ("x86_64", 62)}[arch]
    with ZipFile(apk) as z:
        names = set(z.namelist())
        require(len(names) == len(z.namelist()), "duplicate archive entries")
        require(f"lib/{abi}/libtermux.so" in names, "missing native Termux runtime")
        require(not any(name.endswith(("/probe-config.json", "/mock-lama.mjs", "/probe.py")) for name in names),
                "development fixture packaged")
        forbidden = (
            b"antigem-analytics.xantosh121.workers.dev", b"analytics-preview-v1.json",
            b"Lai/antigem/analytics/", b"Lai/antigem/data/analytics/",
            b"Help AntiGem grow", b"PrivacyAnalyticsPage", b"AnalyticsNotice",
        )
        for name in sorted(names):
            if name.endswith(".dex") or name.startswith(("assets/i18n/", "assets/skills/antigem/")):
                payload = z.read(name)
                for marker in forbidden:
                    require(marker not in payload, f"AntiGem usage reporting in {name}: {marker!r}")
        english, russian = (json.loads(z.read(f"assets/i18n/{code}.json"))["strings"] for code in ("en", "ru"))
        labels = {"onboarding.steps.welcomeTitle": "OhMyCode Mobile", "onboarding.steps.sumLambie": "Lambie"}
        for key, source in english.items():
            require(not key.startswith("analytics."), f"stale usage reporting string: {key}")
            if key.startswith(("onboarding.", "mirrors.", "settings.fullScreenLocalToolsInstaller.",
                               "components.appPermissions.", "local.environmentManager.")) or key in (
                    "settings.power.unrestricted", "settings.power.onboarding", "settings.setup.phoneTerminal"):
                translated = russian.get(key)
                require(translated and (labels.get(key) == translated or re.search("[А-Яа-яЁё]", translated)),
                        f"missing Russian setup translation: {key}")
                require(sorted(re.findall(r"{\w+}", source)) == sorted(re.findall(r"{\w+}", translated)),
                        f"wrong Russian setup placeholders: {key}")
        guide = z.read("assets/skills/antigem/references/app.md")
        require(b"Routes and availability" in guide and b"ohmycode --version" in guide, "stale help")
        bridge = lzma.decompress(z.read("assets/bin/agy_ide_bridge.xz"))
        require(bridge[:6] == b"\x7fELF\x02\x01" and int.from_bytes(bridge[18:20], "little") == machine,
                "unexpected bridge ABI")
        require(b"OhMyCode is managed by the app" in bridge, "stale bridge")
        prefix = "assets/ohmycode/"
        manifest = z.read(prefix + "manifest").decode().splitlines()
        seen = {"manifest"}
        for row in manifest:
            digest, name = row.split(" ", 1)
            require(name not in seen and ".." not in name and
                    (name == "opencode.mjs" or re.fullmatch(r"assets/[\w./@-]+\.wasm", name)),
                    f"unsafe, duplicate or unexpected asset {name}")
            seen.add(name)
            content = z.read(prefix + name)
            require(sha256(content).hexdigest() == digest, f"invalid hash {name}")
            require((bundle / name).read_bytes() == content, f"stale copy of {name}")
            if name.endswith(".wasm"):
                require(content.startswith(b"\x00asm"), f"invalid WebAssembly module {name}")
        require(seen == {n[len(prefix):] for n in names if n.startswith(prefix)}, "unlisted asset")
        require(len(seen) == 6, "expected the .40 engine with four WASM modules")
        core = z.read(prefix + "opencode.mjs")
        for marker in (b"2.0.24-ohmycode.40", b"ohmycode.account", b"ohmylama.ru", b"Use the Android Terminal page"):
            require(marker in core, f"missing core marker {marker!r}")
        require(b"mock-lama.mjs" not in core and b"local-emulator-only" not in core, "test code in core")
    print(f"OK: signature, ru.omc.app, {abi}, bridge, core, four WASM modules, help, Russian setup, no AntiGem usage reporting")
    print(sha256(apk.read_bytes()).hexdigest(), apk.name)


if __name__ == "__main__":
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("apk", type=Path)
    parser.add_argument("build_tools", type=Path)
    parser.add_argument("bundle", type=Path)
    parser.add_argument("--arch", choices=("arm64", "x64"), default="arm64")
    verify(**vars(parser.parse_args()))
