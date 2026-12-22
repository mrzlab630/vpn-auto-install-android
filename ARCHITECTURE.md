# VPN AutoInstall Android — M2

The Android app is a local, locked workspace for server records, VPN profiles and
cloud account credentials. M2 adds the core deployment engine and bundled
scripts to the M1 storage, protection settings and adaptive shell. Servers and
Vultr are still UI placeholders; the cloud client is not part of this milestone.

## Modules and entry points

- `:core` — Android library, namespace `com.vpnautoinstall.core`, no Compose.
  - `model`: server/SSH records, VPN settings, results and profiles, cloud and
    Vultr DTOs, diagnostics, proxies, secrets and non-secret vault policy.
  - `crypto`: lightweight BC X25519 agreement and Ed25519 seed, signature,
    SSH public-key blob and fingerprint helpers.
  - `vault`: Android Keystore key wrapping, authenticated file IO and a
    Kotlin-serialization snapshot repository.
  - `net`: HTTP CONNECT and SOCKS5/SOCKS5H tunnels, with a delayed-connect
    socket factory and a JSch proxy adapter.
  - `deploy`: script assembly, settings validation, protocol-specific server
    bundles, action plans and the REALITY TLS 1.3 / ALPN h2 preflight.
  - `ssh`: strict host-key verification, in-memory authentication, private
    SFTP staging, timed command execution and redacted result parsing.
- `:app` — application ID `com.vpnautoinstall.android`, source namespace
  `com.vpnautoinstall.app`. `VpnAutoInstallApp` creates one `AppContainer`
  and observes the process lifecycle. `MainActivity` owns the system prompts,
  secure window and the locked/unlocked composition boundary.
  - `lock`: `BiometricHelper` and the process-local `LockController`.
  - `ui`: Obsidian/Aurora Material 3 dark theme, Russian UI, bottom navigation
    below 840 dp and a navigation rail at 840 dp or wider.
  - `ui/util`: secure window handling and sensitive clipboard copying.
  - `AssetScriptSource`: reads the five original Bash assets. The container
    verifies their raw SHA-256 hashes before exposing its script assembler.

## Deployment boundary

1. On an IO thread, use `DeployPlanner` with the app's assembler. Only install
   generates credentials. Keep the bundle private; the SSH result frame
   contains server metadata, not client passwords, UUIDs or private keys.
2. `SshExecutor.executePlan` probes the REALITY donor before opening SSH.
   The platform TLS 1.3 and ALPN APIs require Android 10+. SSH uses strict
   verification: first use requires an explicit approval or a matching
   provisioned pin, and a changed key is never accepted by the callback.
   SOCKS5H needs the original hostname; a future OkHttp client must also
   avoid resolving the target in its DNS stage before socket creation.
3. Root runs the staged installer. Under sudo, the trusted code is streamed
   from the app only after the ready marker. Check, status, detect and
   uninstall run over stdin without uploading credentials. Both the script
   EXIT trap and SFTP cleanup handle staging; detection is capped at 4096 bytes.
4. Only sanitized progress lines reach the log callback. A successful exit
   and a complete result frame are both required; removal also requires
   explicit confirmation in that frame.

## Access and data flow

1. Cold start always shows the lock screen. Successful system authentication
   opens the UI; manual lock or background timeout removes the shell. A
   monotonic clock check on return covers a suspended process timer.
2. Preferences DataStore stores only screenshot policy and timeout. Defaults:
   protected window and immediate background lock. The lock screen always
   uses `FLAG_SECURE`, even when the unlocked UI opts out.
3. `AppContainer.withVault` serializes repository work on `Dispatchers.IO`.
   UI access requires an unlocked foreground. An unlocked foreground can
   issue an independent closeable service lease for work spanning a UI lock.
   A lease neither unlocks the UI nor survives process death.
4. Settings opens the real repository and projects only record/account counts
   into Compose. A failed open is shown with a retry, not as an empty vault.
   Credentials stay out of preferences, saved state and diagnostics.
5. The clipboard helper marks clips sensitive and schedules a 60-second
   check of the copy ID and text digest. Android can deny clipboard inspection
   when the app lacks focus; an unverifiable clip is never cleared.

## On-disk format

- Under `noBackupFilesDir/vault`, `vault.key` is a random 32-byte DEK wrapped
  by the non-exportable AndroidKeyStore key `vpn.vault.master.v1`.
  Layout: 12-byte IV followed by AES-GCM ciphertext and 16-byte tag;
  AAD: `vpnvault:v1:wrapped-dek`.
- `<storeName>.vlt` is the four-byte ASCII marker `VLT1` followed by Tink
  AES-GCM output. AAD is UTF-8 `vpnvault:v1:<storeName>`. The `vault`
  store holds one JSON `VaultData` snapshot. Only an absent payload is empty.
- `known_hosts.vault` uses that same envelope with its own filename as
  store name. It stores one SSH wire key per host/port, independently of
  server snapshot updates, so changing algorithms cannot bypass a pin.
- Both writes sync ciphertext to a sibling temporary file and atomically
  replace the destination. Authentication failures, missing keys and
  malformed data are not resets. The app disables backup, device transfer
  of app data, cleartext traffic and non-system trust roots.

## Build and verification

JDK 17, Gradle 8.14.8, AGP 8.7.3, Kotlin 2.0.21, Android API 26–35.
Dependencies are pinned in `gradle/libs.versions.toml`.

```sh
export JAVA_HOME=/usr/lib/jvm/java-17-openjdk-amd64
./gradlew --version
./gradlew :core:testDebugUnitTest --console=plain
./gradlew :app:testDebugUnitTest --console=plain
./gradlew :app:assembleDebug :app:lintDebug --console=plain
```

Local tests cover key vectors, SSH encoding and pins, redaction, authenticated
storage, snapshot round trips, proxy handshakes, script hashes, configuration,
deployment plans, timeouts and lease isolation. Hardware backing, system
prompts, screenshot policy and clipboard restrictions depend on the Android device.
