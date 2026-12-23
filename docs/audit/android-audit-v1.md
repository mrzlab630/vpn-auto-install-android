# Android audit v1 — Pass A (P1–P3) and Pass B (P4–P6)

**Scope:** Android security and logic, configuration compatibility, shared helpers, reusable UI and device coverage. Offline checks and pending device gates are distinguished below.

Paths below use `A/` = `app/src/main/java/com/vpnautoinstall/app/` and `C/` = `core/src/main/java/com/vpnautoinstall/core/`. `AT/` and `CT/` replace `src/main` with `src/test`. Line numbers refer to the Pass A implementation unless marked “before”.

## P1 — findings and disposition

| Severity | Evidence | Fix and status |
| --- | --- | --- |
| High | `A/provisioning/ProvisioningService.kt:65–99`: timeout previously cancelled the parent scope. A subsequent lazy launch could remain in the active-ID map without entering its `finally`. | **Fixed.** Cancel a snapshot of active jobs, remove the foreground notification and stop the service. Only destruction cancels the parent. The notification collector ignores cancelling jobs (line 47). Same-instance restart still needs device verification. |
| Medium | `A/lock/LockController.kt:60–67`, `A/provisioning/ProvisioningService.kt:75–81`: a broad illegal-state catch conflated a refused lease with unrelated failures. | **Fixed.** Only `A/lock/VaultLockedException.kt:3` denotes denied access. The service rethrows cancellation. The coordinator rethrows it and checks activity before recording failure (`A/provisioning/ProvisioningCoordinator.kt:190–199`). Typed denial, lease validity and cancellation/resume covered by `AT/lock/LockControllerTest.kt:26` and `AT/provisioning/ProvisioningResumeTest.kt:139,166`. |
| High | `A/MainActivity.kt:33–45`: optional screenshot protection could leave unlocked content available to Recents. | **Fixed on API 33+.** Disable Recents screenshots unconditionally. Initial protection and the locked-or-user-policy window flag remain unchanged, including on earlier APIs. |
| Medium | `C/vault/MasterKeyProvider.kt:82–97`: the deprecated hardware indicator was used on all versions. | **Fixed.** API 31+ accepts only TEE, StrongBox or UNKNOWN_SECURE. Software and ordinary UNKNOWN fail closed. Older APIs still require the secure-hardware flag. Hardware/vendor behavior requires Android verification. |
| Low | `A/AppContainer.kt:36–38,47–63`: diagnostics received the container before the key provider and mutex were initialized. | **Hardened.** Initialize both first. Document the post-operation check: it prevents returning data after revocation, not rollback of an already committed write. |
| High | `C/cloud/VultrClient.kt:248–270`: 429 excluded purchase retries but still allowed replay of SSH-key and DNS POSTs. A syntactically valid reflected key could also become a cursor or resource ID. | **Fixed.** Every POST has one attempt; reject reflected bearer material before URL construction. Added `CT/cloud/VultrClientTest.kt:112,127` (compiled; MockWebServer execution pending Gate 1). |
| High | `C/ssh/RemoteOutput.kt:27–69,151–185`: token recognition was gated on REALITY, and line callbacks could expose multiline secrets or unregistered credential fields/key blocks. | **Fixed.** Normalize controls, split known secrets into lines, mask UUIDs in every mode, credential assignments and PEM blocks before callbacks. Keep the REALITY key heuristic protocol-specific. Regression tests: `CT/ssh/RemoteOutputTest.kt:119,130`. |
| High | `A/ui/vultr/VultrViewModel.kt:146–206,343–351`: UI operations had no lock observer and could continue after lock, including the step between hostname verification and deletion. | **Fixed.** Cancel the active UI job and clear account, instance, wizard and inspection state on lock or clearing. Recheck access between the GET and DELETE. This does not cancel independently leased service work. |
| High | `A/ui/deploy/DirectDeployViewModel.kt:75–117,137–157,178–218`: only the SSH check was tracked; busy installation bypassed lock reset. | **Fixed.** Track checks and installation, cancel on lock/clearing, discard drafts and logs, and ignore late updates. Once installation reports success, the local credential commit is protected from cancellation. Cancellation cannot undo a remote command already accepted. |
| Medium | `A/ui/diagnostics/DiagnosticsViewModel.kt:50–93,97–120`: lock cleared results but left progress and failure state, and callbacks could republish state. | **Fixed.** Cancel the batch, clear rows, results, errors and counters on lock/clearing, and gate late publications. |

### Security checklist — executor review

- **SSH host pins — confirmed.** `C/ssh/SshSessionFactory.kt:53–54,73,83` installs the repository with strict checking and propagates rejection. `C/ssh/VaultHostKeyRepository.kt:23–45` checks both the saved and expected fingerprints before any first-use callback. A mismatch returns CHANGED and cannot write a new pin. `CT/vault/VaultStoreTest.kt:88–118` exercises rejection even with an accepting callback.
- **Progress and error data — hardened.** `C/ssh/SshExecutor.kt:36–40` routes command output through the deployment redactor. `C/ssh/RemoteOutput.kt:36–69,120–133,159–185` separates result frames, redacts decoded errors and includes SSH secrets, proxy credentials/Basic, clients, obfuscation password, Naive encodings and REALITY material. This is not a guarantee against arbitrary encodings of secrets by a hostile server.
- **Vultr — hardened.** `C/cloud/VultrClient.kt:43–56,199–235,248–290,311–335`: production origin fixed, test override restricted to loopback; redirects, SSL redirects and connection retries off. The network interceptor prevents OkHttp's automatic 503 follow-up. Only the Authorization header carries the key. Untrusted decoder and transport messages are replaced with local errors. Pagination accepts a bounded token or extracts exactly one cursor from a validated same-origin link, preserves literal plus, rejects loops and reconstructs the original path. It never follows the supplied link.
- **Room and preferences — confirmed.** `A/provisioning/AppDatabase.kt:6` declares only `A/provisioning/ProvisionJobEntity.kt:15–40`. IDs, public fingerprints, provisioning metadata (including addresses/domain and ACME email), status and sanitized errors are not credential columns. No passwords, private keys, bearer tokens or response bodies. Credentials go to the vault (`A/provisioning/ProvisioningCoordinator.kt:204–231,272–277`). `A/PreferencesRepository.kt:15–38` writes only screen protection and the validated timeout.
- **UI state and fleet lifetime — hardened.** No SavedStateHandle or repository field in the three ViewModels. `A/ui/AppShell.kt:76–80` saves navigation identifiers/index, not client links. API-key input uses ordinary remember (`A/ui/vultr/VultrHubScreen.kt:221`); list results drop default passwords (`A/ui/vultr/VultrViewModel.kt:254`). The SSH draft is transient, not saveable. `A/probe/DiagnosticsRunner.kt:27–50` owns no independent job or result cache: `C/probe/FleetBatchRunner.kt:23–45` runs in the caller's coroutine scope. Cancelling its ViewModel owner cancels the children. Blocking I/O may take time to unwind; cancelled work cannot publish a new snapshot. The service lease is deliberately independent of the UI lock (`A/lock/LockController.kt:61–76`).
- **Secret-bearing model strings — confirmed.** `C/model/SecretString.kt:12–16` masks interpolation; serialization is a separate explicit operation. Generated strings delegate to that mask for account/instance (`C/model/CloudModels.kt:19,51`), server (`C/model/ServerModels.kt:15–17`), profile/result (`C/model/ProtocolModels.kt:57–73`), created instance (`C/cloud/VultrApi.kt:11`), SSH key/snapshot (`C/vault/VaultRepository.kt:16–29`), SSH draft (`A/ui/deploy/DirectDeployViewModel.kt:26–32`) and QR link (`A/ui/qr/QrExportScreen.kt:36`). Explicit overrides: `C/model/ProxyConfig.kt:17`, `C/cloud/VultrClient.kt:68`, and the final override for all install bundles at `C/deploy/ConfigBuilder.kt:36`. Nested redaction tested in `CT/model/SecretStringTest.kt:13–39` and `CT/deploy/ConfigBuilderTest.kt:39–43`.

## P2 — configuration and compatibility

- `C/config/CoreConfig.kt:6–36` centralizes vault and backup v1 values. **One snapshot, not three files:** `SERVERS_STORE`, `CLOUD_STORE` and `VULTR_KEY_STORE` all name the existing `vault` store (`C/vault/VaultRepository.kt:39–44`). The payload remains `vault.vlt` with AAD `vpnvault:v1:vault`. Pins remain separate in `known_hosts.vault`. No alias, AAD, byte layout, backup work factor or migration changed.
- `C/config/CoreConfig.kt:39–94` contains probe budgets, QUIC/ALPN, fleet permits, SSH timeouts/framing, profile limits, Vultr policy and all five script digests. The QUIC version is written in network byte order. SSH deadlines now use equivalent milliseconds. `C/deploy/ScriptAssembler.kt:51` preserves the existing test-facing hash property. No asset was edited.
- The previous client did **not** set `per_page`. `PAGE_SIZE` is nullable and null so requests still omit it; no invented numeric default or new query parameter. OkHttp 4.12.0's 10,000 ms connect/read/write defaults were verified against its cached builder bytecode and made explicit alongside the existing 45 s call limit.
- `A/config/AppConfig.kt:6–48` centralizes layout dimensions, clipboard lifetime and copy ID, notification/intent contract, six-step progress, VPS/SSH polling, DataStore keys and storage names. Room schema/version unchanged. Golden tests: `CT/config/CoreConfigTest.kt`, `AT/config/AppConfigTest.kt`.

## P3 — reuse and removal evidence

| Shared code | Verified consumers |
| --- | --- |
| `C/util/HostPort.kt:5–10` | `C/net/ProxyTunnel.kt:126`, `C/profile/ProfileGenerator.kt:53`, `C/profile/DesktopInterop.kt:49`, `C/deploy/ConfigBuilder.kt:185,295`, `C/model/ServerModels.kt:27`, `A/ui/deploy/DirectDeployWizardScreen.kt:93`. JSch pin addresses keep their distinct nonstandard-port syntax. |
| `C/util/CoroutinesExt.kt:6` | Fleet fallback, SSH key load/listing and diagnostics reload (`C/probe/FleetBatchRunner.kt:34`, `A/ui/deploy/DirectDeployViewModel.kt:89`, `A/ui/VaultSettingsScreen.kt:578`, `A/ui/diagnostics/DiagnosticsViewModel.kt:76`). Cancellation escapes unchanged; the coordinator already rethrows it explicitly. |
| `C/util/ProtocolLabels.kt:6–13` | Replaces the Vultr-only title extension and duplicate wizard/export mappings. Server rows feed both server screens (`A/ui/diagnostics/DiagnosticsViewModel.kt:30`); Vultr hub, inspector, wizard, progress, direct wizard and desktop TXT use the same canonical text. Protocol IDs and TXT header spelling are unchanged. |
| `A/ui/util/HostFilter.kt:7–16` | Trimmed, case-insensitive search and Russian alphabetical collation in `A/ui/ServersScreen.kt:95,131` and `A/ui/vultr/VultrHubScreen.kt:133` via `A/ui/vultr/VultrViewModel.kt:268–278`. Cost and region sorting remain separate. |

**Dead-code removal:** removed only `SshSessionFactory.connect(serverId: String)` (`C/ssh/SshSessionFactory.kt:49–54`, before). Before deletion, `rg -n '\bconnect\b|::connect|SshSessionFactory' core app -g '*.kt' -g '*.java' -g '!**/build/**'` found no ID-based call or callable reference. Both factory calls use a ServerRecord (`C/ssh/SshSessionFactory.kt:46–51`, `C/ssh/SshExecutor.kt:33`); other connect calls are socket, channel, session or proxy APIs. No preview, serializer or test entry point removed. Old constants, imports and label branches replaced by the shared definitions above were relocations, not independent dead-code findings.

## Pass A verification boundary

- **Passed:** standalone Kotlin 2.0.21 compilation of core and app (main plus unit-test sources), using the cached serialization and Compose compiler plugins, Android 35 stubs, existing R jar and dependency versions from the catalog. No Gradle invocation.
- **Passed:** JUnit 4.13.2, 83 offline tests across both config suites, both helper suites, LockController, provisioning resume, SecretString, RemoteOutput, VaultStore, encrypted backup, desktop interop, profiles, ConfigBuilder, ScriptAssembler and DeployPlanner. Includes asset checksum verification.
- **Pending Gate 1:** full Gradle unit tests (including socket-based MockWebServer, proxy and probe tests), Android assembly and lint. No emulator or device result is claimed here.

## P4 — Obsidian/Aurora component migration

The internal kit in `A/ui/components/` uses `KitTokens` for spacing, icon sizes,
shape aliases and border. `ObsidianCard` uses low/high surface tones and
the clickable Material surface for actionable cards. `StatusPill` pairs
an icon and wrapping label with OK, WARN, BAD, INFO, CLOUD or NEUTRAL.
The table includes shared parent headers and nested form components.

| Screen / shell | Kit components and integration |
| --- | --- |
| `AppShell` | `ScreenHeader`, `KitTokens`; bar/rail at 840 dp, shared header for Servers and Settings. Tab selection still preserves the direct wizard. |
| `LockScreen` | `ObsidianCard`, `KitTokens`, `ErrorBanner`; scrollable, tagged unlock action. |
| `ServersScreen` | `SearchAndFilterBar`, `ObsidianCard`, `SectionHeader`, `StatusPill`, `EmptyStateCard`, retryable `ErrorBanner`. Uses HostFilter and server projections with HostPort and protocol labels. |
| `ServerDiagnosticsScreen` | `ScreenHeader`, `ObsidianCard`, `SectionHeader`, `StatusPill`, `ConfirmActionDialog`, `ErrorBanner`; removal is local only. |
| `VultrHubScreen` | `VultrSection` supplies `ScreenHeader` for all Vultr routes. `SearchAndFilterBar`, `ObsidianCard`, `SectionHeader`, `StatusPill`, `EmptyStateCard`, `ErrorBanner`; HostFilter name sorting plus cost and region. |
| `VpsInspectorScreen` | `ObsidianCard`, `SectionHeader`, `StatusPill`, `KeyValueCopyRow`, `ProtocolSelector` via VPN fields, `ConfirmActionDialog`, `ErrorBanner`. |
| `VpsWizardScreen` | `StepProgressCard`, `ObsidianCard`, `SectionHeader`, `ProtocolSelector`, `InlineToggleRow`, `StatusPill`, `ConfirmActionDialog` for the paid order, `ErrorBanner`. |
| `DeployProgressScreen` | `StepProgressCard` with optional DNS skip, `ObsidianCard`, `SectionHeader`, `StatusPill`, `KeyValueCopyRow`, `ErrorBanner`. |
| `DirectDeployWizardScreen` | `ScreenHeader`, `StepProgressCard`, `ObsidianCard`, `SectionHeader`, `ProtocolSelector`, `InlineToggleRow`, `StatusPill`, SSH `ConfirmActionDialog`, `ErrorBanner`. |
| `QrExportScreen` | `ScreenHeader`, `ObsidianCard`, `StatusPill`, `InlineToggleRow`, `ConfirmActionDialog`, `ErrorBanner`; QR retains a white scan area. |
| `VaultSettingsScreen` | `ObsidianCard`, `SectionHeader`, `StatusPill`, `ErrorBanner` with retry, `InlineToggleRow`, `KeyValueCopyRow`, `ConfirmActionDialog`. |

VPS destruction first warns about permanent loss, then requires the exact,
nonblank, case-sensitive hostname. The view model still checks the current
remote hostname and lock before deletion. Copy rows delegate to
`SensitiveClipboard`; profile actions do not display a plaintext URI.

**Settings split:** `A/ui/VaultSettingsScreen.kt` retains the screen,
`VaultSummary`, `VaultDocuments`, document actions and `rememberVaultDocuments`
in the original package. `A/ui/settings/` contains `VaultPrivacySection`
(status, retry, timeout and screen policy), `VaultCredentialsSection`
(Vultr and SSH), `VaultBackupSection` (backup, restore and import) and
`VaultDialogs` (password prompts and bounded document IO). Each file is
under 250 lines. `MainActivity` still registers launchers before the lock
branch. A failed open cannot reuse previous counts or appear as zero records.

## P5 — Instrumentation and three-AVD matrix

| Target | Device configuration | Adaptive expectation |
| --- | --- | --- |
| `vpnai_compact` | 720×1280, 320 dpi, 360×640 dp, 1536 MB, 2 cores | Bottom bar; unlock action inside viewport |
| `vpnai_pixel6` | Pixel 6, 1080×2400, 420 dpi, ≈411×914 dp, font scale 1.3 | Bottom bar; enlarged text |
| `vpnai_tablet` | 1920×1200, 240 dpi, 1280×800 dp, landscape | Navigation rail |

- `tools/avd/create_avds.sh` skips existing AVDs. `tools/avd/run_matrix.sh`
  boots API 35 Google Play x86_64 AVDs serially, waits for boot, disables
  animations, selects each serial, logs connected tests, traps cleanup
  and reports failures even when subsequent targets pass.
- `AdaptiveShellTest` verifies Russian text, `FLAG_SECURE` and unclipped
  `lock_unlock_button` bounds everywhere. Only emulator instrumentation
  enters the shell. It checks `nav_bar` versus `nav_rail` from actual dp
  width, selection and bounds for `tab_servers`, `tab_vultr`, `tab_settings`
  and their content, then the Settings failure and retry on software
  KeyMint. Teardown relocks.
- `VaultEnvelopeTest` exercises the real store with an isolated random
  32-byte DEK on every target: absence, write/replace/reopen, `VLT1`, AAD
  isolation, bit flip, 31-byte truncation and no temporary/plaintext files.
- `HardwareVaultAndUiTest` deletes its probe alias in `finally`. Software
  devices skip only the wrapped-key case. The production hardware
  requirement is unchanged; the physical Pixel 6 must pass, not skip,
  the non-exportability, secure-hardware, security-level and StrongBox checks.

## P6 — Documentation and final verification checklist

- [x] Architecture and 2026-12-23 ADR document policy ownership, shared UI,
  lock/Recents protection, service timeout behavior and separate device gates.
- [x] Pass B offline: AAPT2 compiled strings; Kotlin 2.0.21 with Compose
  compiled app, unit and instrumentation sources against Android 35, cached
  core/dependencies and temporary resource symbols. Standalone D8 passed;
  no non-local-return marker found. All 22 app JVM tests passed.
- [x] Both scripts passed Bash syntax checks. Simulated SDK/ADB and test
  commands verified config creation, idempotence, serial selection, font
  scale, cleanup, aggregate failure and all-pass paths. Not a device run.
- [ ] Gate 1: full Gradle unit suites, debug APK assembly and lint after P4–P6.
- [ ] Gate 1: execute the three AVDs; inspect viewport, tab and retry results.
- [ ] Physical Pixel 6: verify the wrapped-key case passes and the synthetic
  unlock case skips. Check SAF return after immediate background lock and
  foreground-service restart after timeout on device.
