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

data class EventItem(
    val id: String = UUID.randomUUID().toString(),
    val title: String,
    val startDateMillis: Long,      // 開始日 00:00:00
    val endDateMillis: Long,        // 結束日 23:59:59
    val dailyTimes: List<String>,   // 每日多個提醒時間，例如 ["12:00", "13:00", "19:00"]
    var nextTriggerMillis: Long     // 下一次要響鈴的時間戳記
)

object EventStorage {
    private const val PREF_NAME = "event_alarm_prefs_v2"
    private const val KEY_EVENTS = "events_list"
    private const val KEY_API = "gemini_api_key"
    private val gson = Gson()

    fun getApiKey(context: Context): String =
        context.getSharedPreferences(PREF_NAME, Context.MODE_PRIVATE).getString(KEY_API, "") ?: ""

    fun saveApiKey(context: Context, key: String) {
        context.getSharedPreferences(PREF_NAME, Context.MODE_PRIVATE)
            .edit().putString(KEY_API, key.trim()).apply()
    }

    fun getAll(context: Context): MutableList<EventItem> {
        val json = context.getSharedPreferences(PREF_NAME, Context.MODE_PRIVATE).getString(KEY_EVENTS, "[]")
        val type = object : TypeToken<MutableList<EventItem>>() {}.type
        return gson.fromJson(json, type) ?: mutableListOf()
    }

    fun saveAll(context: Context, list: List<EventItem>) {
        context.getSharedPreferences(PREF_NAME, Context.MODE_PRIVATE)
            .edit().putString(KEY_EVENTS, gson.toJson(list)).apply()
        AlarmScheduler.scheduleNext(context)
    }

    fun addOrUpdate(context: Context, item: EventItem) {
        val list = getAll(context)
        list.removeAll { it.id == item.id }
        list.add(item)
        saveAll(context, list)
    }

    fun removeById(context: Context, id: String) {
        val list = getAll(context)
        list.removeAll { it.id == id }
        saveAll(context, list)
    }

    // 計算從 afterMillis 之後，該事件下一個最近的提醒時間（若已超過 endDateMillis 則回傳 -1）
    fun computeNextTrigger(startDateMillis: Long, endDateMillis: Long, dailyTimes: List<String>, afterMillis: Long): Long {
        val validTimes = dailyTimes.mapNotNull { str ->
            val parts = str.trim().split(":")
            if (parts.size == 2) {
                val h = parts[0].toIntOrNull()
                val m = parts[1].toIntOrNull()
                if (h != null && m != null && h in 0..23 && m in 0..59) h to m else null
            } else null
        }.sortedWith(compareBy({ it.first }, { it.second }))

        if (validTimes.isEmpty()) return -1L

        val cal = Calendar.getInstance().apply {
            timeInMillis = maxOf(startDateMillis, afterMillis)
            set(Calendar.HOUR_OF_DAY, 0)
            set(Calendar.MINUTE, 0)
            set(Calendar.SECOND, 0)
            set(Calendar.MILLISECOND, 0)
        }

        while (cal.timeInMillis <= endDateMillis) {
            for ((h, m) in validTimes) {
                val candidate = (cal.clone() as Calendar).apply {
                    set(Calendar.HOUR_OF_DAY, h)
                    set(Calendar.MINUTE, m)
                    set(Calendar.SECOND, 0)
                    set(Calendar.MILLISECOND, 0)
                }.timeInMillis

                if (candidate > afterMillis && candidate <= endDateMillis) {
                    return candidate
                }
            }
            cal.add(Calendar.DAY_OF_YEAR, 1)
        }
        return -1L
    }

    fun parseDateStart(dateStr: String): Long {
        val sdf = SimpleDateFormat("yyyy-MM-dd", Locale.getDefault())
        val d = sdf.parse(dateStr) ?: Date()
        return Calendar.getInstance().apply {
            time = d
            set(Calendar.HOUR_OF_DAY, 0); set(Calendar.MINUTE, 0); set(Calendar.SECOND, 0); set(Calendar.MILLISECOND, 0)
        }.timeInMillis
    }

    fun parseDateEnd(dateStr: String): Long {
        val sdf = SimpleDateFormat("yyyy-MM-dd", Locale.getDefault())
        val d = sdf.parse(dateStr) ?: Date()
        return Calendar.getInstance().apply {
            time = d
            set(Calendar.HOUR_OF_DAY, 23); set(Calendar.MINUTE, 59); set(Calendar.SECOND, 59); set(Calendar.MILLISECOND, 999)
        }.timeInMillis
    }

    fun formatDate(millis: Long): String = SimpleDateFormat("yyyy-MM-dd", Locale.getDefault()).format(Date(millis))
    fun formatDateTime(millis: Long): String = SimpleDateFormat("MM/dd HH:mm", Locale.getDefault()).format(Date(millis))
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
            .setContentText("滑開或點擊查看所有到期事件")
            .setPriority(NotificationCompat.PRIORITY_MAX)
            .setCategory(NotificationCompat.CATEGORY_ALARM)
            .setFullScreenIntent(fullScreenPending, true)
            .setAutoCancel(true)
            .build()

        nm.notify(999, notification)
        context.startActivity(fullScreenIntent)
    }
}
