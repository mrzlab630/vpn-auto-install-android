package com.vpnautoinstall.core.ssh

import java.io.IOException

class InstallError(
    val stage: String,
    override val message: String,
    val journal: String = "",
    val backupPath: String = "",
) : IOException(message)

class HostKeyVerificationException(
    val host: String,
    val port: Int,
    val algorithm: String,
    val actualFingerprint: String,
    val expectedFingerprint: String? = null,
) : IOException(
    if (expectedFingerprint == null) "Ключ сервера SSH не подтверждён."
    else "Ключ сервера SSH изменился. Соединение отклонено.",
)
