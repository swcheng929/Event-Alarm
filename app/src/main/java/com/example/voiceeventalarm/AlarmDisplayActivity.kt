package com.example.voiceeventalarm

import android.app.NotificationManager
import android.content.Context
import android.os.Build
import android.os.Bundle
import android.view.WindowManager
import android.widget.*
import androidx.appcompat.app.AppCompatActivity
import java.util.*

class AlarmDisplayActivity : AppCompatActivity() {

    private var dueEvents: List<EventItem> = emptyList()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        // 確保鎖屏或滑開解鎖後直接顯示在最上層
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O_MR1) {
            setShowWhenLocked(true)
            setTurnScreenOn(true)
        } else {
            @Suppress("DEPRECATION")
            window.addFlags(
                WindowManager.LayoutParams.FLAG_SHOW_WHEN_LOCKED or
                WindowManager.LayoutParams.FLAG_TURN_SCREEN_ON or
                WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON
            )
        }

        val now = System.currentTimeMillis()
        // 撈出所有已到期的事件（支援多事件同時發生一起顯示）
        dueEvents = EventStorage.getAll(this).filter { it.nextTriggerMillis <= now + 30_000 }

        val scroll = ScrollView(this)
        val layout = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(48, 80, 48, 48)
        }

        val header = TextView(this).apply {
            text = "⏰ 事件提醒 (${dueEvents.size} 筆同時到期)"
            textSize = 24f
            setPadding(0, 0, 0, 32)
        }
        layout.addView(header)

        // 顯示所有同時到期的事件說明
        dueEvents.forEach { event ->
            val card = TextView(this).apply {
                text = "📌 ${event.title}\n時間：${VoiceParser.formatTime(event.nextTriggerMillis)}"
                textSize = 18f
                setPadding(24, 24, 24, 24)
            }
            layout.addView(card)
        }

        // 延後分鐘數輸入與一鍵延後（限當天有效）
        val etMinutes = EditText(this).apply {
            setText("10")
            hint = "輸入延後分鐘數"
            inputType = android.text.InputType.TYPE_CLASS_NUMBER
        }
        layout.addView(etMinutes)

        val btnSnooze = Button(this).apply {
            text = "⏳ 一鍵延後提醒 (限今天 23:59 前有效)"
            setOnClickListener {
                val mins = etMinutes.text.toString().toIntOrNull() ?: 10
                snoozeTodayOnly(mins)
            }
        }
        layout.addView(btnSnooze)

        val btnDismiss = Button(this).apply {
            text = "✅ 確認關閉 (單次事件將自動刪除)"
            setOnClickListener {
                completeAndCleanup()
            }
        }
        layout.addView(btnDismiss)

        scroll.addView(layout)
        setContentView(scroll)
    }

    private fun snoozeTodayOnly(minutes: Int) {
        val nextTime = System.currentTimeMillis() + minutes * 60_000L
        val endOfToday = Calendar.getInstance().apply {
            set(Calendar.HOUR_OF_DAY, 23); set(Calendar.MINUTE, 59); set(Calendar.SECOND, 59)
        }.timeInMillis

        if (nextTime > endOfToday) {
            Toast.makeText(this, "已超過今天 23:59，延後功能僅限當天有效！", Toast.LENGTH_LONG).show()
            return
        }

        dueEvents.forEach { event ->
            event.nextTriggerMillis = nextTime
            EventStorage.addOrUpdate(this, event)
        }
        stopAlarmAndFinish()
    }

    private fun completeAndCleanup() {
        dueEvents.forEach { event ->
            // 推算明天同一時間，檢查是否仍在週期結束日期內
            val nextDayCal = Calendar.getInstance().apply {
                timeInMillis = event.nextTriggerMillis
                add(Calendar.DAY_OF_YEAR, 1)
            }
            if (nextDayCal.timeInMillis <= event.endDateMillis) {
                event.nextTriggerMillis = nextDayCal.timeInMillis
                EventStorage.addOrUpdate(this, event)
            } else {
                // 時間過了（單次事件或週期最後一天）直接刪除
                EventStorage.removeById(this, event.id)
            }
        }
        stopAlarmAndFinish()
    }

    private fun stopAlarmAndFinish() {
        SoundHelper.stop(this)
        val nm = getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        nm.cancel(999)
        finish()
    }

    override fun onDestroy() {
        super.onDestroy()
        SoundHelper.stop(this)
    }
}