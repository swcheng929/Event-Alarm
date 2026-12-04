package com.example.voiceeventalarm

import android.app.*
import android.content.*
import android.media.*
import android.os.Build
import android.provider.Settings
import androidx.core.app.NotificationCompat
import com.google.gson.Gson
import com.google.gson.reflect.TypeToken
import java.text.SimpleDateFormat
import java.util.*
import java.util.regex.Pattern

data class EventItem(
    val id: String = UUID.randomUUID().toString(),
    val title: String,
    val startDateMillis: Long,
    val endDateMillis: Long,
    val hour: Int,
    val minute: Int,
    var nextTriggerMillis: Long
)

object EventStorage {
    private const val PREF_NAME = "event_alarm_prefs"
    private const val KEY_EVENTS = "events_list"
    private val gson = Gson()

    fun getAll(context: Context): MutableList<EventItem> {
        val json = context.getSharedPreferences(PREF_NAME, Context.MODE_PRIVATE).getString(KEY_EVENTS, "[]")
        val type = object : TypeToken<MutableList<EventItem>>() {}.type
        return gson.fromJson(json, type) ?: mutableListOf()
    }

    fun saveAll(context: Context, list: List<EventItem>) {
        context.getSharedPreferences(PREF_NAME, Context.MODE_PRIVATE)
            .edit().putString(KEY_EVENTS, gson.toJson(list)).apply()
    }

    fun addOrUpdate(context: Context, item: EventItem) {
        val list = getAll(context)
        list.removeAll { it.id == item.id }
        list.add(item)
        saveAll(context, list)
        AlarmScheduler.scheduleNext(context)
    }

    fun removeById(context: Context, id: String) {
        val list = getAll(context)
        list.removeAll { it.id == id }
        saveAll(context, list)
        AlarmScheduler.scheduleNext(context)
    }
}

object AlarmScheduler {
    fun scheduleNext(context: Context) {
        val now = System.currentTimeMillis()
        val upcoming = EventStorage.getAll(context)
            .filter { it.nextTriggerMillis > now - 60_000 }
            .minByOrNull { it.nextTriggerMillis } ?: return

        val alarmManager = context.getSystemService(Context.ALARM_SERVICE) as AlarmManager
        val intent = Intent(context, AlarmReceiver::class.java)
        val pending = PendingIntent.getBroadcast(
            context, 1001, intent, PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        val triggerAt = maxOf(upcoming.nextTriggerMillis, now + 1000)
        val info = AlarmManager.AlarmClockInfo(triggerAt, pending)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S && !alarmManager.canScheduleExactAlarms()) {
            alarmManager.set(AlarmManager.RTC_WAKEUP, triggerAt, pending)
        } else {
            alarmManager.setAlarmClock(info, pending)
        }
    }
}

object SoundHelper {
    private var mediaPlayer: MediaPlayer? = null
    private var originalAlarmVol: Int = -1

    fun playAt20Percent(context: Context) {
        stop(context)
        val audioManager = context.getSystemService(Context.AUDIO_SERVICE) as AudioManager
        originalAlarmVol = audioManager.getStreamVolume(AudioManager.STREAM_ALARM)
        val maxVol = audioManager.getStreamMaxVolume(AudioManager.STREAM_ALARM)
        val targetVol = maxOf(1, (maxVol * 0.20).toInt())
        audioManager.setStreamVolume(AudioManager.STREAM_ALARM, targetVol, 0)

        val alarmUri = RingtoneManager.getDefaultUri(RingtoneManager.TYPE_ALARM)
            ?: Settings.System.DEFAULT_NOTIFICATION_URI

        mediaPlayer = MediaPlayer().apply {
            setDataSource(context, alarmUri)
            setAudioAttributes(
                AudioAttributes.Builder()
                    .setUsage(AudioAttributes.USAGE_ALARM)
                    .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION)
                    .build()
            )
            isLooping = true
            prepare()
            start()
        }
    }

    fun stop(context: Context) {
        mediaPlayer?.stop()
        mediaPlayer?.release()
        mediaPlayer = null
        if (originalAlarmVol >= 0) {
            val audioManager = context.getSystemService(Context.AUDIO_SERVICE) as AudioManager
            audioManager.setStreamVolume(AudioManager.STREAM_ALARM, originalAlarmVol, 0)
            originalAlarmVol = -1
        }
    }
}

class AlarmReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        SoundHelper.playAt20Percent(context)

        val channelId = "voice_event_alarm_channel"
        val nm = context.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val ch = NotificationChannel(channelId, "事件鬧鐘提醒", NotificationManager.IMPORTANCE_HIGH).apply {
                setSound(null, null)
            }
            nm.createNotificationChannel(ch)
        }

        val fullScreenIntent = Intent(context, AlarmDisplayActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP
        }
        val fullScreenPending = PendingIntent.getActivity(
            context, 2002, fullScreenIntent, PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        val notification = NotificationCompat.Builder(context, channelId)
            .setSmallIcon(android.R.drawable.ic_lock_idle_alarm)
            .setContentTitle("事件時間到了！")
            .setContentText("點擊或滑開查看所有到期事件")
            .setPriority(NotificationCompat.PRIORITY_MAX)
            .setCategory(NotificationCompat.CATEGORY_ALARM)
            .setFullScreenIntent(fullScreenPending, true)
            .setAutoCancel(true)
            .build()

        nm.notify(999, notification)
        context.startActivity(fullScreenIntent)
    }
}

object VoiceParser {
    fun parse(text: String): EventItem {
        val now = Calendar.getInstance()
        val year = now.get(Calendar.YEAR)

        // 1. 解析時間 (支援：下午3點半、15點20分、中午12點、8點)
        var hour = now.get(Calendar.HOUR_OF_DAY)
        var minute = (now.get(Calendar.MINUTE) + 1) % 60
        val isPM = text.contains("下午") || text.contains("晚上") || text.contains("傍晚")
        val isNoon = text.contains("中午")

        val timeMatcher = Pattern.compile("(\\d{1,2})[點時:：](\\d{1,2}|半)?").matcher(text)
        if (timeMatcher.find()) {
            hour = timeMatcher.group(1)?.toIntOrNull() ?: hour
            if (isPM && hour < 12) hour += 12
            if (isNoon && hour in 1..11) hour += 12
            val minStr = timeMatcher.group(2)
            minute = when (minStr) {
                "半" -> 30
                null -> 0
                else -> minStr.toIntOrNull() ?: 0
            }
        }

        // 2. 解析日期 (支援：今天、明天、後天、以及 幾月幾號到幾月幾號)
        val dateMatcher = Pattern.compile("(\\d{1,2})月(\\d{1,2})[日號]").matcher(text)
        val dates = mutableListOf<Pair<Int, Int>>()
        while (dateMatcher.find()) {
            val m = dateMatcher.group(1)?.toIntOrNull() ?: continue
            val d = dateMatcher.group(2)?.toIntOrNull() ?: continue
            dates.add(m to d)
        }

        val startCal = Calendar.getInstance().apply {
            set(Calendar.HOUR_OF_DAY, 0); set(Calendar.MINUTE, 0); set(Calendar.SECOND, 0)
            when {
                dates.isNotEmpty() -> {
                    val targetYear = if (dates[0].first < now.get(Calendar.MONTH) + 1) year + 1 else year
                    set(targetYear, dates[0].first - 1, dates[0].second)
                }
                text.contains("明天") -> add(Calendar.DAY_OF_YEAR, 1)
                text.contains("後天") -> add(Calendar.DAY_OF_YEAR, 2)
            }
        }

        val endCal = (startCal.clone() as Calendar).apply {
            if (dates.size >= 2) {
                val endYear = if (dates[1].first < dates[0].first) startCal.get(Calendar.YEAR) + 1 else startCal.get(Calendar.YEAR)
                set(endYear, dates[1].first - 1, dates[1].second)
            }
            set(Calendar.HOUR_OF_DAY, 23); set(Calendar.MINUTE, 59); set(Calendar.SECOND, 59)
        }

        val triggerCal = (startCal.clone() as Calendar).apply {
            set(Calendar.HOUR_OF_DAY, hour)
            set(Calendar.MINUTE, minute)
            set(Calendar.SECOND, 0)
            if (dates.isEmpty() && !text.contains("今天") && !text.contains("明天") && !text.contains("後天")) {
                if (timeInMillis <= System.currentTimeMillis()) {
                    add(Calendar.DAY_OF_YEAR, 1)
                    startCal.add(Calendar.DAY_OF_YEAR, 1)
                    endCal.add(Calendar.DAY_OF_YEAR, 1)
                }
            }
        }

        return EventItem(
            title = text,
            startDateMillis = startCal.timeInMillis,
            endDateMillis = endCal.timeInMillis,
            hour = hour,
            minute = minute,
            nextTriggerMillis = triggerCal.timeInMillis
        )
    }

    fun formatTime(millis: Long): String =
        SimpleDateFormat("MM/dd HH:mm", Locale.getDefault()).format(Date(millis))
}
