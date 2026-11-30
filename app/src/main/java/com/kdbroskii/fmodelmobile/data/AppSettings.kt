package com.kdbroskii.fmodelmobile.data

import android.content.Context

/**
 * Small app-private settings store. Connection details are remembered only when the user
 * leaves "remember" on. The FTP password is deliberately never saved.
 */
class AppSettings(context: Context) {
    private val prefs = context.applicationContext
        .getSharedPreferences("fmodel_mobile_settings", Context.MODE_PRIVATE)

    var host: String
        get() = prefs.getString("host", "") ?: ""
        set(value) { prefs.edit().putString("host", value).apply() }

    var port: Int
        get() = prefs.getInt("port", 2121)
        set(value) { prefs.edit().putInt("port", value).apply() }

    var username: String
        get() = prefs.getString("username", "") ?: ""
        set(value) { prefs.edit().putString("username", value).apply() }

    var rememberConnection: Boolean
        get() = prefs.getBoolean("remember", true)
        set(value) { prefs.edit().putBoolean("remember", value).apply() }

    /** Optional AES-256 key (hex) used for encrypted pak / IoStore indexes. Stored only on this device. */
    var aesKeyHex: String
        get() = prefs.getString("aes_key", "") ?: ""
        set(value) { prefs.edit().putString("aes_key", value.trim()).apply() }

    /** How many containers may be indexed at once. Default 1 keeps the phone responsive. */
    var batchSize: Int
        get() = prefs.getInt("batch_size", 1).coerceIn(1, 4)
        set(value) { prefs.edit().putInt("batch_size", value.coerceIn(1, 4)).apply() }

    fun clearConnection() {
        prefs.edit().remove("host").remove("port").remove("username").apply()
    }
}
