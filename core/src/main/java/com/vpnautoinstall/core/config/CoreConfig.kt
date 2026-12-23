package com.vpnautoinstall.core.config

/** Stable formats and operational defaults for the core module. */
object CoreConfig {
    /** core/vault: changing a file name or AAD requires an explicit migration. */
    object Vault {
        const val KEYSTORE_PROVIDER: String = "AndroidKeyStore"
        const val MASTER_KEY_ALIAS: String = "vpn.vault.master.v1"
        const val WRAP_TRANSFORMATION: String = "AES/GCM/NoPadding"
        const val DEK_BYTES: Int = 32
        const val IV_BYTES: Int = 12
        const val GCM_TAG_BYTES: Int = 16
        const val WRAPPED_DEK_AAD: String = "vpnvault:v1:wrapped-dek"
        const val FILE_MAGIC: String = "VLT1"
        const val STORE_AAD_PREFIX: String = "vpnvault:v1:"
        const val STORE_NAME_REGEX: String = "[A-Za-z0-9_-]{1,64}"
        // Servers, cloud accounts and their API keys share one atomic VaultData snapshot.
        const val SERVERS_STORE: String = "vault"
        const val CLOUD_STORE: String = SERVERS_STORE
        const val VULTR_KEY_STORE: String = CLOUD_STORE
        const val KNOWN_HOSTS_STORE: String = "known_hosts.vault"
    }

    /** core/profile/EncryptedBackup: version 1 layout and authenticated context. */
    object Backup {
        const val MAGIC: String = "VPNBK1"
        const val VERSION: Byte = 1
        const val SALT_BYTES: Int = 16
        const val IV_BYTES: Int = 12
        const val TAG_BYTES: Int = 16
        const val DEFAULT_ITERATIONS: Int = 210_000
        const val MIN_ITERATIONS: Int = 210_000
        // Cap work on unauthenticated input before deriving a key.
        const val MAX_ITERATIONS: Int = 2_000_000
        const val AAD: String = "vpnbackup:v1"
    }

    /** core/probe and core/deploy/DonorPreflight: direct probe budgets and protocol parameters. */
    object Probe {
        const val TCP_TIMEOUT_MS: Int = 4_000
        const val TLS_BUDGET_MS: Int = 5_000
        const val QUIC_REPLY_TIMEOUT_MS: Int = 3_000
        const val QUIC_DATAGRAM_BYTES: Int = 1_200
        const val QUIC_RESERVED_VERSION: Int = 0x0a0a0a0a
        const val FLEET_PERMITS: Int = 4
        const val GEOIP_TIMEOUT_MS: Long = 2_500L
        const val GEOIP_MAX_BYTES: Long = 8_192L
        val ALPN_PROTOCOLS: List<String> = listOf("h2", "http/1.1")
    }

    /** core/ssh and core/net: transport limits and the pinned installers' framing protocol. */
    object Ssh {
        const val DEFAULT_PORT: Int = 22
        const val CONNECT_TIMEOUT_MS: Int = 15_000
        const val ACTION_TIMEOUT_MS: Long = 30_000L
        const val INSTALL_TIMEOUT_MS: Long = 900_000L
        const val DETECT_OUTPUT_CAP_BYTES: Int = 4_096
        const val RECOVERY_FILE_CAP_BYTES: Int = 32_768
        const val RECOVERY_OUTPUT_CAP_BYTES: Int = 300_000
        const val RESULT_BEGIN_MARKER: String = "___HY2_RESULT_BEGIN___"
        const val RESULT_END_MARKER: String = "___HY2_RESULT_END___"
        const val SUDO_PROMPT_MARKER: String = "___HY2_SUDO_PASSWORD___"
        const val SUDO_READY_MARKER: String = "___HY2_SUDO_READY___"
    }

    /** core/profile, core/model and core/deploy: shared client and listener limits. */
    object Profile {
        const val QR_MAX_BYTES: Int = 2_953
        const val MIN_PROFILES: Int = 1
        const val MAX_PROFILES: Int = 100
        const val DEFAULT_LISTEN_PORT: Int = 443
    }

    /** core/cloud/VultrClient: provider and OkHttp limits. */
    object Vultr {
        const val PRODUCTION_BASE_URL: String = "https://api.vultr.com/v2"
        const val MAX_RETRY_ATTEMPTS: Int = 3
        /** No per_page parameter in v1; use the provider's default page size. */
        val PAGE_SIZE: Int? = null
        const val MAX_PAGES: Int = 1_000
        val ALLOWED_PLAN_FAMILIES: Set<String> = setOf("vc2", "vhf", "vhp", "voc", "vx1")
        const val CALL_TIMEOUT_MS: Long = 45_000L
        const val CONNECT_TIMEOUT_MS: Long = 10_000L
        const val READ_TIMEOUT_MS: Long = 10_000L
        const val WRITE_TIMEOUT_MS: Long = 10_000L
    }

    /** core/deploy/ScriptAssembler: SHA-256 of each original, unassembled asset. */
    object Scripts {
        val EXPECTED_SHA256: Map<String, String> = mapOf(
            "remote_common.sh" to "66e1a0e8dad58f4aec3387128a1395861ce81785c7b069adb33debe6e3f7498a",
            "remote_detect.sh" to "886af7ac3a106dbabd1d7b04b74c29469cdb17a82cee56893f178b2d27460a02",
            "remote_install_naive.sh" to "693ceb87212f224ceb61269ce43a0dce536c2f0acf75b38759f2505b70c1c97f",
            "remote_install.sh" to "450ab47ac07c9b6ebd55cead909cdbc707562f5f542a17ba1d82dd0e10359772",
            "remote_install_xray.sh" to "1049a8f9c247e6b83b486078fc4ec077cbf45e8973f4139c82a45ded7a25554e",
        )
    }
}
