# VPN AutoInstall Android — M1–M5

The Android app is a local, locked workspace for server records, VPN profiles and
cloud account credentials. The Vultr tab manages accounts, cloud instances,
new purchases and VPN installation. Servers lists the encrypted library, starts
direct SSH installs on existing hosts, opens saved client profiles and runs
individual or fleet diagnostics. The app does not establish a VPN tunnel.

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
  - `cloud`: blocking Vultr v2 API over OkHttp. The production origin is
    fixed. Only the internal test constructor accepts a loopback HTTP server.
    Redirects and implicit retries are disabled. The client rebuilds paged
    requests from validated cursor tokens and never follows pagination URLs.
  - `deploy`: script assembly, settings validation, protocol-specific server
    bundles, action plans and the REALITY TLS 1.3 / ALPN h2 preflight.
  - `ssh`: strict host-key verification, in-memory authentication, private
    SFTP staging, timed command execution and redacted result parsing.
  - `profile`: deterministic client URIs from the exact installation bundle,
    desktop TXT/JSON exchange and portable password-encrypted server backups.
  - `probe`: direct TCP, TLS and QUIC checks through a socket provider,
    ordered verdict synthesis and a coroutine fleet runner with four permits.
- `:app` — application ID `com.vpnautoinstall.android`, source namespace
  `com.vpnautoinstall.app`. `VpnAutoInstallApp` creates one `AppContainer`
  and observes the process lifecycle. `MainActivity` owns the system prompts,
  secure window and the locked/unlocked composition boundary.
  - `lock`: `BiometricHelper` and the process-local `LockController`.
  - `ui`: Obsidian/Aurora Material 3 dark theme, Russian UI, bottom navigation
    below 840 dp and a navigation rail at 840 dp or wider.
  - `ui/util`: secure window handling and sensitive clipboard copying.
  - `ui/deploy`: direct SSH check, protocol configuration and live installation.
  - `probe`: Android active-network sockets and a runner that combines
    read-only SSH status or detection with direct device checks.
  - `ui/diagnostics`: shared inspector panels, in-memory fleet results,
    per-parameter explanations, profile shortcuts and local removal.
  - `ui/qr`: ZXing QR display, paging, temporary brightness override, client
    intents and explicit plaintext profile export.
  - `ui/vultr`: the account and VPS hub, inspector, purchase wizard and live
    job detail. The inspector uses the read-only detector; deletion requires
    both a warning and an exact hostname check against the current instance.
  - `provisioning`: Room job checkpoints, a single process-wide coordinator,
    a non-exported dataSync service, and an SSH runner using the core planner.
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
   The cloud client's proxy DNS adapter passes the original hostname into
   the socket factory without resolving it locally, including for SOCKS5H.
3. Root runs the staged installer. Under sudo, the trusted code is streamed
   from the app only after the ready marker. Check, status, detect and
   uninstall run over stdin without uploading credentials. Both the script
   EXIT trap and SFTP cleanup handle staging; detection is capped at 4096 bytes.
4. Only sanitized progress lines reach the log callback. A successful exit
   and a complete result frame are both required; removal also requires
   explicit confirmation in that frame.
5. Both installation paths combine the remote metadata with the original
   bundle, without regenerating credentials. Hysteria 2 self-signed profiles
   require a certificate pin; REALITY links carry the public key only.
   The QR limit is 2953 printable ASCII bytes. The direct wizard checks SSH
   and obtains first-use consent before configuring the protocol. Its running
   install owns a scoped lease, but unlike Vultr it has no Room resume job.

## Diagnostics and fleet checks

1. Servers filters a projection of the library, not decrypted credentials.
   One check and **Проверить все** use the same runner. The runner releases
   the vault mutex before network IO. A coroutine semaphore bounds the
   batch to four concurrent server checks; immutable snapshots keyed by
   record ID reach the UI as each finishes. Locking cancels the fleet
   and clears its results. Nothing is written to Room or the vault by
   verdict synthesis.
2. The SSH leg uses the configured proxy, strict host pins and the existing
   read-only status plan (or detector for SSH-only records). The Vultr
   inspector matches account, instance and address; without a local match
   it makes only external TCP checks on ports 22 and 443, not API requests.
   Missing or failed SSH still permits direct observations, not an attribution
   of filtering.
3. `AndroidDirectSocketProvider` captures the active network for DNS and
   TCP/UDP binding. The sockets do not traverse the configured SSH proxy;
   this does not bypass a system VPN. Direct TCP checks the SSH port and,
   for TCP services, the VPN listener (4 s each). Android 10+ uses platform
   TLS 1.3 with SNI, HTTPS endpoint verification and ALPN (h2, http/1.1),
   sharing 5 s between connect and handshake. Older systems report a skip.
4. Hysteria 2 and NaiveProxy QUIC use a 1200-byte reserved-version
   (`0x0a0a0a0a`) datagram with a 3 s reply timeout. A long header from
   the target is evidence of a response, not successful VPN authentication.
   Hysteria 2 with Salamander skips the unmasked probe. Hysteria 2 does
   not require TCP on its VPN port.
5. Verdict priority: external-only/SSH error, stopped service or missing
   socket, suspected TLS/SNI interruption after successful TCP, IP/port,
   UDP with reachable direct IP, certificate/protocol, then no blocking
   detected. The breakdown retains measured times and skipped checks.
   Local removal deletes the library record and its installation bundle,
   not host pins, running services or a Vultr instance. A resumable job
   must finish or be cancelled before its credentials can be removed.

## Provisioning and recovery

1. The purchase sheet confirms the account, monthly price and disabled
   extras. Room inserts a new UUID and unique `vpnai-<uuid>` tag in
   `CREATED` before the service starts. Installing on an existing VPS
   instead starts with its ID and skips the purchase path.
2. The service and coordinator exclude duplicate starts per job. Each run
   owns a closeable lease. `PURCHASING` always enumerates all instances
   before a new order. A matching tag or legacy label recovers the ID.
   An additional durable attempt flag prevents a second POST while a lost
   response may still be invisible in the list. An ambiguous order can be
   reconciled again, not silently resubmitted.
3. Newly generated private SSH keys are encrypted before purchase. The
   instance ID and initial credentials are committed to the vault before
   `INSTANCE_PERSISTED` in Room. If interrupted between writes, reconciliation
   merges by job ID without losing credentials. `POLLING` waits for the
   requested addresses before clearing the vault's provisioning flag.
4. ACME jobs pause at `DNS_WAIT` for explicit Vultr DNS updates or verification
   of manually configured addresses. `SSH_WAIT` pauses for first-use key
   approval. Both pauses release the lease and stop foreground work.
5. `DEPLOYING` saves the generated install bundle in the encrypted vault
   before upload and reuses it on resume. A persisted successful result
   skips a second installation. `DONE` and `CANCELLED` are terminal;
   cancelling the install does not destroy a billable VPS. `FAILED` records
   the last stage for explicit continuation. Service timeout cancels the
   coroutine without converting cancellation to failure. After process
   death, unlock and continue the saved job from the Vultr tab.
6. Room stores the order, network addresses, public identifiers, ACME
   contact and stage metadata, not passwords, private keys or installer
   output. The bounded, redacted installation log is process-local.
   The foreground notification shows only stage and step.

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
4. Settings projects counts, account labels and SSH public information from
   the vault. New Ed25519 keys live in the encrypted snapshot; the picker also
   offers server-linked keys. A failed open is shown with a retry, not as an
   empty vault. Credentials stay out of preferences, saved state and diagnostics.
5. The clipboard helper marks clips sensitive and schedules a 60-second
   check of the copy ID and text digest. Android can deny clipboard inspection
   when the app lacks focus; an unverifiable clip is never cleared.
6. Document launchers stay registered above the lock boundary so an immediate
   background lock does not lose the picker result. File processing resumes
   only after unlock. Backup passphrases are entered after selection. Desktop
   JSON and restored records are merged by ID or host/protocol/port/domain;
   existing entries win. Only explicit TXT/JSON export writes plaintext
   client links; neither exports SSH credentials or REALITY private keys.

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
- A portable backup contains the server list, including its credentials and
  profiles, not separate SSH keys, Vultr accounts, host pins or pending jobs.
  Format: ASCII `VPNBK1`, version byte 1, big-endian uint32 iterations,
  16-byte salt, 12-byte nonce, AES-256-GCM ciphertext and 16-byte tag.
  PBKDF2-HMAC-SHA256 uses 210,000 iterations by default; AAD is
  `vpnbackup:v1`. No plaintext temporary file is used.

## Build and verification

JDK 17, Gradle 8.14.8, AGP 8.7.3, Kotlin 2.0.21, Android API 26–35.
Dependencies are pinned in `gradle/libs.versions.toml`.

```sh
export JAVA_HOME=/usr/lib/jvm/java-17-openjdk-amd64
./gradlew --version
./gradlew :core:testDebugUnitTest --console=plain
./gradlew :app:testDebugUnitTest --console=plain
./gradlew :app:assembleDebug :app:lintDebug --console=plain
# Connected, unlocked hardware-backed device (Pixel 6 verification target):
./gradlew :app:connectedDebugAndroidTest --console=plain
```

Local tests cover key vectors, SSH encoding and pins, redaction, authenticated
storage, snapshot round trips, proxy handshakes, script hashes, configuration,
deployment plans, client URIs, desktop exchange, backup authentication,
the Vultr HTTP contract, purchase crash recovery, timeouts, lease isolation,
verdict precedence, loopback TCP/UDP, Salamander and the fleet concurrency
limit. `HardwareVaultAndUiTest` uses an isolated alias and directory to
exercise the production Keystore wrapper and Tink store, including reopening,
one-bit tampering and store-name AAD mismatch. It also checks the initial
secure window and visible Russian lock screen via the real `MainActivity`.
The tests do not buy resources or contact a remote VPS.
