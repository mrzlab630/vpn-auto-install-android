package com.vpnautoinstall.app.ui.vultr

object VpsDestroyGuard {
    fun canExecute(
        typedHostname: String,
        expectedHostname: String,
        targetServerId: String,
        selectedServerId: String?,
        vaultUnlocked: Boolean,
    ): Boolean = vaultUnlocked && targetServerId.isNotBlank() && targetServerId == selectedServerId &&
        typedHostname.isNotBlank() && typedHostname == expectedHostname
}
