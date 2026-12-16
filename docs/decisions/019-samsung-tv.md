# 019 — The Samsung TV app: the core on JS, a TypeScript UI

**Date:** December 2026 · **Status:** accepted

## Context

A Samsung TV app (a Frame, Tizen 5.5, Chromium 69) with the other apps' behaviour. Tizen apps
are web pages; the shared core is Kotlin. The plan and the phase-0 checks on the TV are in
[design/tizen.md](../design/tizen.md).

## Decision

- **The shared core built for JS** (a `js` target in `:shared`), run in a Web Worker, behind
  the same JSON call/watch table as the Linux app (`bridgeMain`'s `CoreCalls`), as decision
  [006](006-linux-native.md) did for Linux.
- **A synchronous `SqlDriver` over sql.js**, kept in IndexedDB, so no query on any platform
  becomes `suspend`.
- **The UI in TypeScript with Preact and Vite**, and a focus manager of our own, built for
  Chromium 69.
- **A side menu**, as Samsung's own apps have, not Android TV's top tabs.
- **Packaged and signed for Developer Mode** (sideloaded); the Samsung store only if wanted.

## Ruled out

- **The UI in Kotlin (Compose HTML)**: one language, but a heavier bundle, weaker TV focus
  libraries and a slower edit loop; the JSON bridge already gives the UI the core.
- **Kotlin/Wasm**: WasmGC needs Chromium 119, 2025 TVs only.
- **SQLDelight's async web driver**: every query `suspend` in every app.
- **Tizen .NET**: Samsung's secondary road; no reuse of the core.
- **Android TV's top tabs**: fewer presses and the sections always in sight, but a crowded row
  with several recommendation sets, and not what Samsung's apps do.
- **A hosted web app from the start**: needs the server to serve it; the packaged app's access
  policy lets it call any server without CORS (phase 0).
