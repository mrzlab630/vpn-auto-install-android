package com.vpnautoinstall.app

import android.content.Context
import com.vpnautoinstall.core.deploy.ScriptSource

class AssetScriptSource(context: Context) : ScriptSource {
    private val assets = context.assets

    override fun read(name: String): ByteArray = assets.open("scripts/$name").use { it.readBytes() }
}
