package com.mannuluss.nikoncameasy.storage

import android.content.Context
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow

/** dedupKeys of files already downloaded, persisted in SharedPreferences. */
class DownloadIndex(ctx: Context) {
    private val p = ctx.getSharedPreferences("downloads", Context.MODE_PRIVATE)
    private val _downloaded = MutableStateFlow<Set<String>>(p.getStringSet("keys", emptySet())?.toSet() ?: emptySet())
    val downloaded: StateFlow<Set<String>> = _downloaded

    @Synchronized
    fun add(key: String) {
        val n = _downloaded.value + key
        _downloaded.value = n
        p.edit().putStringSet("keys", n).apply()
    }

    @Synchronized
    fun clear() {
        _downloaded.value = emptySet()
        p.edit().remove("keys").apply()
    }
}
