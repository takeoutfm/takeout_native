// The shared core's worker for the app: builds it with Gradle, rewrites it for Chromium 69
// (Kotlin's ES2015 output still uses `??`), adds the one line Chromium 69 lacks (globalThis,
// M71), and copies it with sql.js's wasm into public/core/. docs/design/tizen.md.
import { execFileSync } from "node:child_process";
import { copyFileSync, mkdirSync, readFileSync, readdirSync, writeFileSync } from "node:fs";
import { dirname, join } from "node:path";
import { fileURLToPath } from "node:url";
import { transformSync } from "esbuild";

const root = join(dirname(fileURLToPath(import.meta.url)), "..", "..");
const out = join(root, "tizen", "public", "core");
const built = join(root, "shared", "build", "kotlin-webpack", "js", "productionExecutable");

if (!process.argv.includes("--no-gradle")) {
  execFileSync(join(root, "gradlew"), [":shared:jsBrowserProductionWebpack", "-q"], {
    cwd: root,
    stdio: "inherit",
    env: { ...process.env, JAVA_HOME: process.env.JAVA_HOME ?? "/usr/lib/jvm/java-17-openjdk-amd64" },
  });
}

mkdirSync(out, { recursive: true });
for (const file of readdirSync(built).filter((f) => f.endsWith(".js"))) {
  const code = readFileSync(join(built, file), "utf8");
  const { code: lowered } = transformSync(code, { target: "chrome69", loader: "js", minifyWhitespace: true });
  const prelude = file === "takeout-core.js" ? 'if (typeof globalThis === "undefined") self.globalThis = self;\n' : "";
  writeFileSync(join(out, file), prelude + lowered);
}
copyFileSync(join(root, "build", "js", "node_modules", "sql.js", "dist", "sql-wasm.wasm"), join(out, "sql-wasm.wasm"));
console.log("core: public/core/ ready");
