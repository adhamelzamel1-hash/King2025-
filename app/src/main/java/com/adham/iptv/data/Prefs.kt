package com.adham.iptv.data

import android.content.Context

class Prefs(context: Context) {

    private val sp = context.applicationContext.getSharedPreferences("iptv_prefs", Context.MODE_PRIVATE)

    var server: String
        get() = sp.getString("server", "").orEmpty()
        set(value) = sp.edit().putString("server", value).apply()

    var username: String
        get() = sp.getString("username", "").orEmpty()
        set(value) = sp.edit().putString("username", value).apply()

    var password: String
        get() = sp.getString("password", "").orEmpty()
        set(value) = sp.edit().putString("password", value).apply()

    var loggedOut: Boolean
        get() = sp.getBoolean("logged_out", false)
        set(value) = sp.edit().putBoolean("logged_out", value).apply()

    var downloadWifiOnly: Boolean
        get() = sp.getBoolean("download_wifi_only", true)
        set(value) = sp.edit().putBoolean("download_wifi_only", value).apply()

    var downloadFolder: String?
        get() = sp.getString("download_folder", null)?.takeIf { it.isNotBlank() }
        set(value) {
            val editor = sp.edit()
            if (value.isNullOrBlank()) editor.remove("download_folder")
            else editor.putString("download_folder", value)
            editor.apply()
        }

    val isLoggedIn: Boolean
        get() = !loggedOut && server.isNotBlank() && username.isNotBlank() && password.isNotBlank()

    fun client(): Xtream = Xtream(server, username, password)

    fun clear() {
        val folder = downloadFolder
        val wifiOnly = downloadWifiOnly
        sp.edit().clear().apply()
        downloadFolder = folder
        downloadWifiOnly = wifiOnly
        loggedOut = true
    }
}
