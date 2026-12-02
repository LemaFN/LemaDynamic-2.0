package com.akira.island.ui.screens

import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import android.content.pm.ResolveInfo
import android.os.Build
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import com.akira.island.core.IslandBus
import com.akira.island.core.tr
import com.akira.island.core.trf
import com.akira.island.data.ExperimentalRepo
import com.akira.island.data.Reminder
import com.akira.island.service.ExperimentalFeatures
import com.akira.island.ui.*
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * «Experimentelle Features»: neue, noch nicht auf dem Gerät erprobte Funktionen. Jede hat einen eigenen Schalter
 * (standardmäßig aus); die nötige Erlaubnis wird erst beim Einschalten angefragt. Banner und Logik:
 * service/Experimental.kt, Speicher: data/ExperimentalRepo.kt.
 */
@Composable
fun ExperimentalScreen(onBack: () -> Unit) {
    val context = LocalContext.current
    val s by ExperimentalRepo.state.collectAsState()
    val scope = rememberCoroutineScope()
    var leadDialog by remember { mutableStateOf(false) }
    var apps by remember { mutableStateOf<List<ResolveInfo>?>(null) }
    var reminderText by remember { mutableStateOf("") }
    var reminderMin by remember { mutableStateOf("10") }
    var reminderClock by remember { mutableStateOf<Pair<Int, Int>?>(null) }
    var reminderRepeat by remember { mutableStateOf(0) }
    var message by remember { mutableStateOf<String?>(null) }

    // Erlaubnis erst beim Einschalten anfragen; nach «Zulassen» läuft die gemerkte Aktion
    var afterGrant by remember { mutableStateOf<(() -> Unit)?>(null) }
    val request = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { ok ->
        if (ok) afterGrant?.invoke() else message = tr("Без разрешения функция не работает", "Without the permission this feature can't work")
        afterGrant = null
    }
    fun withPermission(permission: String, action: () -> Unit) {
        if (ContextCompat.checkSelfPermission(context, permission) == PackageManager.PERMISSION_GRANTED) action()
        else {
            afterGrant = action
            request.launch(permission)
        }
    }
    val mediaPermission = if (Build.VERSION.SDK_INT >= 33) Manifest.permission.READ_MEDIA_IMAGES else Manifest.permission.READ_EXTERNAL_STORAGE

    Page(tr("Экспериментальные функции", "Experimental features"), onBack) {
        SettingsHint(tr("Новые функции, ещё не проверенные на устройстве. Всё выключено, пока вы не включите. Остров должен быть включён (служба специальных возможностей).",
            "New features that haven't been tried on a device yet. Everything is off until you switch it on. The island itself must be running (accessibility service)."))
        message?.let { Text(it, color = Ui.Sub, modifier = Modifier.padding(horizontal = 6.dp, vertical = 8.dp)) }

        // 1. Kalender
        SectionHeader(tr("Календарь", "Calendar"))
        Group {
            GroupToggle(if (s.calendar) Pos.First else Pos.Single, Icons.Rounded.Event, tr("Плашка перед событием", "Banner before an event"),
                tr("«Встреча через 10 мин» из календаря телефона", "“Meeting in 10 min” from your phone's calendar"), s.calendar, color = Tile.Red) { on ->
                if (on) withPermission(Manifest.permission.READ_CALENDAR) { ExperimentalRepo.update { copy(calendar = true) } }
                else ExperimentalRepo.update { copy(calendar = false) }
            }
            if (s.calendar) {
                GroupItem(Pos.Middle, Icons.Rounded.Schedule, tr("За сколько минут", "How many minutes before"),
                    trf("За {0} мин", "{0} min before", s.calendarLeadMin), color = Tile.Indigo, onClick = { leadDialog = true })
                GroupItem(Pos.Last, Icons.Rounded.PlayArrow, tr("Показать пример", "Show a sample"), null, color = Tile.Gray,
                    onClick = { IslandBus.post(ExperimentalFeatures.calendarNotice(tr("Встреча", "Meeting"), s.calendarLeadMin)) })
            }
        }
        if (s.calendar) {
            val calLog by ExperimentalFeatures.calLog.collectAsState()
            if (calLog.isNotBlank()) SettingsHint(tr("Состояние: ", "Status: ") + calLog)
        }
        SettingsHint(tr("Читается только на телефоне, ничего не отправляется. Целодневные события пропускаются.",
            "Read on the phone only, nothing is sent anywhere. All-day events are skipped."))
        Group {
            GroupToggle(Pos.Single, Icons.Rounded.Today, tr("Строка «Сегодня»", "“Today” line"),
                tr("Ближайшее событие дня на странице «Сводка» в раскрытом острове", "Your next event of the day on the Brief page of the expanded island"), s.todayLine, color = Tile.Red) { on ->
                if (on) withPermission(Manifest.permission.READ_CALENDAR) { ExperimentalRepo.update { copy(todayLine = true) } }
                else ExperimentalRepo.update { copy(todayLine = false) }
            }
        }
        SettingsHint(tr("Нужна «Сводка» (Допы → Сводка) и страница «Дата и время». Обновляется раз в минуту.",
            "Needs the Brief page to be on (Extras → Brief) and its Date and time page. Updates once a minute."))

        // 2. Live-Karte für beliebige Apps
        SectionHeader(tr("Живая карточка для любых приложений", "Live card for any app"))
        Group {
            GroupToggle(if (s.liveApps) Pos.First else Pos.Single, Icons.Rounded.Sensors, tr("Постоянные уведомления как живая активность", "Ongoing notifications as live activity"),
                tr("Для выбранных приложений: как навигатор или такси", "For apps you choose: like navigation or taxi"), s.liveApps, color = Tile.Green) { on ->
                ExperimentalRepo.update { copy(liveApps = on) }
            }
            if (s.liveApps) {
                GroupItem(if (s.liveAppList.isEmpty()) Pos.Last else Pos.Middle, Icons.Rounded.Apps, tr("Добавить приложение", "Add app"),
                    tr("Например, футбол, расписание или таймер", "For example football scores, timetables or timers"), color = Tile.Purple, onClick = {
                        scope.launch {
                            apps = withContext(Dispatchers.IO) {
                                context.packageManager.queryIntentActivities(Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER), 0)
                                    .distinctBy { it.activityInfo.packageName }.sortedBy { it.loadLabel(context.packageManager).toString() }
                            }
                        }
                    })
                s.liveAppList.forEachIndexed { i, pkg ->
                    val visual = com.akira.island.island.rememberAppShortcut(pkg)
                    SelectedShortcutRow(visual.label, visual.icon, null) { ExperimentalRepo.update { copy(liveAppList = liveAppList - pkg) } }
                }
            }
        }
        SettingsHint(tr("Нужна включённая «Навигация, такси и доставка» в динамических карточках. Заголовок и текст берутся из уведомления приложения; насколько хорошо они подойдут, пока неизвестно.",
            "Some apps keep a notification pinned that you can't swipe away (weather, navigation, timers). Apps you add here get that notification shown on the island as a live card. Needs “Dynamic cards → Navigation, taxi and delivery” to be on. How well it fits depends on the app and isn't known yet."))

        // 3. Screenshot-Banner
        SectionHeader(tr("Скриншот", "Screenshot"))
        Group {
            GroupToggle(if (s.screenshot) Pos.First else Pos.Single, Icons.Rounded.Screenshot, tr("Плашка «Скриншот сохранён»", "“Screenshot saved” banner"),
                tr("Показывается, когда в галерее появляется новый снимок экрана", "Shown when a new screenshot appears in your gallery"), s.screenshot, color = Tile.Blue) { on ->
                if (on) withPermission(mediaPermission) { ExperimentalRepo.update { copy(screenshot = true) } }
                else ExperimentalRepo.update { copy(screenshot = false) }
            }
            if (s.screenshot) GroupItem(Pos.Last, Icons.Rounded.PlayArrow, tr("Показать пример", "Show a sample"), null, color = Tile.Gray,
                onClick = { IslandBus.post(ExperimentalFeatures.screenshotNotice()) })
        }
        if (s.screenshot) {
            val shotLog by ExperimentalFeatures.shotLog.collectAsState()
            if (shotLog.isNotBlank()) SettingsHint(tr("Состояние: ", "Status: ") + shotLog)
        }
        SettingsHint(tr("Нужен доступ к фото (на Android 14 — ко всем, не «выбранным»). На плашке — маленькое превью, нажатие открывает снимок. Ничего не отправляется.",
            "Needs photo access (on Android 14 choose all photos, not “selected”). The banner shows a small preview and tapping it opens the screenshot. Nothing is sent anywhere."))

        // 4. Erinnerungen
        SectionHeader(tr("Напоминания", "Reminders"))
        Group {
            GroupToggle(if (s.reminders) Pos.First else Pos.Single, Icons.Rounded.NotificationsActive, tr("Быстрые напоминания", "Quick reminders"),
                tr("Короткий текст и время — остров покажет его в нужный момент", "A short text and a time — the island shows it when it's due"), s.reminders, color = Tile.Orange) { on ->
                ExperimentalRepo.update { copy(reminders = on) }
            }
            if (s.reminders) {
                s.reminderList.sortedBy { it.at }.forEach { r ->
                    GroupItem(Pos.Middle, Icons.Rounded.Alarm, r.text.ifBlank { tr("Напоминание", "Reminder") },
                        java.text.DateFormat.getDateTimeInstance(java.text.DateFormat.SHORT, java.text.DateFormat.SHORT).format(java.util.Date(r.at)) +
                            when (r.repeatDays) { 1 -> " · " + tr("каждый день", "daily"); 7 -> " · " + tr("каждую неделю", "weekly"); else -> "" }, color = Tile.Orange) {
                        IconButton(onClick = { ExperimentalRepo.update { copy(reminderList = reminderList - r) } }) {
                            Icon(Icons.Rounded.Close, tr("Удалить", "Delete"), tint = Ui.Sub)
                        }
                    }
                }
                GroupItem(Pos.Last, Icons.Rounded.Info, tr("Новое напоминание", "New reminder"),
                    tr("Введите текст и минуты — или выберите быстрый вариант", "Type a text and the minutes — or tap a quick choice"), color = Tile.Gray)
            }
        }
        if (s.reminders) {
            OutlinedTextField(reminderText, { reminderText = it.take(60) }, label = { Text(tr("Текст", "Text")) }, singleLine = true,
                modifier = Modifier.fillMaxWidth().padding(top = 8.dp))
            Row(Modifier.fillMaxWidth().padding(top = 4.dp), horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                OutlinedTextField(reminderMin, { reminderMin = it.filter(Char::isDigit).take(4) }, label = { Text(tr("Минуты", "Minutes")) }, singleLine = true,
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number), modifier = Modifier.weight(1f))
                Button(enabled = reminderText.isNotBlank() && (reminderClock != null || (reminderMin.toIntOrNull() ?: 0) >= 1), onClick = {
                    val now = System.currentTimeMillis()
                    val clock = reminderClock
                    val at = if (clock != null) {
                        // Nächstes Vorkommen dieser Uhrzeit (heute, sonst morgen)
                        val c = java.util.Calendar.getInstance().apply {
                            set(java.util.Calendar.HOUR_OF_DAY, clock.first); set(java.util.Calendar.MINUTE, clock.second)
                            set(java.util.Calendar.SECOND, 0); set(java.util.Calendar.MILLISECOND, 0)
                            if (timeInMillis <= now) add(java.util.Calendar.DAY_OF_YEAR, 1)
                        }
                        c.timeInMillis
                    } else now + reminderMin.toInt().coerceIn(1, 10080) * 60_000L
                    val r = Reminder(now, reminderText.trim(), at, reminderRepeat)
                    ExperimentalRepo.update { copy(reminderList = reminderList + r) }
                    reminderText = ""
                }) { Text(tr("Добавить", "Add")) }
            }
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                listOf(1, 10, 30, 60).forEach { min ->
                    TextButton(onClick = { reminderMin = min.toString(); reminderClock = null }) { Text(trf("через {0} мин", "in {0} min", min)) }
                }
            }
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                val clock = reminderClock
                TextButton(onClick = {
                    android.app.TimePickerDialog(context, { _, h, m -> reminderClock = h to m }, clock?.first ?: 8, clock?.second ?: 0,
                        android.text.format.DateFormat.is24HourFormat(context)).show()
                }) {
                    Text(if (clock == null) tr("В определённое время…", "At a set time…")
                        else trf("В {0}", "At {0}", "%02d:%02d".format(clock.first, clock.second)))
                }
                if (clock != null) TextButton(onClick = { reminderClock = null }) { Text(tr("Сбросить", "Clear")) }
            }
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                listOf(0 to tr("Один раз", "Once"), 1 to tr("Каждый день", "Daily"), 7 to tr("Каждую неделю", "Weekly")).forEach { (days, label) ->
                    FilterChip(selected = reminderRepeat == days, onClick = { reminderRepeat = days }, label = { Text(label) })
                }
            }
        }
        SettingsHint(tr("Напоминание появится, когда экран включён и остров работает. Если телефон был выключен, оно покажется при следующем включении.",
            "A reminder shows once the screen is on and the island is running. If the phone was off at that time it shows at the next opportunity."))

        // 5. Mikrofon / Kamera
        SectionHeader(tr("Микрофон и камера", "Microphone and camera"))
        Group {
            GroupToggle(Pos.First, Icons.Rounded.Mic, tr("Микрофон используется", "Microphone in use"),
                tr("Плашка, когда какое-то приложение начинает запись звука", "A banner when some app starts recording audio"), s.privacyMic, color = Tile.Orange) {
                ExperimentalRepo.update { copy(privacyMic = it) }
            }
            GroupToggle(Pos.Middle, Icons.Rounded.PhotoCamera, tr("Камера используется", "Camera in use"),
                tr("Плашка, когда какое-то приложение открывает камеру", "A banner when some app opens the camera"), s.privacyCamera, color = Tile.Green) {
                ExperimentalRepo.update { copy(privacyCamera = it) }
            }
            GroupItem(Pos.Last, Icons.Rounded.PlayArrow, tr("Показать пример", "Show a sample"), null, color = Tile.Gray, onClick = {
                // Nur das zeigen, was eingeschaltet ist; sind beide an, erst Mikrofon, dann Kamera
                val mic = s.privacyMic || !s.privacyCamera
                if (mic) IslandBus.post(ExperimentalFeatures.micNotice())
                if (s.privacyCamera) {
                    if (mic) scope.launch { kotlinx.coroutines.delay(4500); IslandBus.post(ExperimentalFeatures.cameraNotice()) }
                    else IslandBus.post(ExperimentalFeatures.cameraNotice())
                }
            })
        }
        SettingsHint(tr("Android не сообщает остров, КАКОЕ приложение использует микрофон или камеру, — только что это происходит. Фонарик и разблокировка по лицу не считаются.",
            "Android doesn't tell the island WHICH app uses the microphone or camera — only that it happens. The flashlight and face unlock don't count."))

        // 6. Netzwechsel
        SectionHeader(tr("Сеть", "Network"))
        Group {
            GroupToggle(if (s.network) Pos.First else Pos.Single, Icons.Rounded.SignalCellularAlt, tr("Смена сети", "Network changes"),
                tr("Плашка: мобильная сеть вместо Wi-Fi, нет сети, снова онлайн", "A banner: mobile data instead of Wi-Fi, offline, back online"), s.network, color = Tile.Orange) { on ->
                ExperimentalRepo.update { copy(network = on) }
            }
            if (s.network) GroupItem(Pos.Last, Icons.Rounded.PlayArrow, tr("Показать пример", "Show a sample"), null, color = Tile.Gray, onClick = {
                IslandBus.post(ExperimentalFeatures.cellularNotice())
                scope.launch {
                    kotlinx.coroutines.delay(4500); IslandBus.post(ExperimentalFeatures.offlineNotice())
                    kotlinx.coroutines.delay(4500); IslandBus.post(ExperimentalFeatures.onlineNotice())
                }
            })
        }
        SettingsHint(tr("Подключение и отключение Wi-Fi уже есть в «События». Здесь — «Нет сети» (от 4 секунд без связи) с «Снова онлайн» и переход на мобильную сеть, если плашка «Wi-Fi отключён» выключена.",
            "Wi-Fi connecting and disconnecting is already in Events. This only covers “No network” (4+ seconds without a connection) with “Back online”, and switching to mobile data when the “Wi-Fi disconnected” banner is off."))
        Spacer(Modifier.height(24.dp))
    }

    if (leadDialog) ChoiceDialog(tr("За сколько минут", "How many minutes before"), listOf(5, 10, 15, 30, 60), s.calendarLeadMin,
        { trf("{0} мин", "{0} min", it) }, { v -> ExperimentalRepo.update { copy(calendarLeadMin = v) } }) { leadDialog = false }

    apps?.let { available ->
        AlertDialog(onDismissRequest = { apps = null }, title = { Text(tr("Выберите приложение", "Choose app")) }, text = {
            Column(Modifier.heightIn(max = 400.dp).verticalScroll(rememberScrollState())) {
                available.forEach { app ->
                    Text(app.loadLabel(context.packageManager).toString(), modifier = Modifier.fillMaxWidth().clickable {
                        ExperimentalRepo.update { copy(liveAppList = (liveAppList + app.activityInfo.packageName).distinct().takeLast(10)) }
                        apps = null
                    }.padding(12.dp))
                }
            }
        }, confirmButton = { TextButton(onClick = { apps = null }) { Text(tr("Закрыть", "Close")) } })
    }
}
