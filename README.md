# NPV Forge

An Android app that turns tunnel configs into configs **NPV Tunnel** imports.

Paste a link, open a file, get something you can add to the client. Everything
happens on the phone: the app has no network code at all.

## What goes in

| Input | Notes |
| --- | --- |
| `.npvt` file | The NPV Tunnel export container, read and written here |
| `npvt://`, `npvt-ssh://` | Both the base64-JSON link and a link carrying a whole `NPVT1` document |
| `.npvs` open export (`NPVO1`) | The unencrypted export; every config in it |
| `vless://` | Query parameters mapped onto NPV's `v2rayProfile` fields |
| `vmess://` | The base64-JSON form and the URI form |
| `trojan://` | |
| v2ray JSON | A whole client config, or a bare outbound |

Several links at once are fine, one per line or several on one line.

## What comes out

| Output | |
| --- | --- |
| `.npvt` file | Three white-box counter-mode parts, the same container the client writes |
| `.npvs` open export | `NPVO1` plus JSON, every config in one file |
| `npvt://` link | One config, base64 JSON |
| `vless://` / `vmess://` / `trojan://` | The V2Ray share link a config maps back to |

Files go to Downloads and can be shared straight from the app.

## What it does not do

- **Encrypted `.npvs` containers are not read.** NPVS generation 1 and 2, with a
  creator passphrase or an app key, are out of scope for this build. Only the
  open `NPVO1` export is.
- The other formats `tunnelcodec` reads — `.hc`, `.ehi`, `.hat`, `.slip`, `.tls`,
  `.dark`, `soar://` — are not ported.
- Shadowsocks configs pass through untouched, but there is no `ss://` parser.
- No update checker, and no telemetry. The app never makes a network request.

## The cipher

NPV Tunnel encrypts `.npvt` parts with a white-box substitution-permutation
network whose lookup tables are protocol constants of the client, not a user
key. `codec/` carries the same tables `tunnelcodec` ships
(`npvt_tables.json.gz`) and the same construction, translated to Kotlin. The
tests include a container produced by the Python implementation, so the two are
checked against each other rather than only against themselves.

## Build

```bash
export ANDROID_HOME=/path/to/android-sdk    # platform 37.2, build-tools 37.0.0
./gradlew :app:assembleRelease
```

The release build is signed with the debug key on purpose: this is a build for
installing on a phone, not for a store.

## Layout

- `codec/` — pure Kotlin, no Android types, unit-tested on the JVM: the cipher,
  the containers, the links.
- `app/` — Compose UI, Material 3 Expressive, one screen.

## Licence

Apache License 2.0, the same terms as TunnelConnect, whose `tunnelcodec` this
app's codec is a translation of.
