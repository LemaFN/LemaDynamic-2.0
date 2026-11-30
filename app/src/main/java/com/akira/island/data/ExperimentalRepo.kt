package com.akira.island.data

import android.content.Context
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json

/** Kurz-Erinnerung aus «Experimentelle Features»: Text und Zeitpunkt (System.currentTimeMillis). */
@Serializable
data class Reminder(
    val id: Long,
    val text: String,
    val at: Long,
    /** 0 = einmalig, 1 = täglich, 7 = wöchentlich */
    val repeatDays: Int = 0,
)

/**
 * Einstellungen der «Experimentellen Features». Alles ist standardmäßig AUS. Eigene Datei (SharedPreferences
 * `island_experimental`), damit die Haupt-Einstellungen und ihre Migration unberührt bleiben.
 */
@Serializable
data class ExperimentalSettings(
    /** 1. Kalender: Banner kurz vor einem Termin */
    val calendar: Boolean = false,
    val calendarLeadMin: Int = 10,
    /** Zeile «Heute» (nächster Termin) auf der Übersichtsseite */
    val todayLine: Boolean = false,
    /** 2. Live-Karte für beliebige Apps: Pakete, deren laufende Benachrichtigung als Live-Aktivität erscheint */
    val liveApps: Boolean = false,
    val liveAppList: List<String> = emptyList(),
    /** 3. Screenshot-Banner */
    val screenshot: Boolean = false,
    /** 4. Erinnerungen */
    val reminders: Boolean = false,
    val reminderList: List<Reminder> = emptyList(),
    /** 5. Mikrofon-/Kamera-Anzeige */
    val privacyMic: Boolean = false,
    val privacyCamera: Boolean = false,
    /** 6. Netzwechsel: Mobilfunk statt WLAN, Offline, wieder online */
    val network: Boolean = false,
)

object ExperimentalRepo {
    val state = MutableStateFlow(ExperimentalSettings())
    private val json = Json { ignoreUnknownKeys = true; encodeDefaults = true }
    private var prefs: android.content.SharedPreferences? = null

    fun init(context: Context) {
        if (prefs != null) return
        prefs = context.applicationContext.getSharedPreferences("island_experimental", Context.MODE_PRIVATE)
        prefs?.getString("settings", null)?.let { raw ->
            runCatching { json.decodeFromString<ExperimentalSettings>(raw) }.onSuccess { state.value = it }
        }
    }

    @Synchronized
    fun update(block: ExperimentalSettings.() -> ExperimentalSettings) {
        val next = state.value.block()
        prefs?.edit()?.putString("settings", json.encodeToString(ExperimentalSettings.serializer(), next))?.apply()
        state.value = next
    }
}
