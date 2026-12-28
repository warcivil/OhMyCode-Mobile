# OhMyCode Mobile for Android

This is a local development build of the Android fork. The Android package is
`ru.omc.app`. Keep that ID stable. Termux relocation expects the same ten
bytes as `com.termux`. The app and bridge retain the upstream Android version
code for compatibility. The bundled engine has its own version,
`2.0.24-ohmycode.40`.

## Подготовка новой рабочей копии

Запускай из корня мобильного репозитория в Bash. Для сборки нужен доступ к репозиторию ядра `warcivil/ohmycode`. Если рабочая копия ядра уже есть, укажи путь к ней и проверь ревизию. При несовпадении используй отдельный каталог для этой версии.

```bash
git submodule update --init --recursive
git clone --single-branch --branch omc-40-build https://github.com/warcivil/ohmycode.git ../ohmycode
desktop=../ohmycode
git -C "$desktop" switch --detach d825d232d6ff498929b3720a05810dede201dcaf
(cd "$desktop" && bun install --frozen-lockfile)
```

Тестовые учётные данные находятся только в моках. Для сборки и проверок без устройства вход в OhMyLama не нужен.

## Build an ARM64 debug APK

The build below was exercised on Linux with JDK 21, the Android SDK 37.2,
Build Tools 36.0.0 and 37.0.0, NDK 28.2.13676358, Go 1.26.12, Bun 1.4.2,
Node 24.11.1, xz, and Python 3. Use a checkout of the OhMyCode desktop
monorepo at `d825d232d6ff498929b3720a05810dede201dcaf` with its workspace
dependencies installed. The build script imports the CLI's actual Vite
configuration. It does not modify desktop dist or embed any login details.
Run from the root of OhMyCode-Mobile with JAVA_HOME and ANDROID_HOME set.

```bash
set -eu
desktop=${desktop:-../ohmycode}
work=$(mktemp -d)
core="$work/arm64"
bun scripts/ohmycode/build-node.ts "$desktop" "$core" arm64
flags=(--no-configuration-cache --max-workers=4 -PmobileNdk=28.2.13676358
       -Pchroot=false -Pnetcap=bundle "-PohmycodeCore=$core")
./gradlew "${flags[@]}" :app:assembleDebug
python3 scripts/ohmycode/verify-apk.py app/build/outputs/apk/debug/*.apk \
  "$ANDROID_HOME/build-tools/36.0.0" "$core"
```

The bundle output directory must be new. For Android Studio generate it at
`build/ohmycode-core` instead or pass an absolute `ohmycodeCore` Gradle property.
Rebuild the bundle when switching desktop revisions or ABI. The optional
`x64` target corresponds to `-Pabi=x86_64`. Only the ARM64 APK is the phone
target. The separate [old emulator probe](PROBE.md) tests a stock upstream
app using mock assets. Do not run that staging script for the new APK.

## Check the engine and screens without installing

```bash
(cd agy_ide_bridge && OMC_TEST_BUNDLE="$core" go test -count=1 -timeout 120s ./pkg/opencode)
./gradlew "${flags[@]}" -PohmycodePreviewTests=true :app:testDebugUnitTest \
  --tests 'ai.antigem.ui.opencode.*' --tests 'ai.antigem.data.agent.opencode.*' \
  --tests 'ai.antigem.data.local.*' --tests 'ai.antigem.data.remote.AntiGemGuideTest'
```

With a pre-downloaded Robolectric Android 37 instrumented JAR, add
`-PohmycodeRobolectricJars=/absolute/path/to/dir`. The Compose tests render
to `app/build/reports/mobile-preview`. They use synthetic accounts and
prices. Inspect both themes, the narrow layout and the four-route case.
Remove the test filters to run the entire upstream app suite. The inherited
Codex replay tests require missing `codex/` traffic fixtures.

The Go integration test runs the real manager and Node engine in an isolated
temporary home. A test preload replaces provider fetch. The test exercises
sign-in, the API balance, catalog, save and reset, reconnect, editing and
reading a temporary file, one approved shell command and a rejected command with no file side effect. The APK
contains only the production JS and four WASM assets in its core manifest.

The mobile fork omits AntiGem usage reporting in debug and release builds.
The APK verifier rejects its client, endpoint and old consent screen. It also
checks Russian setup strings and their format arguments. The startup tests
cover resuming setup, permissions, package selection, appearance, safety
and completion. Android resources supply the Allow and Continue buttons
during setup so a downloaded translation cannot change their meaning.

## First device check

1. Use a 64-bit ARM phone. Install the debug build alongside the upstream
   app. Complete local Linux setup online. The bootstrap installs Termux
   Node.js with SQLite and the project tools. Root is unnecessary.
2. Open the terminal after local startup. Check `ohmycode --version` and
   `node -e 'require("node:sqlite")'`. The Android terminal owns interactive
   PTYs. The engine is packaged with the app and updated with the APK.
3. In chat, sign in through ohmylama.ru. Compare the code before approving.
   Test the balance, model search and an info icon without sending a prompt.
   A website connection and an API key can have different permissions.
4. Use a test account to change a route order. Disable a route, move a
   backup up, save, reopen and restore Automatic. Try again offline. Cached
   prices must never imply a current green status. Check a single-route
   model, a long-context tier and a fixed-price model.
5. On a disposable project with permission prompts on, test an approved edit
   and a rejected command. Real prompts may be billed. Check rotation,
   app restart, screen lock and resuming after backgrounding on the phone.

## Scope and attribution

This build targets local Android Termux. A stock SSH host or PC does not
automatically gain the mobile engine, OhMyLama account RPC or routing. Shared
upstream sources for other agents remain in the tree. The phone launcher
disables those engines. Provider credentials belong to the engine. Only the
public price catalog is cached by LamaStore.

The fork is based on [AntiGem](https://github.com/antigem/antigem).
The bundled Russian localization adapts [antigem_languages](https://github.com/antigem/antigem_languages/tree/79861c5fbbf42e44218780a36ab25858db6e027b)
under GPL-3.0. Original translation credits are preserved in ru.json.
Unmatched or protected strings fall back to English. No public update feed,
publish step or release signing key is configured here.
