# Architectural Decisions (ADR Log)

## 2026-12-22 — Keep the Android UI outside the domain library
- **Context:** The Android shell needs reusable server, cloud, VPN and vault types without UI dependencies.
- **Decision:** Use an Android library for models, crypto and storage. A single Compose activity uses an application-owned dependency container.
- **Consequences:** Screen state contains projections, not repositories or raw credentials. M1 has three flat tabs with adaptive navigation.

## 2026-12-22 — Use lightweight primitives and explicit secret boundaries
- **Context:** Changing installed security providers can affect other Android cryptography.
- **Decision:** Use BC lightweight X25519 and Ed25519 directly. Fingerprint the length-prefixed SSH blob, not the raw key or Base64 text.
- **Consequences:** SecretString redacts interpolation. Explicit reveal and serialization still expose plaintext, so neither belongs in logs.

## 2026-12-22 — Separate the hardware master key from encrypted records
- **Context:** Tink needs a data key; an Android Keystore master key must not be exported.
- **Decision:** Prefer StrongBox on API 28+, fall back to hardware-backed Android Keystore, and wrap a random AES-256 data key. Bind authenticated payloads to their logical store names.
- **Consequences:** Software-only devices cannot open the vault. No plaintext temporary files, silent recovery from failed authentication, or portable key backups.

## 2026-12-22 — Separate UI authentication from service checkpoint access
- **Context:** A user locking the UI must not interrupt an already authorized service checkpoint.
- **Decision:** Require strong biometrics or device credentials at the UI boundary. On API 26–29 use separate strong biometric and system credential flows. Do not bind the master key to per-operation authentication or an unlocked display.
- **Consequences:** UI lock is an app-level control. A service needs its own closeable lease minted while unlocked. Timeout and screen-protection policy live in non-secret DataStore preferences.

## 2026-12-22 — Reconcile paid orders instead of replaying them
- **Context:** A successful Vultr purchase can lose its response, and Room and the encrypted vault cannot be committed in one transaction.
- **Decision:** Persist a job tag and attempt marker, list instances before ordering, and never retry the instance POST in the HTTP client. Write credentials to the vault before advancing Room. Merge recoveries by job ID.
- **Consequences:** A missing or ambiguous match after a possible purchase stops for reconciliation rather than risking a second charge. This includes a crash after the attempt marker but before the request left the device. Resuming an installation never implicitly destroys or reinstalls a VPS.

## 2026-12-22 — Keep control-plane and device evidence separate (M5)
- **Context:** A successful SSH connection via a proxy does not establish device reachability. A stopped service, a missing certificate or silent obfuscation can resemble filtering.
- **Decision:** Use read-only SSH plans for service evidence and direct active-network sockets for external evidence. Classify typed reasons in priority order, without parsing localized UI text. Require working VPN TCP before attributing a TLS interruption to possible DPI, and working direct TCP before suggesting UDP filtering.
- **Consequences:** Missing SSH yields only external observations. Salamander and unavailable platform TLS 1.3 are explicit skips. A QUIC response is not a full client login. A system VPN can still affect the active network.

## 2026-12-22 — Bound fleet work and keep results ephemeral (M5)
- **Context:** Holding the vault mutex during network IO serializes the whole fleet, while unbounded SSH sessions can exhaust device and server resources.
- **Decision:** Take a scoped snapshot, release the vault mutex, then run at most four server checks at once. Publish per-ID results after each completion and isolate individual failures without suppressing cancellation.
- **Consequences:** The list and inspector share results in memory. Profile links are fetched on demand. Removing a local record is distinct from destroying a VPS and does not erase SSH pins or credentials needed by a pending job.

## 2026-12-22 — Test the production vault on hardware (M5)
- **Context:** JVM tests cannot prove Keystore hardware backing or the window protection applied by the activity.
- **Decision:** Instrument the real activity and use the production master-key provider with a unique test alias and private test directory. Inspect hardware backing and StrongBox on supported devices; reopen the store and reject both modified and renamed ciphertext.
- **Consequences:** The Pixel 6 gate exercises the real Keystore, Tink and Compose UI without changing the user's vault, unlocking it or contacting cloud services.

## 2026-12-23 — Centralize Android policy and UI; separate layout, envelope and hardware evidence
- **Context:** Duplicated dimensions and controls made screens diverge. Inline persistence constants risked unintentional format changes. Software-KeyMint emulators can exercise layout and authenticated storage but cannot establish hardware backing.
- **Decision:** Keep typed policy in `CoreConfig` and `AppConfig`, with golden tests for compatibility-sensitive values. Use the internal Obsidian/Aurora Material 3 kit for all eleven screens, including exact-text confirmation for VPS deletion. Keep SAF launchers above the lock boundary.
- **Verification:** Only emulator-gated instrumentation calls the existing internal authentication-success callback, then relocks. Compact, large-font phone and landscape tablet AVDs exercise navigation and the real vault failure state. `VaultEnvelopeTest` uses an isolated random DEK on every device.
- **Consequences:** No production authentication bypass, software-key fallback or format migration. The hardware test probes a disposable alias before running; a software-only skip cannot replace the physical Pixel 6 gate. A failed vault open must offer retry, not an empty library.

## 2026-12-23 — Verify Vultr keys before save, recover profiles read-only in memory (android-ux-v2)
- **Context:** Existing VPS installs have no local profiles, and API keys were saved before explicit verification.
- **Decision:** Split Vultr key entry into verify then save with invalidation on edit. Recover client profiles by reading fixed config paths over bounded SSH, deriving REALITY `pbk` in memory and never persisting/logging the private key or raw configs.
- **Consequences:** Profile recovery requires verified SSH access with explicit TOFU pin approval. The unified Servers list is a projection merging vault records with live cloud inventory, never a second store; Room/DataStore hold no new secrets.

## 2026-12-23 — Share one session-scoped cloud snapshot; split Vultr balance from instances (android-ux-v3)
- **Context:** Re-entering tabs re-issued `account()`, `listInstances()` and `plans()`, and the Servers list duplicated instance discovery.
- **Decision:** Keep per-account `info`/`instances` caches in `VultrViewModel` cleared on lock, expose a read-only `cloudSnapshot`, and have `DiagnosticsViewModel` merge it into its library with no network. Balance and instance refreshes are independent jobs; `plans()` loads lazily in the wizard only.
- **Consequences:** Tab switches and cached `openInstance` cost 0 network calls. First Servers open may still fetch an account not yet listed. Failed instance fetches are only retried by an explicit refresh; nothing new is persisted to Room or DataStore.

## 2026-12-23 — Require OS identity for destructive VPS deletion; keep GeoIP metadata outside verdicts (android-ux-v4)
- **Context:** Hostname confirmation cannot prove the device owner is present, and location metadata must never affect blocking verdicts.
- **Decision:** Gate VPS deletion behind a one-shot `IdentityConfirmationGate` served by an isolated `MainActivity` prompt (`BIOMETRIC_STRONG or DEVICE_CREDENTIAL` on API 30+, KeyguardManager fallback below), then revalidate selection/unlock state. Defer background auto-lock only while a prompt is pending, capped at 60s. Attach best-effort GeoIP/Vultr datacenter to `Diagnostics.region` after checks.
- **Consequences:** Unlock and action confirmation never share a prompt or callback; GeoIP failures cannot change verdicts; a pending credential screen extends the unlocked window by at most the grace cap.

## 2026-12-23 — Logo-only lock screen with accessible single control (android-ui-parity)
- **Context:** The user asked for a minimal lock screen: only the logo, which is also the unlock button.
- **Decision:** The locked state renders one `lock_unlock_button` Surface (`ic_shield_launcher`) labelled through `contentDescription` `Разблокировать VPN AutoInstall` and `Role.Button`. `ErrorBanner` and security settings appear only when an auth error exists. `FLAG_SECURE` is unchanged.
- **Consequences:** Instrumentation asserts the description and the absence of visible lock text. Future lock-screen text or badges require updating `AdaptiveShellTest` and `HardwareVaultAndUiTest`.

## 2026-12-23 — Float transient feedback and expose one fingerprint unlock control (android-ux-v5)
- **Context:** Inline confirmations moved controls during use, and a shell overlay alone cannot appear above a modal sheet's window. The lock screen needs a recognizable unlock action without visible instructions.
- **Decision:** Share one in-memory `AppToastState` between the shell, document launchers and form sheets. Each message replaces the previous one; only its own timeout can clear it after 2.4 seconds. The active sheet renders the pill instead of the shell. Clear it on lock and keep actionable errors inline.
- **Consequences:** Feedback does not change content measurements, queue messages or expose copied values. The unboxed app icon and fingerprint button both invoke the existing unlock callback, but only the fingerprint button exposes the unlock description and `lock_unlock_button` tag. This supersedes the logo-only layout without changing authentication.

## 2026-12-23 — Keep reflectively loaded JSch providers and verify the release mapping (android-release-audit)
- **Context:** R8 full mode removed every `com.jcraft.jsch.bc`/`jce` class because JSch resolves ciphers, KEX, signatures and userauth providers by string; SSH would fail only in Release.
- **Decision:** Keep `com.jcraft.jsch.**` class names and explicit no-arg constructors, suppress only optional integration warnings (GSS/JNA/Unix/logger), and gate Release on `tools/release/verify_r8_keep.sh` plus an empty `missing_rules.txt`.
- **Consequences:** The Release APK retains 103 identity-mapped JSch crypto classes; a stripped provider fails the release check. Bundled consumer rules (OkHttp, kotlinx.serialization, Tink, Room, Biometric) remain authoritative, and minified SSH still requires a device smoke test.
