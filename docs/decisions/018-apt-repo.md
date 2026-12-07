# 018 — An apt repo for the Linux apps and the server

**Date:** December 2026 · **Status:** accepted

## Context

The KDE app and tofm were packaged as debs (`cpack`), installed by hand, at version 0.1 forever,
so apt never upgraded them. The Takeout server had no package at all, only a Dockerfile and
`takeout.service`.

## Decision

- **Our own apt repo** at <https://takeoutfm.com/apt>, beside the F-Droid repo, with the KDE
  app (`takeoutfm`), `tofm`, their core (`takeoutfm-core`) and the server
  (`takeoutfm-server`). Published by `apt/publish.sh` (see `apt/README.md`).
- **`takeoutfm-server`**, not `takeout`: it sorts with the other TakeoutFM packages and says
  which one is the server; it still installs `/usr/bin/takeout` and `takeout.service`.
- **The apps carry the Android apps' version** (`takeout.versionName`), `-dev` written `~dev`.
- **One suite per distribution, only `resolute` (Ubuntu 26.04) at first.** The KDE app needs
  exactly the Qt it was built with (Qt private ABI), and both apps need Qt 6.10 and the `t64`
  library names, so a package built on one distribution only installs there.
- **apt-ftparchive and a dedicated signing key**, not reprepro or aptly: nothing to install,
  and the repo is a handful of packages. A per-suite pool keeps suites independent.
- **amd64 only.** An arm64 server (Raspberry Pi hosts) needs a cgo cross-compiler for SQLite.
- **The server's service is enabled on install but only starts once configured**
  (`ConditionPathExists=` on `takeout.yaml`), since it can't run without a config.

## Ruled out

- Building on an older distribution for wider reach: the apps need Qt 6.10.
- A Flatpak instead: still wanted for other distributions (PLAN.md), but the server isn't a
  desktop app and the deb packaging already existed.
