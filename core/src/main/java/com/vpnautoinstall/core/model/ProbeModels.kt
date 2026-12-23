package com.vpnautoinstall.core.model

import kotlinx.serialization.Serializable

@Serializable
enum class ProbeState { OK, WARN, BAD, SKIP }

@Serializable
enum class Headline { OK, DOWN, DPI, BLOCKED, CERT, ERROR, EXTERNAL }

/** Machine-readable evidence; detail is display text, never an exception or a server transcript. */
@Serializable
data class ProbeParam(
    val key: String,
    val state: ProbeState,
    val reason: String? = null,
    val detail: String = "",
    val latencyMs: Long? = null,
)

@Serializable
data class Diagnostics(
    val state: ProbeState,
    val headline: Headline,
    val verdict: String,
    val params: List<ProbeParam>,
    val region: GeoRegion? = null,
)

@Serializable
data class GeoRegion(
    val ip: String = "",
    val countryCode: String = "",
    val country: String = "",
    val city: String = "",
    val isp: String = "",
    val datacenter: String = "",
)
