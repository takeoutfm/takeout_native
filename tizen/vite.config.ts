import { readFileSync } from "node:fs";
import { defineConfig, type Plugin } from "vite";

// The apps' one version (gradle.properties), shown in Profile.
const version = /^takeout\.versionName=(.+)$/m.exec(readFileSync("../gradle.properties", "utf8"))?.[1].trim() ?? "dev";

// The Frame's engine is Chromium 69 (docs/design/tizen.md, "Building for Chromium 69"): esbuild
// rewrites newer syntax for it. The app loads from file://, where module scripts are refused,
// so the bundle is one classic script.
const classicScript: Plugin = {
  name: "classic-script",
  apply: "build",
  transformIndexHtml(html) {
    return html.replace(/<script type="module" crossorigin/g, "<script defer").replace(/ crossorigin/g, "");
  },
};

// `npm run dev` works in desktop Chrome against a Takeout server through this proxy, so the
// page and the API share an origin (the server sends no CORS headers). TAKEOUT_SERVER picks
// it (default: the dev server, ~/takeout-dev, run with --listen 127.0.0.1:3001).
const server = process.env.TAKEOUT_SERVER ?? "http://127.0.0.1:3001";
const proxied = ["/api", "/img", "/link", "/static"];

export default defineConfig({
  base: "./",
  define: {
    __APP_VERSION__: JSON.stringify(version),
    // Development builds for the TV (src/report.ts, and the sign-in's default server).
    __REPORT_URL__: JSON.stringify(process.env.TAKEOUT_REPORT ?? ""),
    __DEFAULT_SERVER__: JSON.stringify(process.env.TAKEOUT_DEFAULT_SERVER ?? ""),
  },
  esbuild: { jsx: "automatic", jsxImportSource: "preact" },
  build: {
    target: "chrome69",
    cssTarget: "chrome69",
    modulePreload: false,
    assetsInlineLimit: 0,
    rollupOptions: { output: { format: "iife", inlineDynamicImports: true } },
  },
  plugins: [classicScript],
  server: {
    // 127.0.0.1, as the README gives it: "localhost" alone can listen on IPv6 only.
    host: "127.0.0.1",
    port: 5173,
    proxy: Object.fromEntries(proxied.map((path) => [path, { target: server, changeOrigin: true }])),
  },
});
