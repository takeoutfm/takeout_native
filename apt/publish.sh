#!/bin/sh
# Builds the Linux apps and the Takeout server as .debs and adds them to the apt repo (see
# README.md).
#
#   apt/publish.sh            build, add to the repo, sign its index
#   apt/publish.sh --deploy   ... and upload it (rsync to remote= in $APT_DIR/config)
#
# APT_DIR is the repo (config, gnupg/ with the signing key, public/ as served); default ~/apt.
# TAKEOUT_SERVER is the server checkout; default ~/projects/takeout.
set -eu
umask 022

root=$(cd "$(dirname "$0")/.." && pwd)
repo=${APT_DIR:-$HOME/apt}
server=${TAKEOUT_SERVER:-$HOME/projects/takeout}
# One suite per distribution the apps are built for: their dependencies (Qt, KF6, FTXUI)
# only hold where they were built (docs/decisions). This publishes the suite of the release
# it runs on; the others in the repo stay as they are.
suites="resolute stonking"
suite=$(lsb_release -cs)
arch=amd64
# Versions of each package kept in the repo; older ones are removed.
keep=3

deploy=
case "${1:-}" in
    --deploy) deploy=1 ;;
    "") ;;
    *) echo "usage: $0 [--deploy]" >&2; exit 2 ;;
esac

export GNUPGHOME=$repo/gnupg
# The packages' maintainer (DEBFULLNAME, DEBEMAIL), kept out of git with the rest of the config.
conf() { [ ! -f "$repo/config" ] || sed -n "s/^$1=//p" "$repo/config"; }
DEBFULLNAME=$(conf DEBFULLNAME)
DEBEMAIL=$(conf DEBEMAIL)
[ -n "$DEBEMAIL" ] || { echo "no DEBEMAIL= in $repo/config (the packages' maintainer)" >&2; exit 1; }
export DEBFULLNAME DEBEMAIL
[ -d "$GNUPGHOME" ] || { echo "no signing key in $GNUPGHOME (see apt/README.md)" >&2; exit 1; }
[ -d "$server/cmd/takeout" ] || { echo "no server checkout in $server (TAKEOUT_SERVER)" >&2; exit 1; }
case " $suites " in
    *" $suite "*) ;;
    *) echo "no suite for $suite (suites= in $0: $suites)" >&2; exit 1 ;;
esac
command -v apt-ftparchive >/dev/null || { echo "apt-ftparchive not found (apt install apt-utils)" >&2; exit 1; }

# The Linux apps carry the Android apps' version (linux/CMakeLists.txt reads gradle.properties).
export JAVA_HOME=${JAVA_HOME:-/usr/lib/jvm/java-17-openjdk-amd64}
build=$root/linux/build-release
cmake -S "$root/linux" -B "$build" -G Ninja -DCMAKE_BUILD_TYPE=Release >/dev/null
cmake --build "$build"
version=$(sed -n 's/^takeout\.versionName=//p' "$root/gradle.properties" | tr - '~')
(cd "$build" && rm -f ./*.deb && cpack >/dev/null)

dist=$(mktemp -d)
trap 'rm -rf "$dist"' EXIT
"$server/build/deb.sh" "$dist"

pool=$repo/public/pool/$suite/main
for deb in "$build"/takeoutfm-core_"$version"_$arch.deb "$build"/takeoutfm_"$version"_$arch.deb \
        "$build"/tofm_"$version"_$arch.deb "$dist"/takeoutfm-server_*_$arch.deb; do
    [ -f "$deb" ] || { echo "missing $deb" >&2; exit 1; }
    name=$(dpkg-deb -f "$deb" Package)
    dest=$pool/$name/$(basename "$deb")
    if [ -e "$dest" ]; then
        # Same version already published: it stays as it was (a rebuild differs byte for byte).
        echo "$name $(dpkg-deb -f "$deb" Version) is already in the repo; raise the version to publish a new one"
        continue
    fi
    mkdir -p "$pool/$name"
    cp "$deb" "$dest"
    # Keep the newest $keep versions.
    ls "$pool/$name"/*.deb | sort -V | head -n -$keep | xargs -r rm -f
done

# The index: Packages for the suite, then Release, signed (InRelease and Release.gpg).
cd "$repo/public"
bin=dists/$suite/main/binary-$arch
mkdir -p "$bin"
apt-ftparchive packages "pool/$suite" > "$bin/Packages"
gzip -9nkf "$bin/Packages"
xz -kf "$bin/Packages"
apt-ftparchive \
    -o APT::FTPArchive::Release::Origin=TakeoutFM \
    -o APT::FTPArchive::Release::Label=TakeoutFM \
    -o APT::FTPArchive::Release::Suite=$suite \
    -o APT::FTPArchive::Release::Codename=$suite \
    -o APT::FTPArchive::Release::Architectures=$arch \
    -o APT::FTPArchive::Release::Components=main \
    -o APT::FTPArchive::Release::Description="TakeoutFM apps and server" \
    release "dists/$suite" > "$repo/Release.tmp"
mv "$repo/Release.tmp" "dists/$suite/Release"
rm -f "dists/$suite/InRelease" "dists/$suite/Release.gpg"
gpg --batch --yes --clearsign -o "dists/$suite/InRelease" "dists/$suite/Release"
gpg --batch --yes --armor --detach-sign -o "dists/$suite/Release.gpg" "dists/$suite/Release"
# The public key users add (Signed-By).
gpg --batch --yes --export -o takeoutfm.gpg

echo "$suite:"
sed -n 's/^Package: //p; s/^Version: /  /p' "$bin/Packages" | paste - - | sort -V
if [ -n "$deploy" ]; then
    # Where to upload (an rsync destination), kept out of git like F-Droid's serverwebroot.
    remote=$(conf remote)
    [ -n "$remote" ] || { echo "no remote= in $repo/config" >&2; exit 1; }
    rsync -av --delete "$repo/public/" "$remote/"
fi
