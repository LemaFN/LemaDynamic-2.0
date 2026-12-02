package com.akira.island.service

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import android.database.ContentObserver
import android.hardware.camera2.CameraManager
import android.media.AudioManager
import android.media.AudioRecordingConfiguration
import android.content.ContentUris
import android.graphics.Bitmap
import android.net.ConnectivityManager
import android.net.Network
import android.net.NetworkCapabilities
import android.net.Uri
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.provider.CalendarContract
import android.provider.MediaStore
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.CloudOff
import androidx.compose.material.icons.rounded.Event
import androidx.compose.material.icons.rounded.Cloud
import androidx.compose.material.icons.rounded.SignalCellularAlt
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
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.ImageBitmap
import kotlinx.coroutines.flow.MutableStateFlow
import com.akira.island.data.SettingsRepo
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import kotlin.math.ceil

/**
 * «Experimentelle Features» (Seite Funktionen → Experimentelle Features). Jedes Feature hat einen eigenen
 * Schalter in [ExperimentalRepo] und läuft nur, solange er an ist: Wird er ausgeschaltet, bricht
 * `collectLatest` die Arbeit ab und die Callbacks werden im `finally` wieder abgemeldet.
 * Alle Meldungen gehen als gewöhnliche [Notice] über [IslandBus].
 */
/** Termin für die Zeile «Heute»: Beginn (ms) und Titel. */
class TodayEvent(val begin: Long, val end: Long, val title: String)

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

        fun screenshotNotice(thumb: ImageBitmap? = null, uri: Uri? = null) = Notice(
            title = tr("Скриншот", "Screenshot"),
            state = tr("Сохранён", "Saved"),
            icon = Icons.Rounded.Screenshot,
            tint = Tints.Blue,
            thumb = thumb,
            openUri = uri,
            extraMs = if (uri != null) 1_500 else 0,
        )

        fun cellularNotice() = Notice(
            title = tr("Мобильная сеть", "Mobile data"),
            state = tr("Вместо Wi-Fi", "Instead of Wi-Fi"),
            icon = Icons.Rounded.SignalCellularAlt,
            tint = Tints.Orange,
        )

        fun offlineNotice() = Notice(
            title = tr("Нет сети", "No network"),
            state = tr("Офлайн", "Offline"),
            icon = Icons.Rounded.CloudOff,
            tint = Tints.Red,
        )

        fun onlineNotice() = Notice(
            title = tr("Сеть", "Network"),
            state = tr("Снова онлайн", "Back online"),
            icon = Icons.Rounded.Cloud,
            tint = Tints.Green,
        )

        /** Letzte Meldung des Screenshot-Beobachters (zur Fehlersuche, wird auf der Einstellungsseite gezeigt). */
        val shotLog = MutableStateFlow("")

        /** Letzter Zustand des Kalender-Beobachters (zur Fehlersuche). */
        val calLog = MutableStateFlow("")

        /** Nächster Termin heute für die Zeile «Heute» auf der Übersichtsseite (null = nichts mehr heute). */
        val today = MutableStateFlow<TodayEvent?>(null)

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
        watch({ it.todayLine }) { watchToday() }
        watch({ it.network }) { watchNetwork() }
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
            calLog.value = calendarStatus()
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

    /** Zustand für die Einstellungsseite: Erlaubnis, und welcher Termin in den nächsten 24 Stunden als Nächster kommt. */
    private suspend fun calendarStatus(): String {
        if (!granted(Manifest.permission.READ_CALENDAR)) return tr("Нет разрешения на календарь", "No calendar permission")
        val now = System.currentTimeMillis()
        val next = withContext(Dispatchers.IO) { upcomingEvents(now, now + 24 * 3_600_000L) }.firstOrNull()
            ?: return tr("Разрешение есть, но в ближайшие 24 часа событий нет (целодневные не считаются)",
                "Permission OK, but no events found in the next 24 hours (all-day events don't count)")
        val minutes = ceil((next.begin - now) / 60_000.0).toInt()
        val lead = ExperimentalRepo.state.value.calendarLeadMin
        return trf("Разрешение есть. Следующее: «{0}» через {1} мин (плашка за {2} мин)",
            "Permission OK. Next: “{0}” in {1} min (banner {2} min before)", next.title.take(24), minutes, lead) +
            if (!islandOn()) " · " + tr("остров выключен", "island is off") else ""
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
        if (!granted(permission)) {
            shotLog.value = tr("Нет доступа к фото", "No photo access")
            return
        }
        var lastId = latestImageId() ?: 0L
        var changes = 0
        val stamp = { java.text.SimpleDateFormat("HH:mm:ss", java.util.Locale.getDefault()).format(java.util.Date()) }
        val mutex = kotlinx.coroutines.sync.Mutex()
        withContext(Dispatchers.IO) { latestScreenshot() } // füllt lastSeen für die Statuszeile
        shotLog.value = stamp() + " · " + tr("Слежение включено. Последний снимок: ", "Watching. Newest image: ") + lastSeen

        suspend fun check(trigger: String) = mutex.withLock {
            val shot = withContext(Dispatchers.IO) { latestScreenshot() }
            if (trigger == "change") {
                changes++
                if (shot == null) shotLog.value = stamp() + " · " + trf("Изменение №{0}, но это не новый скриншот: ", "Change #{0}, but not a new screenshot: ", changes) + lastSeen
            }
            if (shot == null || shot <= lastId) return@withLock
            lastId = shot
            if (!islandOn() || !IslandBus.screenOn.value) {
                shotLog.value = stamp() + " · " + tr("Скриншот найден, но остров выключен или экран погашен", "Screenshot found, but the island is off or the screen is off")
                return@withLock
            }
            val uri = ContentUris.withAppendedId(MediaStore.Images.Media.EXTERNAL_CONTENT_URI, shot)
            // Превью не должно задерживать плашку: ждём его недолго, иначе показываем без него
            val thumb = withTimeoutOrNull(2_000) { withContext(Dispatchers.IO) { thumbnail(uri) } }
            IslandBus.post(screenshotNotice(thumb, uri))
            shotLog.value = stamp() + " · " + tr("Плашка отправлена", "Banner sent") + " (" +
                (if (thumb != null) tr("с превью", "with preview") else tr("без превью", "without preview")) + ", " +
                (if (trigger == "change") tr("по уведомлению системы", "triggered by the system") else tr("по проверке", "found by checking")) + ")"
        }

        val observer = object : ContentObserver(main) {
            override fun onChange(selfChange: Boolean, uri: Uri?) {
                // Kurz warten: Android legt den Screenshot erst als «pending» an und gibt ihn danach frei
                scope.launch { delay(400); check("change"); delay(1_500); check("retry") }
            }
        }
        // Zwei Adressen, weil manche Android-Versionen unter «external» und andere unter «external_primary» melden
        val roots = listOf(MediaStore.Images.Media.EXTERNAL_CONTENT_URI, Uri.parse("content://media"))
        roots.forEach { context.contentResolver.registerContentObserver(it, true, observer) }
        try {
            // Zusätzlich alle 2 s nachsehen (nur bei eingeschaltetem Bildschirm), falls Android keine Meldung schickt
            kotlinx.coroutines.coroutineScope {
                launch {
                    while (true) {
                        delay(2_000)
                        if (IslandBus.screenOn.value && islandOn()) check("poll")
                    }
                }
                awaitCancellation()
            }
        } finally {
            context.contentResolver.unregisterContentObserver(observer)
        }
    }

    /** Kleines Vorschaubild; nur dieses Bild wird gelesen, nichts davon verlässt das Handy. */
    private fun thumbnail(uri: Uri): ImageBitmap? = runCatching {
        val bmp: Bitmap? = if (Build.VERSION.SDK_INT >= 29) {
            context.contentResolver.loadThumbnail(uri, android.util.Size(160, 160), null)
        } else {
            @Suppress("DEPRECATION")
            MediaStore.Images.Thumbnails.getThumbnail(context.contentResolver, ContentUris.parseId(uri), MediaStore.Images.Thumbnails.MINI_KIND, null)
        }
        bmp?.asImageBitmap()
    }.getOrNull()

    /**
     * Neuestes Bild abfragen. «ORDER BY … LIMIT 1» als Sortier-Text lehnt Android ab 11 mit einer Ausnahme ab;
     * erlaubt ist nur die Bundle-Form (Sortierspalte, Richtung, Limit).
     */
    private fun queryLatestImage(projection: Array<String>): android.database.Cursor? {
        val args = android.os.Bundle().apply {
            putStringArray(android.content.ContentResolver.QUERY_ARG_SORT_COLUMNS, arrayOf(MediaStore.Images.Media._ID))
            putInt(android.content.ContentResolver.QUERY_ARG_SORT_DIRECTION, android.content.ContentResolver.QUERY_SORT_DIRECTION_DESCENDING)
            putInt(android.content.ContentResolver.QUERY_ARG_LIMIT, 1)
        }
        return context.contentResolver.query(MediaStore.Images.Media.EXTERNAL_CONTENT_URI, projection, args, null)
    }

    private fun latestImageId(): Long? = runCatching {
        queryLatestImage(arrayOf(MediaStore.Images.Media._ID))?.use { if (it.moveToFirst()) it.getLong(0) else null }
    }.getOrNull()

    /** Id des neuesten Bildes, falls es ein frischer Screenshot ist (Name oder Ordner enthält «screenshot» o. ä.). */
    @Volatile private var lastSeen = ""

    private fun latestScreenshot(): Long? = runCatching {
        val projection = buildList {
            add(MediaStore.Images.Media._ID)
            add(MediaStore.Images.Media.DISPLAY_NAME)
            add(MediaStore.Images.Media.DATE_ADDED)
            if (Build.VERSION.SDK_INT >= 29) add(MediaStore.Images.Media.RELATIVE_PATH)
        }.toTypedArray()
        queryLatestImage(projection)?.use { c ->
            if (!c.moveToFirst()) return@use null
            val name = c.getString(1).orEmpty()
            val added = c.getLong(2)
            val path = if (Build.VERSION.SDK_INT >= 29) c.getString(3).orEmpty() else ""
            val text = "$path $name".lowercase()
            val fresh = System.currentTimeMillis() / 1000 - added <= 15
            val isShot = listOf("screenshot", "screen_shot", "bildschirmfoto", "скриншот", "снимок экрана", "capture d").any { it in text }
            lastSeen = "$path$name · ${System.currentTimeMillis() / 1000 - added} s"
            if (fresh && isShot) c.getLong(0) else null
        }
    }.onFailure { lastSeen = "Fehler: ${it.javaClass.simpleName} ${it.message.orEmpty().take(60)}" }.getOrNull()

    // ---- 4. Erinnerungen --------------------------------------------------------------------------------------

    private suspend fun watchReminders() {
        while (true) {
            // Fällige Erinnerungen warten, bis der Bildschirm an ist — sonst gingen sie verloren
            if (islandOn() && IslandBus.screenOn.value) {
                val now = System.currentTimeMillis()
                val due = ExperimentalRepo.state.value.reminderList.filter { it.at <= now }
                if (due.isNotEmpty()) {
                    // Einmalige verschwinden, wiederkehrende rücken auf das nächste Mal vor (nie in die Vergangenheit)
                    ExperimentalRepo.update {
                        copy(reminderList = reminderList.mapNotNull { r ->
                            when {
                                due.none { it.id == r.id } -> r
                                r.repeatDays <= 0 -> null
                                else -> {
                                    val step = r.repeatDays * 86_400_000L
                                    r.copy(at = r.at + step * ((now - r.at) / step + 1))
                                }
                            }
                        })
                    }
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

    // ---- 1b. Zeile «Heute» ------------------------------------------------------------------------------------

    private suspend fun watchToday() {
        try {
            while (true) {
                if (granted(Manifest.permission.READ_CALENDAR)) {
                    val now = System.currentTimeMillis()
                    val cal = java.util.Calendar.getInstance().apply {
                        set(java.util.Calendar.HOUR_OF_DAY, 23); set(java.util.Calendar.MINUTE, 59); set(java.util.Calendar.SECOND, 59)
                    }
                    val next = withContext(Dispatchers.IO) { todayEvents(now, cal.timeInMillis) }.firstOrNull()
                    today.value = next
                } else today.value = null
                delay(60_000)
            }
        } finally {
            today.value = null
        }
    }

    /** Termine von jetzt bis Tagesende: laufende und kommende, ohne ganztägige. */
    private fun todayEvents(from: Long, to: Long): List<TodayEvent> {
        val out = ArrayList<TodayEvent>()
        runCatching {
            val projection = arrayOf(
                CalendarContract.Instances.TITLE, CalendarContract.Instances.BEGIN,
                CalendarContract.Instances.END, CalendarContract.Instances.ALL_DAY,
            )
            CalendarContract.Instances.query(context.contentResolver, projection, from, to)?.use { c ->
                while (c.moveToNext()) {
                    if (c.getInt(3) != 0) continue
                    out += TodayEvent(c.getLong(1), c.getLong(2), c.getString(0).orEmpty())
                }
            }
        }
        return out.filter { it.end > from }.sortedBy { it.begin }
    }

    // ---- 6. Netzwechsel ---------------------------------------------------------------------------------------

    private suspend fun watchNetwork() {
        val cm = context.getSystemService(ConnectivityManager::class.java) ?: return
        // Zustand: null = unbekannt (erster Aufruf), sonst «wifi», «cell», «other» oder «none»
        var state: String? = null
        var pendingOffline: kotlinx.coroutines.Job? = null
        fun kindOf(caps: NetworkCapabilities?): String = when {
            caps == null -> "none"
            caps.hasTransport(NetworkCapabilities.TRANSPORT_WIFI) -> "wifi"
            caps.hasTransport(NetworkCapabilities.TRANSPORT_CELLULAR) -> "cell"
            else -> "other"
        }
        // Letztes Netz, das wirklich Internet hatte (für «Mobilfunk statt WLAN» auch über einen kurzen Aussetzer hinweg)
        var lastStable: String? = null
        val offlineShown = java.util.concurrent.atomic.AtomicBoolean(false)
        fun change(next: String) {
            val before = state
            state = next
            if (before == null || before == next) return
            if (!islandOn()) return
            if (next == "none") {
                pendingOffline = scope.launch {
                    // Kurze Aussetzer beim Wechseln zwischen Netzen sind kein «Offline»
                    delay(4_000)
                    offlineShown.set(true)
                    IslandBus.post(offlineNotice())
                }
                return
            }
            val from = lastStable
            lastStable = next
            when {
                // «Wieder online» nur, wenn die Meldung «Kein Netz» wirklich gezeigt wurde
                offlineShown.getAndSet(false) -> IslandBus.post(onlineNotice())
                // WLAN → Mobilfunk: nur melden, wenn die normale WLAN-Meldung («Wi-Fi getrennt», Ereignisse) aus ist
                next == "cell" && from == "wifi" && !SettingsRepo.current.evWifiOff -> IslandBus.post(cellularNotice())
            }
        }
        var current: Network? = null
        val callback = object : ConnectivityManager.NetworkCallback() {
            override fun onCapabilitiesChanged(network: Network, caps: NetworkCapabilities) {
                current = network
                pendingOffline?.cancel(); pendingOffline = null
                val kind = if (caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET)) kindOf(caps) else "none"
                main.post { change(kind) }
            }

            override fun onLost(network: Network) {
                // Beim Wechsel WLAN → Mobilfunk meldet Android das alte Netz oft nachträglich als verloren
                if (network != current) return
                main.post { change("none") }
            }
        }
        state = kindOf(runCatching { cm.getNetworkCapabilities(cm.activeNetwork) }.getOrNull())
        lastStable = state
        cm.registerDefaultNetworkCallback(callback, main)
        try {
            awaitCancellation()
        } finally {
            pendingOffline?.cancel()
            runCatching { cm.unregisterNetworkCallback(callback) }
        }
    }
}
