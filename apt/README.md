# apt repo

The KDE app, `tofm` and the Takeout server are published in our own apt repo,
<https://takeoutfm.com/apt> (decision [018](../docs/decisions/018-apt-repo.md)). The repo lives
outside git in `~/apt`, like the F-Droid repo in `~/fdroid`:

| Path | What |
|---|---|
| `~/apt/config` | `remote=host:/path`, where `--deploy` uploads `public/` (rsync); `DEBFULLNAME=` and `DEBEMAIL=`, the packages' maintainer |
| `~/apt/gnupg/` | the repo's signing key (its own `GNUPGHOME`, apart from personal keys) |
| `~/apt/public/` | what's served: `dists/`, `pool/`, `takeoutfm.gpg` (the public key) |

Keep `~/apt/gnupg`: everyone who added the repo trusts that key, and a new one means every
user fetching the key again. Its revocation certificate is in `gnupg/openpgp-revocs.d/`. The
key is ed25519 and doesn't expire; `gpg --show-keys ~/apt/public/takeoutfm.gpg` shows its
fingerprint.

## Packages

| Package | From | Version |
|---|---|---|
| `takeoutfm-core` | `linux/` (`cpack`): `libtakeout.so`, private to the apps | `takeout.versionName` in `gradle.properties`, `-` written `~` (`3.2.0~dev`, which apt sorts before `3.2.0`) |
| `takeoutfm` | `linux/`: the KDE app | the same |
| `tofm` | `linux/`: the terminal client | the same |
| `takeoutfm-server` | `~/projects/takeout`, `make deb` (`build/deb.sh`): `/usr/bin/takeout`, `takeout.service`, the `takeout` user | `Version` in `takeout.go` |

The server's service is enabled on install but only starts once `/var/lib/takeout/takeout.yaml`
(or `/etc/takeout/takeout.yaml`) exists (`ConditionPathExists=` in `takeout.service`); then
`systemctl start takeout`.

## Suites

One suite per distribution, named by codename: only `resolute` (Ubuntu 26.04) so far. The apps
are tied to the libraries they're built against: the KDE app needs exactly the Qt it was built
with (`qt6-base-private-abi (= 6.10.2)`), both need Qt 6.10, and tofm needs FTXUI 5. So a suite
is built on that distribution (`publish.sh` refuses any other). When Ubuntu updates Qt, rebuild
and publish, or `takeoutfm` holds back the upgrade.

Adding a distribution means building there (a container) and a second `suite` in
`publish.sh`; each suite has its own pool (`pool/<suite>/`).

## Releasing

1. Raise the versions: `gradle.properties` (and `apple/project.yml`) for the apps, as for
   F-Droid; `takeout.go` for the server. A version already in the repo isn't replaced, so
   unchanged ones are skipped.
2. `apt/publish.sh` — builds the Linux apps (`linux/build-release`) and the server, copies the
   debs into `~/apt/public/pool/resolute/main/<package>/`, keeps the newest 3 versions of each,
   writes the index with `apt-ftparchive` and signs it (`InRelease`, `Release.gpg`).
3. `apt/publish.sh --deploy` uploads `~/apt/public/` (rsync to `remote=` in `~/apt/config`).

## Testing

In a clean container, against a local copy (`python3 -m http.server 8765 --bind 127.0.0.1` in
`~/apt/public`):

```
docker run --rm -it --network host ubuntu:26.04
apt-get update && apt-get install -y curl ca-certificates
curl -fsSLo /usr/share/keyrings/takeoutfm.gpg http://127.0.0.1:8765/takeoutfm.gpg
printf 'Types: deb\nURIs: http://127.0.0.1:8765\nSuites: resolute\nComponents: main\nSigned-By: /usr/share/keyrings/takeoutfm.gpg\n' > /etc/apt/sources.list.d/takeoutfm.sources
apt-get update && apt-get install -y takeoutfm tofm takeoutfm-server
```

## Installing (for users)

```
sudo curl -fsSLo /usr/share/keyrings/takeoutfm.gpg https://takeoutfm.com/apt/takeoutfm.gpg
printf 'Types: deb\nURIs: https://takeoutfm.com/apt\nSuites: resolute\nComponents: main\nSigned-By: /usr/share/keyrings/takeoutfm.gpg\n' | sudo tee /etc/apt/sources.list.d/takeoutfm.sources
sudo apt update && sudo apt install takeoutfm tofm
```
