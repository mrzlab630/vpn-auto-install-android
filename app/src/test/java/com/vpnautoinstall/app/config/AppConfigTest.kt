package com.vpnautoinstall.app.config

import com.vpnautoinstall.app.config.AppConfig.Clipboard
import com.vpnautoinstall.app.config.AppConfig.Lock
import com.vpnautoinstall.app.config.AppConfig.Provisioning
import com.vpnautoinstall.app.config.AppConfig.Storage
import com.vpnautoinstall.app.config.AppConfig.Ui
import com.vpnautoinstall.app.provisioning.ProvisionJobState
import com.vpnautoinstall.core.model.VaultSettings
import org.junit.Assert.assertEquals
import org.junit.Test

class AppConfigTest {
    @Test fun layoutAndClipboard() {
        assertEquals(840, Ui.NAV_RAIL_BREAKPOINT_DP)
        assertEquals(720, Ui.CONTENT_MAX_WIDTH_DP)
        assertEquals(20, Ui.SCREEN_PADDING_DP)
        assertEquals(24, Ui.SECTION_GAP_DP)
        assertEquals(2_400L, Ui.TOAST_DURATION_MS)
        assertEquals(60_000L, Clipboard.CLEAR_DELAY_MS)
        assertEquals("com.vpnautoinstall.copy_id", Clipboard.COPY_ID_EXTRA)
    }

    @Test fun serviceContractAndPolling() {
        assertEquals("provisioning_channel", Provisioning.CHANNEL_ID)
        assertEquals(301, Provisioning.NOTIFICATION_ID)
        assertEquals(6, Provisioning.PROGRESS_MAX)
        assertEquals(Provisioning.PROGRESS_MAX, ProvisionJobState.DONE.step)
        assertEquals("jobId", Provisioning.EXTRA_JOB_ID)
        assertEquals("autoDns", Provisioning.EXTRA_AUTO_DNS)
        assertEquals("fingerprint", Provisioning.EXTRA_FINGERPRINT)
        assertEquals(60, Provisioning.POLL_ATTEMPTS)
        assertEquals(2_000L, Provisioning.POLL_INITIAL_DELAY_MS)
        assertEquals(15_000L, Provisioning.POLL_MAX_DELAY_MS)
        assertEquals(3, Provisioning.POLL_MAX_SHIFT)
        assertEquals(24, Provisioning.SSH_ATTEMPTS)
        assertEquals(5_000L, Provisioning.SSH_RETRY_DELAY_MS)
    }

    @Test fun persistentNamesAndInitialPolicy() {
        assertEquals(60_000L, Lock.IDENTITY_GRACE_MS)
        assertEquals(0, Lock.DEFAULT_AUTO_LOCK_SECONDS)
        assertEquals(VaultSettings().autoLockSeconds, Lock.DEFAULT_AUTO_LOCK_SECONDS)
        assertEquals("vault_policy", Lock.DATASTORE_NAME)
        assertEquals("secure_screen", Lock.SECURE_SCREEN_KEY)
        assertEquals("auto_lock_seconds", Lock.AUTO_LOCK_SECONDS_KEY)
        assertEquals("vault", Storage.VAULT_DIR_NAME)
        assertEquals("provisioning.db", Storage.DATABASE_NAME)
    }
}
