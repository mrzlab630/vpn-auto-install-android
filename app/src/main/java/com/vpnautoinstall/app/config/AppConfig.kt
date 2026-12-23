package com.vpnautoinstall.app.config

/** Android application policy and persistent identifiers. */
object AppConfig {
    /** app/ui: layout dimensions and transient feedback. */
    object Ui {
        const val NAV_RAIL_BREAKPOINT_DP: Int = 840
        const val CONTENT_MAX_WIDTH_DP: Int = 720
        const val SCREEN_PADDING_DP: Int = 20
        const val SECTION_GAP_DP: Int = 24
        const val TOAST_DURATION_MS: Long = 2_400L
    }

    /** app/ui/util/SensitiveClipboard: clear only the copy made by this app. */
    object Clipboard {
        const val CLEAR_DELAY_MS: Long = 60_000L
        const val COPY_ID_EXTRA: String = "com.vpnautoinstall.copy_id"
    }

    /** app/provisioning: foreground service contract and provider/SSH polling budgets. */
    object Provisioning {
        const val CHANNEL_ID: String = "provisioning_channel"
        const val NOTIFICATION_ID: Int = 301
        const val PROGRESS_MAX: Int = 6
        const val EXTRA_JOB_ID: String = "jobId"
        const val EXTRA_AUTO_DNS: String = "autoDns"
        const val EXTRA_FINGERPRINT: String = "fingerprint"
        const val POLL_ATTEMPTS: Int = 60
        const val POLL_INITIAL_DELAY_MS: Long = 2_000L
        const val POLL_MAX_DELAY_MS: Long = 15_000L
        const val POLL_MAX_SHIFT: Int = 3
        const val SSH_ATTEMPTS: Int = 24
        const val SSH_RETRY_DELAY_MS: Long = 5_000L
    }

    /** app/lock and PreferencesRepository: prompt grace and non-secret DataStore policy. */
    object Lock {
        const val IDENTITY_GRACE_MS: Long = 60_000L
        const val DEFAULT_AUTO_LOCK_SECONDS: Int = 0
        const val DATASTORE_NAME: String = "vault_policy"
        const val SECURE_SCREEN_KEY: String = "secure_screen"
        const val AUTO_LOCK_SECONDS_KEY: String = "auto_lock_seconds"
    }

    /** app/AppContainer: existing no-backup directory and Room database. */
    object Storage {
        const val VAULT_DIR_NAME: String = "vault"
        const val DATABASE_NAME: String = "provisioning.db"
    }
}
