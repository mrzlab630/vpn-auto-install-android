package com.vpnautoinstall.core.cloud

import java.io.IOException

/** Only local messages: response bodies, request headers and decoder causes are untrusted. */
class CloudError(message: String) : IOException(message)
