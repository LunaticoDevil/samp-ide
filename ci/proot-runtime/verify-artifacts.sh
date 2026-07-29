#!/usr/bin/env bash
set -euo pipefail

output_dir=${1:?"usage: verify-artifacts.sh OUTPUT_DIR MANIFEST"}
manifest=${2:?"usage: verify-artifacts.sh OUTPUT_DIR MANIFEST"}

proot_deb="$output_dir/proot_5.1.107.88_aarch64.deb"
talloc_deb="$output_dir/libtalloc_2.4.3_aarch64.deb"
shmem_deb="$output_dir/libandroid-shmem_0.7_aarch64.deb"

test -f "$proot_deb"
test -f "$talloc_deb"
test -f "$shmem_deb"

test "$(dpkg-deb -f "$proot_deb" Package)" = proot
test "$(dpkg-deb -f "$proot_deb" Version)" = 5.1.107.88
test "$(dpkg-deb -f "$proot_deb" Architecture)" = aarch64
proot_depends=$(dpkg-deb -f "$proot_deb" Depends)
test "$proot_depends" = "libandroid-shmem, libtalloc"

test "$(dpkg-deb -f "$talloc_deb" Package)" = libtalloc
test "$(dpkg-deb -f "$talloc_deb" Version)" = 2.4.3
test "$(dpkg-deb -f "$talloc_deb" Architecture)" = aarch64

test "$(dpkg-deb -f "$shmem_deb" Package)" = libandroid-shmem
test "$(dpkg-deb -f "$shmem_deb" Version)" = 0.7
test "$(dpkg-deb -f "$shmem_deb" Architecture)" = aarch64

python3 - "$manifest" <<'PY'
import json
import sys

with open(sys.argv[1], encoding="utf-8") as source:
    manifest = json.load(source)

expected = {
    "schemaVersion": 1,
    "architecture": "aarch64",
    "appPrefix": "/data/data/com.itsaky.androidide/files/usr",
    "build": {
        "terminalPackagesRepository": "https://github.com/AndroidIDEOfficial/terminal-packages.git",
        "terminalPackagesCommit": "0c82b58d6d521948d25808a8bc2840a303341cb4",
        "builderImage": "ghcr.io/termux/package-builder@sha256:fa23eb4238ef8eda877cd991a06152ce76e9f274d1cae0d42f28fee3e5cd6016",
        "androidNdkVersion": "26b",
        "androidNdkSha256": "ad73c0370f0b0a87d1671ed2fd5a9ac9acfd1eb5c43a7fbfbd330f85d19dd632",
    },
    "packages": {
        "proot": {
            "version": "5.1.107.88",
            "commit": "7b8181ae44aefac377d8ae11664d80962ce5b743",
            "sourceUrl": "https://github.com/termux/proot/archive/v5.1.107.88.zip",
            "sourceSha256": "07afb6c4540ef50d49519e62c76c3c021990cc36e121dd1348c6eb52c9c35f81",
            "license": "GPL-2.0-or-later",
            "patches": ["0001-use-generic-termux-exec-path.patch"],
        },
        "libtalloc": {
            "version": "2.4.3",
            "sourceUrl": "https://www.samba.org/ftp/talloc/talloc-2.4.3.tar.gz",
            "sourceSha256": "dc46c40b9f46bb34dd97fe41f548b0e8b247b77a918576733c528e83abd854dd",
            "license": "LGPL-3.0-or-later",
        },
        "libandroidShmem": {
            "version": "0.7",
            "commit": "7f0bd7e25dbdd146265aff7c6a890029e374622d",
            "sourceUrl": "https://github.com/termux/libandroid-shmem/archive/refs/tags/v0.7.tar.gz",
            "sourceSha256": "1e5ff8459bc0a8c229dd8a94b27d119987e09ef3414331c2b5ebfff20b98e867",
            "license": "BSD-3-Clause",
        },
    },
    "guest": {
        "debianTag": "bookworm-20260713-slim",
        "debianRegistry": "registry-1.docker.io/library/debian",
        "debianArm64ManifestSha256": "9b67294679b30e5d6ab257b40594feeb4a4b81f7fcf4131f4decf0d6a212a9b0",
        "debianArm64LayerSha256": "53bb9e501f1803aca595be8d902a62cea6bf4d996ce6f7dfe16c1c97be343e6c",
        "opencodeVersion": "1.18.9",
        "opencodeCommit": "f28d72d15e00f51f7e30f9cbf08b810f292bb3ee",
        "opencodeReleaseUrl": "https://github.com/anomalyco/opencode/releases/tag/v1.18.9",
        "opencodeAsset": "opencode-linux-arm64.tar.gz",
        "opencodeAssetSha256": "b16bd7593ea960a25d9c6849b3023bcd9b9244a6f51675341fd2052043b0670f",
    },
}
if manifest != expected:
    raise SystemExit("Runtime manifest differs from the audited pins")
PY

staging=$(mktemp -d)
trap 'rm -rf "$staging"' EXIT

dpkg-deb -x "$proot_deb" "$staging/proot"
dpkg-deb -x "$talloc_deb" "$staging/talloc"
dpkg-deb -x "$shmem_deb" "$staging/shmem"

relative_prefix="data/data/com.itsaky.androidide/files/usr"
proot_prefix="$staging/proot/$relative_prefix"
talloc_prefix="$staging/talloc/$relative_prefix"
shmem_prefix="$staging/shmem/$relative_prefix"

proot="$proot_prefix/bin/proot"
termux_chroot="$proot_prefix/bin/termux-chroot"
loader="$proot_prefix/libexec/proot/loader"
talloc="$talloc_prefix/lib/libtalloc.so"
shmem="$shmem_prefix/lib/libandroid-shmem.so"

test -x "$proot"
test -x "$termux_chroot"
test -f "$loader"
test -f "$talloc"
test -f "$shmem"
test -f "$proot_prefix/share/doc/proot/COPYING"
test -f "$talloc_prefix/share/doc/libtalloc/LICENSE"
test -f "$shmem_prefix/share/doc/libandroid-shmem/LICENSE"

python3 - "$proot" "$loader" "$talloc" "$shmem" <<'PY'
import re
import subprocess
import sys

proot, loader, talloc, shmem = sys.argv[1:]
expected_needed = {
    proot: ["libtalloc.so.2", "libandroid-shmem.so", "libc.so"],
    talloc: ["libc.so"],
    shmem: ["liblog.so", "libc.so"],
}
expected_runpath = "/data/data/com.itsaky.androidide/files/usr/lib"

for path in (proot, loader, talloc, shmem):
    header = subprocess.run(
        ["readelf", "-h", path], check=True, text=True, capture_output=True
    ).stdout
    if not re.search(r"Machine:\s+AArch64", header):
        raise SystemExit(f"Unexpected ELF architecture: {path}")

for path, expected in expected_needed.items():
    dynamic = subprocess.run(
        ["readelf", "-d", path], check=True, text=True, capture_output=True
    ).stdout
    needed = re.findall(r"Shared library: \[([^]]+)]", dynamic)
    runpaths = re.findall(r"Library runpath: \[([^]]+)]", dynamic)
    if needed != expected:
        raise SystemExit(f"Unexpected DT_NEEDED for {path}: {needed!r}")
    if runpaths != [expected_runpath]:
        raise SystemExit(f"Unexpected RUNPATH for {path}: {runpaths!r}")

program_headers = subprocess.run(
    ["readelf", "-l", proot], check=True, text=True, capture_output=True
).stdout
if "/system/bin/linker64" not in program_headers:
    raise SystemExit("Unexpected PRoot ELF interpreter")
PY

strings "$proot" | grep -F '/data/data/com.itsaky.androidide/files/usr' >/dev/null
grep -F '/data/data/com.itsaky.androidide/files/usr' "$termux_chroot" >/dev/null

for prefix in "$proot_prefix" "$talloc_prefix" "$shmem_prefix"; do
  while IFS= read -r -d '' file; do
    if strings "$file" | grep -F '/data/data/com.termux' >/dev/null; then
      printf '%s\n' "Unexpected com.termux prefix in $file" >&2
      exit 1
    fi
  done < <(find "$prefix" -type f -print0)

  while IFS= read -r -d '' link; do
    target=$(readlink "$link")
    case "$target" in
      *'/data/data/com.termux'*)
        printf '%s\n' "Unexpected com.termux symlink in $link" >&2
        exit 1
        ;;
    esac
  done < <(find "$prefix" -type l -print0)
done

sha256sum "$proot_deb" "$talloc_deb" "$shmem_deb" "$manifest"
