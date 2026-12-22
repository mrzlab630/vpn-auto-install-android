package com.vpnautoinstall.core.model

import kotlinx.serialization.Serializable

@Serializable
data class ProbeParam(val name: String, val value: String, val ok: Boolean? = null)

@Serializable
data class Diagnostics(
    val timestamp: Long,
    val params: List<ProbeParam> = emptyList(),
    val latencyMs: Long? = null,
    val reachable: Boolean = false,
)
