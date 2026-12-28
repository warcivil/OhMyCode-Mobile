// Bundle .40 for Termux's native Node runtime. Never write into desktop dist/.
import path from "node:path"
import { copyFile, mkdir, realpath } from "node:fs/promises"

const [, , source, output, arch = "arm64"] = process.argv
if (!source || !output) throw new Error("Usage: bun build-node.ts <ohmycode-root> <empty-dir> [arm64|x64]")
const cli = await realpath(path.join(source, "packages/cli"))
const out = path.resolve(output)
await mkdir(out)
process.chdir(cli)
const { build } = await import(path.join(cli, "node_modules/vite/dist/node/index.js"))
const { mainConfig } = await import(path.join(cli, "vite.node.config.ts"))
const { nodeTarget, photonWasmAsset, shellParserWasmAssets } = await import(path.join(cli, "src/node/target.ts"))
const config = mainConfig({
  version: "2.0.24-ohmycode.40",
  channel: "ohmycode",
  assetHash: "mobile",
  target: nodeTarget("linux", arch),
  appArchive: "{}",
})
config.configFile = false
config.build.outDir = out
config.plugins.unshift({
  name: "ohmycode:termux-catalog",
  enforce: "pre",
  transform(code: string, id: string) {
    // The Android app already supplies its own Termux PTY. The desktop
    // node-pty binary is for glibc and must not load during server startup.
    if (id.endsWith("/pty/pty.node.ts")) {
      return 'export function spawn() { throw new Error("Use the Android Terminal page for interactive PTYs") }'
    }
    if (!id.endsWith("/plugin/provider/lama-discovery.ts")) return
    const result = code
      .replace("Bun.file(file)\n        .json()", 'readFile(file, "utf8").then(JSON.parse)')
      .replace("Bun.write(temporary,", "writeFile(temporary,")
    if (result.includes("Bun.")) throw new Error("Unexpected catalog implementation")
    return 'import { readFile, writeFile } from "node:fs/promises"\n' + result
  },
})
await build(config)
for (const asset of [photonWasmAsset, ...Object.values(shellParserWasmAssets)] as string[]) {
  const file = path.join(out, "assets", asset)
  await mkdir(path.dirname(file), { recursive: true })
  await copyFile(path.join(cli, "node_modules", asset), file)
}
