package com.vpnautoinstall.core.model

/** Non-secret policy, available before the vault has been opened. */
data class VaultSettings(
    val secureScreen: Boolean = true,
    val autoLockSeconds: Int = 0,
) {
    init {
        require(autoLockSeconds in timeouts)
    }

    companion object {
        val timeouts = listOf(0, 30, 60, 300, 900)
    }
}
