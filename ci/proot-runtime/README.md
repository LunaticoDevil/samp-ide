# PRoot runtime spike

This directory builds the Android ARM64 PRoot launcher required to test the official Linux OpenCode
binary. It does not install a rootfs or change the app runtime.

## Pinned input boundary

- the AndroidIDE package toolchain is checked out at an exact commit;
- the container image is selected by OCI digest;
- Android NDK r26b is provisioned by the pinned toolchain with its official SHA-256;
- every package source has an expected SHA-256 in its recipe;
- CI rejects a PRoot binary that references the `com.termux` prefix;
- CI uploads PRoot and its two runtime dependencies with generated checksums.

The package inputs are reproducible, but the 2023 package framework does not normalize every file
timestamp. Two clean builds are not yet guaranteed to produce byte-identical `.deb` files.
`SHA256SUMS` travels inside the Actions artifact and detects accidental corruption; it is not an
independent signature for copies redistributed outside the original immutable workflow run.

The package recipes are based on the corresponding Termux recipes and retain their upstream
licenses. The resulting PRoot package is GPL-2.0-or-later, `libtalloc` is LGPL-3.0-or-later, and
`libandroid-shmem` is BSD-3-Clause. Corresponding source URLs and hashes are preserved in
`runtime-manifest.json`.

The PRoot overlay changes one diagnostic string that hardcodes `com.termux`; it does not change
path translation or process behavior. The patch name is recorded in the manifest.

## Exit gate

The CI artifact proves only that the Android ARM64 packages build with the app prefix. F3-g remains
open until an APK on the target device performs both checks:

1. run the pinned official OpenCode binary inside the pinned Debian rootfs through this PRoot;
2. complete one ACP `initialize` exchange with the canonical project mounted at `/workspace`.

PRoot is not a sandbox. The device test must not bind host storage, host HOME, the Termux prefix,
`/data`, `/system`, `/vendor` or `/apex` into the guest.
