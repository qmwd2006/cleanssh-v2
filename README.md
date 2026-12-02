# CleanSSH-V2

A standalone Android SSH terminal, split completely from Appine. It reuses the terminal
view/renderer and the terminal-only libghostty-vt JNI library copied into this repository, but
takes its byte stream from an **sshj shell**. Nothing starts Appine's guest kernel, and the APK has
no Appine dependency.

- App display name: `CleanSSH-V2`
- applicationId: `com.cleanssh.app.ssh.v2` (Android package names cannot contain `-`)
- Namespace/source package: `com.cleanssh.app.ssh.v2`
- Native library: `libcleanssh_v2.so`
- Backend: [sshj](https://github.com/hierynomus/sshj) 0.38.0, password or private-key auth
- Host profiles, Keystore-encrypted credentials, TOFU host keys
- Shared credentials: username plus password or private key; RSA-3072 generation, private-key
  import, private/public key export, and masked secret editors that never render key material
- Command snippets: a shared library; each host selects snippets that run after connect/reconnect
  and can run them from the terminal menu
- Service-owned SSH sessions with foreground notification, keepalive, automatic reconnect and
  task-removal recovery
- Multiple SSH tabs in one activity; numbered tab bar with tab list, close, new-tab, host manager
  and overflow actions
- A Termux-style extra keys row (Esc/Tab/Ctrl/Alt/Shift, arrows, Home/End, symbols, function keys)
- Multi-hop: a host's `Jump hosts` are saved host names, in order; each hop uses its own credentials
- Port forwards: managed profiles linked to a connection
  - Local (`L`) or remote (`R`), source port, target host and target port
  - Per-profile enable switch; enabled profiles start on connect
  - Optional browser open for local forwards
  - Legacy per-host `L/R` lines are migrated automatically
- The terminal follows the system light/dark mode by default; Settings can force dark or light and
  choose a terminal font size from 8 to 24 dp

## Build

Prerequisites: JDK 21, Android SDK 37, NDK 29.0.14206865, Zig 0.17.0, Rust with the
`aarch64-linux-android` target, and cargo-ndk.

```sh
scripts/fetch-ghostty
cd android
./gradlew :app:assembleDebug
```

The `:app:buildRust<Variant>` task builds `hosts/android-ssh` with cargo-ndk. The crate includes
`hosts/android/src/vt.rs` under its `terminal-only` cfg and compiles `vt.c` + libghostty-vt; no
Appine kernel, SQLite or Venus decoder is linked. CI builds and lints the same artifact.

### GitHub signing secrets

CI signs both `debug` and `release` with the same key. Add these repository secrets:

- `ANDROID_KEYSTORE_BASE64` — base64 of the JKS/PKCS12 keystore
- `ANDROID_KEYSTORE_PASSWORD`
- `ANDROID_KEY_ALIAS`
- `ANDROID_KEY_PASSWORD`

The workflow decodes the keystore to a temporary file; Gradle reads
`ANDROID_KEYSTORE_PATH`, `ANDROID_KEYSTORE_PASSWORD`, `ANDROID_KEY_ALIAS` and
`ANDROID_KEY_PASSWORD`. Without `ANDROID_KEYSTORE_BASE64`, CI warns and falls back to the default
debug key; local builds do the same.

## Limits

- Sessions are owned by `SshSessionService`; removing the task keeps them alive while the
  foreground service runs. Closing all tabs or stopping the service closes the shell.
- Keyboard resize behavior and its remaining vertical double-resize risk are documented in
  [`docs/terminal-keyboard-resize.md`](docs/terminal-keyboard-resize.md).
- Host key trust is TOFU and records the fingerprint without a confirmation UI.
- Backups are disabled; `res/xml/data_extraction_rules.xml` excludes all data from Android 12+
  cloud backup/device transfer.
- Remote forwarding listens on `127.0.0.1` only; a server may reject `tcpip-forward`.
- No SFTP/SCP, no dynamic SOCKS (-D), no agent forwarding.
- `sshj` references optional GSS classes absent on Android; lint's `InvalidPackage`, `MissingClass`
  and `TrustAllX509TrustManager` checks are disabled for them. The app never selects GSS auth.
- Android's built-in `BC` provider lacks X25519; the app replaces it with bcprov 1.75 in-process
  before connecting so sshj's curve25519-sha256 works.

## License

AGPL-3.0-or-later. The terminal UI and native terminal subset are derived from Appine under the
same license; sshj, BouncyCastle, AndroidX and libghostty-vt keep their own licenses.