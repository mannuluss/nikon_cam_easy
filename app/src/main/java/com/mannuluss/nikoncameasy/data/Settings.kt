package com.mannuluss.nikoncameasy.data

import android.content.Context

class Settings(ctx: Context) {
    private val p = ctx.getSharedPreferences("settings", Context.MODE_PRIVATE)

    var ssid: String
        get() = p.getString("ssid", "") ?: ""
        set(v) = p.edit().putString("ssid", v.trim()).apply()

    var password: String
        get() = p.getString("password", "") ?: ""
        set(v) = p.edit().putString("password", v).apply()

    /** "DCIM" or "Pictures". Files go to <destination>/NikonD5600. */
    var destination: String
        get() = p.getString("destination", "DCIM") ?: "DCIM"
        set(v) = p.edit().putString("destination", v).apply()

    var autoReconnect: Boolean
        get() = p.getBoolean("autoReconnect", true)
        set(v) = p.edit().putBoolean("autoReconnect", v).apply()

    /** Preview quality when opening a photo: "MEDIUM" (camera's large preview, fast) or "HIGH" (full JPEG). */
    var previewQuality: String
        get() = p.getString("previewQuality", "MEDIUM") ?: "MEDIUM"
        set(v) = p.edit().putString("previewQuality", v).apply()
}
