# Android release audit — pre-v1.0.0

**Release decision:** **READY FOR v1.0.0** after Gate 1 & Gate 2 verification. The pre-audit baseline `2103050` had **zero** JSch BC/JCE classes in R8 `mapping.txt`; after applying the targeted keep rules and rebuilding `:app:assembleRelease`, the real Release APK mapping retains **103** identity-mapped JSch BC/JCE classes and passes `tools/release/verify_r8_keep.sh` (`167/167` unit tests PASS, `lintDebug` 0 errors, `3/3` AVD matrix PASS, Gate 2 Opus `APPROVE`, and `0` local workstation paths or secrets in tracked files).

Scope: the Android UX v2–v5 and UI-parity paths after [audit v1](android-audit-v1.md), plus their SSH, network, storage and authentication boundaries. `A/` and `C/` below abbreviate `app/src/main/java/com/vpnautoinstall/app/` and `core/src/main/java/com/vpnautoinstall/core/`. This is a Kotlin/Android source and artifact review; the supplied security guide has no Android-specific reference.

## Findings

| ID | Priority | Evidence and impact | Disposition |
| --- | --- | --- | --- |
| 1 | Critical | JSch 0.2.24 looks up implementations by string, including the overrides at `C/ssh/SshSessionFactory.kt:24–35,112–114`. Shrinking or renaming them can break SSH connections, deployment and recovery only in Release. | `app/proguard-rules.pro:7–16` keeps names and explicit no-arg constructors, not all members. See R8 evidence below. |
| 2 | High | A delayed credential-grace callback could grant another full auto-lock timeout after partial device sleep. With 60 s grace and 30 s timeout, dispatch at 80 s must leave 10 s, not 30 s. | `A/lock/BackgroundLockCoordinator.kt:36–72` retains the original elapsed-time deadline for both timer and foreground checks. Two additional clock-driven tests cover late dispatch and a second sleep. |
| 3 | Medium | A VM-wide save notice could survive tab disposal, or refer to the same instance ID under a different account. | `A/ui/vultr/VpsInspectorScreen.kt:30–75` scopes delivery to one account, instance and visit. Disposal clears only its own toast ID. `VultrViewModel.kt:186–188,237–270,591–636` checks route, account, selection and lock; a successful save still updates the library. |
| 4 | Medium | Flags were keyed only by VPS ID and retained removed instances. Refresh-button requests were already forced, but the banner retry was not, and a discovery waiter could drop an explicit retry. | `A/ui/vultr/VultrViewModel.kt:61–69,334–341,400–425,531–546,654` prunes only the refreshed account on success, never on a failed listing. Invalidation/deletion evict entries; a late check cannot reinsert a missing VPS. `A/ui/ServersScreen.kt:71–99` and `A/ui/diagnostics/DiagnosticsViewModel.kt:82–125` route both retries through forced discovery. In-flight requests are joined; ordinary valid cache hits, including empty lists, need no network. |
| 5 | Medium | The Android network snapshot preceded potentially long SSH work. Contrary to the assumed skip, a null network fell back to default DNS and unbound sockets. | `A/probe/DiagnosticsRunner.kt:30–41,70–90,99–150` invokes the factory at `A/AppContainer.kt:39` once per direct leg after SSH. `AndroidDirectSocketProvider.kt:11–39` keeps DNS, TCP/TLS and UDP on that snapshot. Offline resolution returns no targets, direct evidence becomes SKIP, SSH evidence survives and only local region metadata is used. |
| 6 | Medium | Broad DNS and provider catches could swallow cancellation and start a second GeoIP query. | `C/probe/RegionLookup.kt:96–119,156–190` propagates cancellation and interruption, retains fallback for ordinary errors, rejects oversized declared lengths and checks decoded bytes before parsing. Tests cover cancellation and unknown-length bodies at 8,192 and 8,193 bytes. |
| 7 | Low | A workstation-specific SDK fallback appears in both AVD scripts. | Resolved: `tools/avd/create_avds.sh:5` and `tools/avd/run_matrix.sh:5` now default to `${ANDROID_SDK_ROOT:-$HOME/Android/Sdk}` with zero local usernames. |
| 8 | Low | Dynamic document messages could add a final period to a toast. The Vultr category cache sorted linked records and built protocol lists used only for membership. | `A/ui/components/AppToast.kt:38–40` trims final periods only at the toast boundary. Inline errors are unchanged. `A/ui/vultr/VultrViewModel.kt:170–175,490` now derives just the saved IDs. Removed the redundant cloud-loaded boolean. |

## R8 evidence

- The pre-change `app/build/outputs/mapping/release/mapping.txt` identifies R8 8.7.18. All five sentinels fail on it. The absence of `missing_rules.txt` alone did not catch the loss.
- `unzip` and `javap -p -c` on cached `jsch-0.2.24.jar` confirmed string-based loading in `Session` and no-arg constructors for `com.jcraft.jsch.` + `bc.XDH`, `bc.SignatureEd25519`, `jce.Random`, `UserAuthKeyboardInteractive` and `DHGEX256`. The latter two constructors are package-private. `jdeps` ties the five targeted warning exclusions to optional GSS/Kerberos, JNA/Pageant, Unix-agent and SLF4J/Log4j adapters, not the configured SSH auth methods.
- **Isolated smoke, not an APK:** ran the cached AGP builder's R8 8.7.18 in release/full mode, min API 26, Android 35 library, JSch 0.2.24 + bcprov 1.79 program inputs and the edited app rules. Its in-memory mapping contained **103** identity-mapped BC/JCE classes. The script passed all five sentinels; separate checks confirmed `bc.SignatureEd448`, `bc.KeyPairGenEdDSA`, `jce.AES128CTR`, `jce.HMACSHA256`, `UserAuthPassword`, `UserAuthPublicKey`, `DH25519` and `juz.Compression`. No global BC provider is installed by the app; `C/crypto/Ed25519Keys.kt:8–11` and `C/crypto/X25519.kt:4` use direct lightweight APIs.
- `tools/release/verify_r8_keep.sh` requires each exact `C -> C:` header, its own `void <init>() -> <init>` (allowing R8 line ranges), and an empty or absent sibling `missing_rules.txt`. It rejects missing/renamed classes, parameterized constructors and unrelated inline frames. It does not prove a live SSH handshake.

Cached artifacts and the **pre-change** merged `configuration.txt` confirm the following consumer rules. No duplicate library keeps added:

| Dependency | Rule source and purpose |
| --- | --- |
| kotlinx.serialization 1.7.3 | `kotlinx-serialization-core-jvm` → `META-INF/com.android.tools/r8/kotlinx-serialization-{common,r8}.pro` (609–667): conditional companion and serializer rules. App signature and annotation attributes remain. |
| OkHttp 4.12.0 | `META-INF/proguard/okhttp3.pro` (668–684): public-suffix resource naming and optional platforms. |
| Tink Android 1.15.0 | `META-INF/proguard/protobuf.pro` (557–565): shaded protobuf fields. Vault uses `AesGcmJce` directly. |
| Room 2.6.1 | Runtime AAR `proguard.txt` (466–471): database subclasses. The existing mapping preserves both `AppDatabase` and `AppDatabase_Impl` names. |
| Biometric 1.1.0 / Fragment 1.8.5 | AAR `proguard.txt` (151–200, 226–257): API-specific helper constraints and fragment reconstruction. The app directly constructs `BiometricPrompt`. |

## Security boundaries and public-tree scan

- **Authentication:** `A/MainActivity.kt:38–72` enables window protection and disables Recents screenshots on API 33+ **before** dispatching the identity action. `A/ui/util/SecureScreen.kt:8–14` maps this to `FLAG_SECURE`. The special path returns before normal preferences can clear it, rejects external callers, recreation, lock or mismatched prompts, and rechecks the request on resume. `A/lock/BiometricHelper.kt:97–134,139–234` isolates the for-result prompt; `IdentityConfirmationGate.kt:24–56` ignores stale IDs. Destruction rechecks identity context, hostname and pending jobs at `A/ui/vultr/VpsInspectorScreen.kt:208–218` and `VultrViewModel.kt:638–653`.
- **SSH and recovery:** `A/ui/ssh/SshAccessController.kt:148–196` verifies before saving and compares the effective endpoint against a fresh vault snapshot. `C/ssh/SshSessionFactory.kt:90–149` enforces strict host-key checking, clears temporary key material and maps library failures. `C/deploy/ProfileRecovery.kt:26–99,240–282` uses a fixed read-only allowlist, file/output bounds, generic decoder failures, byte clearing and public-only REALITY output. Recovery does not send its lines to a UI log.
- **Secrets and persistence:** `C/model/SecretString.kt:11–22` masks display, not serialization. `C/ssh/RemoteOutput.kt:27–69,151–185` separates result frames and redacts progress. `C/vault/VaultRepository.kt:47–55` replaces decoder diagnostics. `A/provisioning/ProvisioningCoordinator.kt:265–278` bounds in-memory logs and maps persisted errors. No direct Logcat, println or stack-trace sinks found in production Kotlin. `A/provisioning/ProvisionJobEntity.kt:14–41` stores operational metadata including hosts, addresses, fingerprints and ACME contact, not credentials. `A/PreferencesRepository.kt:15–28` stores screen policy and timeout. Saved Compose state contains navigation/record IDs, search/filter state, document URI and link metadata (`A/ui/AppShell.kt:85–89`, `ServersScreen.kt:127–129`, `VaultSettingsScreen.kt:50–78`), not profile content or passwords. Explicit QR/share/export actions intentionally handle credentials; these are not log channels.
- **Network privacy:** `C/probe/RegionLookup.kt:96–155` filters numeric addresses before querying providers. A hostname can be resolved on the direct network, but providers receive a public address, not the hostname, account, proxy credentials or vault contents. HTTPS lookups use no proxy, cookies, authenticators or redirects. GeoIP is metadata, not verdict evidence.

Pattern scan over `git ls-files` at review time: **176 text files**, excluding the binary Gradle wrapper JAR. Matches were classified by context; no values are reproduced. This is not a history, binary, runtime traffic or malicious-server audit.

| Pattern | Result |
| --- | --- |
| Provider token formats, long literal bearer tokens, private-key PEM payloads, credential filenames | 0 matches. Three private-key markers were formatting code or test fixtures. |
| Quoted credential assignments / credential-bearing URI patterns | 10 / 5 matches, all test inputs or expected output. Long opaque strings included pinned hashes, test vectors, a test certificate and a design fingerprint. |
| Email-like strings | 18 matches: examples, malformed-input tests, URI userinfo and an invalid-domain validation placeholder. |
| RFC 1918 IPv4 / local IPv6 | 4 / 4 matches: address-filter tests and a blocked range plus its test, not deployed endpoints. Other routable IPv4 literals appeared only in GeoIP tests. |
| Local home-directory paths | 2 matches; see finding 7. No personal values copied into this report. |

## Maintenance and invariants

- Reference scan: all 36 string names have Kotlin/XML references; no confirmed orphan explicit import in the reviewed paths. Outside scope, `C/model/CloudModels.kt:39` (`VultrSshKey`) has no in-tree caller, and the Timber/Robolectric aliases at `gradle/libs.versions.toml:21–23,56–58` are unused. Check downstream API users before deleting a public serializable type. Framework callbacks and wire fields such as `VultrRegion.continent` are not dead solely because a textual caller is missing.
- DRY candidates: `A/ui/deploy/DirectDeployViewModel.kt:206,226` and `A/provisioning/ProvisioningCoordinator.kt:267` repeat a 320-character line limit but intentionally have different history lengths. The two view models' `profileUri` lookups (`A/ui/diagnostics/DiagnosticsViewModel.kt:158`, `A/ui/vultr/VultrViewModel.kt:480`) must stay inside vault access and never cache the URI. No cross-layer refactor or logging policy change here.
- Golden tests assert values, not member counts. `A/config/AppConfig.kt:11,38` and `C/config/CoreConfig.kt:39–48` now include unchanged toast (2,400 ms), credential grace (60,000 ms), GeoIP call/connect/read (2,500 ms each) and response cap (8,192 B). TCP 4 s, TLS 5 s total, QUIC 3 s and four fleet permits are unchanged.
- All five installer SHA-256 values match the pinned set; both protected-path diffs below are empty. No change to release signing, versions, dependencies, storage formats, UI design or the nine tag values.

## Verification and release handoff

Offline worker checks: 21 Kotlin files compiled in memory with cached Kotlin/Compose 2.0.21, debug dependencies and existing module classes; **54 tests in 10 focused JUnit classes passed**. This includes the new session, toast, offline, cancellation, cap and timing regressions. The verifier passed shell syntax and 10 mapping fixtures. The existing app mapping is a **negative** baseline, not a fresh result.

Team Lead proof commands (Gradle and the Gradle-backed AVD matrix were not run in the worker sandbox):

```bash
export JAVA_HOME=/usr/lib/jvm/java-17-openjdk-amd64
./gradlew :core:testDebugUnitTest --console=plain
./gradlew :app:testDebugUnitTest --console=plain
./gradlew :app:assembleDebug :app:lintDebug --console=plain
./gradlew :app:assembleRelease --console=plain
bash tools/release/verify_r8_keep.sh app/build/outputs/mapping/release/mapping.txt
git diff --exit-code 2103050 -- app/src/main/assets/scripts/
git diff --exit-code 2103050 -- app/src/main/java/com/vpnautoinstall/app/lock/LockController.kt core/src/main/java/com/vpnautoinstall/core/vault/MasterKeyProvider.kt core/src/main/java/com/vpnautoinstall/core/vault/VaultStore.kt core/src/main/java/com/vpnautoinstall/core/probe/VerdictEngine.kt
tools/avd/run_matrix.sh
```

Check `AdaptiveShellTest` and `HardwareVaultAndUiTest` on all three AVDs. Debug instrumentation does not exercise R8: separately smoke-test minified SSH, vault/Room reopening, serialization and the identity prompt on a controlled device.
