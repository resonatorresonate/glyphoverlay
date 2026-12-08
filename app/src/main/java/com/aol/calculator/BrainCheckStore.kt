package com.aol.calculator

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.intPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking

private val Context.brainCheckDataStore: DataStore<Preferences> by preferencesDataStore(name = "brain_check_state")

object BrainCheckStore {
    enum class Channel(val prefKeyName: String) {
        OVERLAY_DISPLAY("cases_since_last_skip_display"),
        A11Y_DRAW("cases_since_last_skip_a11y"),
    }
    private val Channel.key: Preferences.Key<Int>
        get() = intPreferencesKey(prefKeyName)
    private val ioScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val cache = mutableMapOf<Channel, Int>()
    @Volatile private var loaded = false
    @Synchronized
    fun preload(context: Context) {
        if (loaded) return
        val appContext = context.applicationContext
        Channel.values().forEach { channel ->
            cache[channel] = runBlocking {
                appContext.brainCheckDataStore.data.first()[channel.key] ?: 0
            }
        }
        loaded = true
    }
    @Synchronized
    fun current(context: Context, channel: Channel): Int {
        if (!loaded) preload(context)
        return cache[channel] ?: 0
    }
    @Synchronized
    fun update(context: Context, channel: Channel, newValue: Int) {
        cache[channel] = newValue
        val appContext = context.applicationContext
        ioScope.launch {
            appContext.brainCheckDataStore.edit { prefs -> prefs[channel.key] = newValue }
        }
    }
    fun resetAll(context: Context) {
        Channel.values().forEach { update(context, it, 0) }
    }
}
