# APT keyring

`itsaky.asc` is the public key that signs `packages.androidide.com` — the APT repository the
embedded terminal installs packages from.

**It is the same key the terminal bootstrap already trusts** (fingerprint
`C81536F0 0D0A838A EB7DBBE2 521D9A6E 171FFD55`, UID `Akash Yadav <itsaky01@gmail.com>`). The
copy shipped inside the bootstrap zip expired on **2025-02-18**, which made every `pkg`
command fail with `EXPKEYSIG 521D9A6E171FFD55` and left the IDE setup unable to install
anything. The owner has since extended the expiry to **2030-02-03**; this file is that
refreshed certificate.

So this is a renewed expiry date, not a new party to trust, and signature verification stays
on — we are not marking the repository as trusted-without-verification.

`AptKeyring` (in `core/common`) installs it over the expired copy at runtime.

Regenerate with:

```sh
curl -fsSL -o itsaky.asc \
  "https://keys.openpgp.org/vks/v1/by-fingerprint/C81536F00D0A838AEB7DBBE2521D9A6E171FFD55"

# the de-armored key must hash to this:
sed -e '1,/^$/d' -e '/^=/d' -e '/^-----END/d' itsaky.asc | base64 -d | sha256sum
# e7c8b536c742e37ad6dbbdb7bdc46dc9ba15c34d00939d15d28443d5823c3b72   (as of 2026-07-25)
```

The hash changes if new certifications are uploaded to the keyserver; the fingerprint is what
must stay the same.