# OhMyCode on Android — development probe

Use a fresh disposable Android Studio x86_64 emulator. This is a local integration
test for AntiGem v2.0.9 and OhMyCode .40. The mock model requests real file
edits and a real Git command in a dedicated fixture repository. Never sign in
with a personal account or select a real model during the test.

## Build and run

1. Use OhMyCode revision d825d23 with installed dependencies. From the root
   of this fork run the following, adjusting the paths and emulator serial.
   The bundle directory must not exist yet. Tested with Bun 1.4.5 on Linux.

   ```sh
   bun scripts/ohmycode/build-node.ts ../ohmycode-request-price /tmp/mobile-bundle x64
   ANDROID_SERIAL=emulator-5554 bash scripts/ohmycode/run.sh /tmp/mobile-bundle
   ```

2. Complete AntiGem onboarding with the full local Linux environment and
   only OpenCode selected. Leave the stock CLI uninstalled. This probe uses
   Termux Node.js with node:sqlite (tested on 26.13.1). Do not use the CLI
   update button. The desktop Bun executable reads and edits files on this
   emulator, but shell subprocesses terminate with SIGSYS.
3. In Pages → Terminal, run the command printed by run.sh. It checks hashes,
   installs the launcher and creates a Git fixture. Force-stop and reopen
   AntiGem. Under LAMA, choose API key and enter the literal dummy value
   `local-emulator-only`. Keep **Ask first**. Choose **OhMyCode Mobile Probe**
   and the **ohmytest** project.
4. Send `Check demo.txt` in a new chat. Deny the edit. The client may show
   “Step interrupted”. Check `git -C ~/ohmytest diff --exit-code` in Terminal.
   The file should still contain `mobile-40-ready`.
5. Send the same prompt again. Approve only editing demo.txt and running
   `git diff -- demo.txt`. Expect the host to report `PASS: verified diff`
   and the chat to display the final streamed reply. Check the file now
   contains `mobile-40-tested`.
6. Stop the helper with Ctrl+C and discard the emulator. Never ship
   this local provider, test configuration or setup script in an APK.

## Scope

The model responses are scripted, but the app, Go bridge, engine, file tools
and Git run on Android. The app can still refresh the public model list.
Partner login, actual inference, signing, billing and ARM phones are untested.
The Vite adapter uses the .40 Node entry point with Node filesystem APIs for
the catalog. Only portable WASM assets are bundled. Android handles interactive
terminals. The desktop PTY, native file watcher and native FFF search are not
included. No web UI or desktop build artifacts are replaced.
