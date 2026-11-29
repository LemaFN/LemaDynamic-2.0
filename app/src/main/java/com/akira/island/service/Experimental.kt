package com.akira.island.service

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import android.database.ContentObserver
import android.hardware.camera2.CameraManager
import android.media.AudioManager
import android.media.AudioRecordingConfiguration
import android.net.Uri
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.provider.CalendarContract
import android.provider.MediaStore
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Event
import androidx.compose.material.icons.rounded.Mic
import androidx.compose.material.icons.rounded.NotificationsActive
import androidx.compose.material.icons.rounded.PhotoCamera
import androidx.compose.material.icons.rounded.Screenshot
import androidx.core.content.ContextCompat
import com.akira.island.core.IslandBus
import com.akira.island.core.Notice
import com.akira.island.core.Tints
import com.akira.island.core.tr
import com.akira.island.core.trf
import com.akira.island.data.ExperimentalRepo
import com.akira.island.data.SettingsRepo
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlin.math.ceil

/**
 * «Experimentelle Features» (Seite Funktionen → Experimentelle Features). Jedes Feature hat einen eigenen
 * Schalter in [ExperimentalRepo] und läuft nur, solange er an ist: Wird er ausgeschaltet, bricht
 * `collectLatest` die Arbeit ab und die Callbacks werden im `finally` wieder abgemeldet.
 * Alle Meldungen gehen als gewöhnliche [Notice] über [IslandBus].
 */
class ExperimentalFeatures(private val context: Context, private val scope: CoroutineScope) {
    companion object {
        /** Die Banner stehen hier, damit die Einstellungsseite dieselben als «Test» zeigen kann. */
        fun calendarNotice(title: String, minutes: Int) = Notice(
            title = title.take(30).ifBlank { tr("Событие", "Event") },
            state = if (minutes <= 0) tr("Сейчас", "Now") else trf("Через {0} мин", "In {0} min", minutes),
            caption = tr("Календарь", "Calendar"),
            icon = Icons.Rounded.Event,
            tint = Tints.Red,
            extraMs = 2_000,
        )

        fun screenshotNotice() = Notice(
            title = tr("Скриншот", "Screenshot"),
            state = tr("Сохранён", "Saved"),
            icon = Icons.Rounded.Screenshot,
            tint = Tints.Blue,
        )

        fun reminderNotice(text: String) = Notice(
            title = text.take(40).ifBlank { tr("Напоминание", "Reminder") },
            state = tr("Напоминание", "Reminder"),
            icon = Icons.Rounded.NotificationsActive,
            tint = Tints.Orange,
            extraMs = 3_000,
        )

        fun micNotice() = Notice(
            title = tr("Микрофон", "Microphone"),
            state = tr("Используется", "In use"),
            icon = Icons.Rounded.Mic,
            tint = Tints.Orange,
        )

        fun cameraNotice() = Notice(
            title = tr("Камера", "Camera"),
            state = tr("Используется", "In use"),
            icon = Icons.Rounded.PhotoCamera,
            tint = Tints.Green,
        )
    }

    private val main = Handler(Looper.getMainLooper())

    fun start() {
        ExperimentalRepo.init(context)
        watch({ it.calendar }) { watchCalendar() }
        watch({ it.screenshot }) { watchScreenshots() }
        watch({ it.reminders }) { watchReminders() }
        watch({ it.privacyMic }) { watchMicrophone() }
        watch({ it.privacyCamera }) { watchCamera() }
    }

    /** Hauptschalter der Insel und der jeweilige Feature-Schalter müssen an sein. */
    private fun watch(flag: (com.akira.island.data.ExperimentalSettings) -> Boolean, block: suspend () -> Unit) {
        scope.launch {
            ExperimentalRepo.state.map(flag).distinctUntilChanged().collectLatest { on ->
                if (on) runCatching { block() }.onFailure { if (it is kotlinx.coroutines.CancellationException) throw it }
            }
        }
    }

    private fun granted(permission: String) =
        ContextCompat.checkSelfPermission(context, permission) == PackageManager.PERMISSION_GRANTED

    private fun islandOn() = SettingsRepo.current.enabled

    // ---- 1. Kalender ------------------------------------------------------------------------------------------

    private suspend fun watchCalendar() {
        val announced = HashSet<String>()
        while (true) {
            if (islandOn() && IslandBus.screenOn.value && granted(Manifest.permission.READ_CALENDAR)) {
                val leadMin = ExperimentalRepo.state.value.calendarLeadMin.coerceIn(1, 120)
                val now = System.currentTimeMillis()
                val events = withContext(Dispatchers.IO) { upcomingEvents(now, now + leadMin * 60_000L) }
                for (e in events) {
                    val key = "${e.id}:${e.begin}"
                    if (!announced.add(key)) continue
                    val minutes = ceil((e.begin - now) / 60_000.0).toInt()
                    IslandBus.post(calendarNotice(e.title, minutes))
                }
                if (announced.size > 200) announced.clear()
            }
            delay(30_000)
        }
    }

    private class CalEvent(val id: Long, val title: String, val begin: Long)

    private fun upcomingEvents(from: Long, to: Long): List<CalEvent> {
        val out = ArrayList<CalEvent>()
        runCatching {
            val projection = arrayOf(
                CalendarContract.Instances.EVENT_ID, CalendarContract.Instances.TITLE,
                CalendarContract.Instances.BEGIN, CalendarContract.Instances.ALL_DAY,
            )
            CalendarContract.Instances.query(context.contentResolver, projection, from, to)?.use { c ->
                while (c.moveToNext()) {
                    if (c.getInt(3) != 0) continue // ganztägige Termine melden sich nicht «in 10 Minuten»
                    val begin = c.getLong(2)
                    if (begin < from - 30_000L) continue // läuft schon
                    out += CalEvent(c.getLong(0), c.getString(1).orEmpty(), begin)
                }
            }
        }
        return out.sortedBy { it.begin }
    }

    // ---- 3. Screenshot-Banner ---------------------------------------------------------------------------------

    private suspend fun watchScreenshots() {
        val permission = if (Build.VERSION.SDK_INT >= 33) Manifest.permission.READ_MEDIA_IMAGES else Manifest.permission.READ_EXTERNAL_STORAGE
        if (!granted(permission)) return
        var lastId = latestImageId()
        val observer = object : ContentObserver(main) {
            override fun onChange(selfChange: Boolean, uri: Uri?) {
                scope.launch {
                    val shot = withContext(Dispatchers.IO) { latestScreenshot() } ?: return@launch
                    if (shot <= (lastId ?: 0L)) return@launch
                    lastId = shot
                    if (!islandOn() || !IslandBus.screenOn.value) return@launch
                    IslandBus.post(screenshotNotice())
                }
            }
        }
        context.contentResolver.registerContentObserver(MediaStore.Images.Media.EXTERNAL_CONTENT_URI, true, observer)
        try {
            awaitCancellation()
        } finally {
            context.contentResolver.unregisterContentObserver(observer)
        }
    }

    private fun latestImageId(): Long? = runCatching {
        context.contentResolver.query(
            MediaStore.Images.Media.EXTERNAL_CONTENT_URI, arrayOf(MediaStore.Images.Media._ID),
            null, null, "${MediaStore.Images.Media._ID} DESC LIMIT 1",
        )?.use { if (it.moveToFirst()) it.getLong(0) else null }
    }.getOrNull()

    /** Id des neuesten Bildes, falls es ein frischer Screenshot ist (Name oder Ordner enthält «screenshot» o. ä.). */
    private fun latestScreenshot(): Long? = runCatching {
        val projection = buildList {
            add(MediaStore.Images.Media._ID)
            add(MediaStore.Images.Media.DISPLAY_NAME)
            add(MediaStore.Images.Media.DATE_ADDED)
            if (Build.VERSION.SDK_INT >= 29) add(MediaStore.Images.Media.RELATIVE_PATH)
        }.toTypedArray()
        context.contentResolver.query(
            MediaStore.Images.Media.EXTERNAL_CONTENT_URI, projection, null, null,
            "${MediaStore.Images.Media._ID} DESC LIMIT 1",
        )?.use { c ->
            if (!c.moveToFirst()) return@use null
            val name = c.getString(1).orEmpty()
            val added = c.getLong(2)
            val path = if (Build.VERSION.SDK_INT >= 29) c.getString(3).orEmpty() else ""
            val text = "$path $name".lowercase()
            val fresh = System.currentTimeMillis() / 1000 - added <= 15
            val isShot = listOf("screenshot", "screen_shot", "bildschirmfoto", "скриншот", "снимок экрана", "capture d").any { it in text }
            if (fresh && isShot) c.getLong(0) else null
        }
    }.getOrNull()

    // ---- 4. Erinnerungen --------------------------------------------------------------------------------------

    private suspend fun watchReminders() {
        while (true) {
            // Fällige Erinnerungen warten, bis der Bildschirm an ist — sonst gingen sie verloren
            if (islandOn() && IslandBus.screenOn.value) {
                val now = System.currentTimeMillis()
                val due = ExperimentalRepo.state.value.reminderList.filter { it.at <= now }
                if (due.isNotEmpty()) {
                    ExperimentalRepo.update { copy(reminderList = reminderList.filter { r -> due.none { it.id == r.id } }) }
                    for (r in due) {
                        IslandBus.post(reminderNotice(r.text))
                    }
                }
            }
            delay(10_000)
        }
    }

    // ---- 5. Mikrofon / Kamera ---------------------------------------------------------------------------------

    private suspend fun watchMicrophone() {
        val audio = context.getSystemService(AudioManager::class.java) ?: return
        var active: Boolean? = null
        val callback = object : AudioManager.AudioRecordingCallback() {
            override fun onRecordingConfigChanged(configs: MutableList<AudioRecordingConfiguration>) {
                val now = configs.any { Build.VERSION.SDK_INT < 29 || !it.isClientSilenced }
                val before = active
                active = now
                // Der erste Aufruf nach dem Anmelden beschreibt nur den Ist-Zustand
                if (before == false && now && islandOn()) {
                    IslandBus.post(micNotice())
                }
            }
        }
        active = runCatching { audio.activeRecordingConfigurations.any { Build.VERSION.SDK_INT < 29 || !it.isClientSilenced } }.getOrDefault(false)
        audio.registerAudioRecordingCallback(callback, main)
        try {
            awaitCancellation()
        } finally {
            runCatching { audio.unregisterAudioRecordingCallback(callback) }
        }
    }

    private suspend fun watchCamera() {
        val cameras = context.getSystemService(CameraManager::class.java) ?: return
        val busy = HashSet<String>()
        val startedAt = SystemClock.elapsedRealtime()
        val callback = object : CameraManager.AvailabilityCallback() {
            override fun onCameraUnavailable(cameraId: String) {
                val wasFree = busy.isEmpty()
                busy += cameraId
                // Beim Anmelden meldet Android den aktuellen Zustand; Taschenlampe und Gesichtsentsperrung (Sperrbildschirm) zählen nicht
                val warm = SystemClock.elapsedRealtime() - startedAt < 1500
                if (wasFree && !warm && islandOn() && !IslandBus.torch.value.on && !IslandBus.keyguard.value && !IslandBus.locked.value) {
                    IslandBus.post(cameraNotice())
                }
            }

            override fun onCameraAvailable(cameraId: String) {
                busy -= cameraId
            }
        }
        cameras.registerAvailabilityCallback(callback, main)
        try {
            awaitCancellation()
        } finally {
            runCatching { cameras.unregisterAvailabilityCallback(callback) }
        }
    }
}
