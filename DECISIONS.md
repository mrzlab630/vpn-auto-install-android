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
