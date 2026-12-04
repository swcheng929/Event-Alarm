package com.example.voiceeventalarm

import android.app.NotificationManager
import android.content.Context
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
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
        dueEvents = EventStorage.getAll(this).filter { it.nextTriggerMillis <= now + 30_000 }

        val scroll = ScrollView(this).apply {
            setBackgroundColor(Color.parseColor("#111827"))
        }
        val layout = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(48, 96, 48, 64)
        }

        val header = TextView(this).apply {
            text = "⏰ 事件提醒 (${dueEvents.size} 筆同時到期)"
            textSize = 26f
            setTypeface(null, Typeface.BOLD)
            setTextColor(Color.WHITE)
            setPadding(0, 0, 0, 36)
        }
        layout.addView(header)

        // 高對比事件卡片列表
        dueEvents.forEach { event ->
            val card = LinearLayout(this).apply {
                orientation = LinearLayout.VERTICAL
                background = GradientDrawable().apply {
                    setColor(Color.parseColor("#1F2937"))
                    cornerRadius = 28f
                }
                setPadding(36, 32, 36, 32)
                val params = LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.MATCH_PARENT,
                    LinearLayout.LayoutParams.WRAP_CONTENT
                ).apply { bottomMargin = 24 }
                layoutParams = params
            }

            val tvTitle = TextView(this).apply {
                text = "📌 ${event.title}"
                textSize = 20f
                setTypeface(null, Typeface.BOLD)
                setTextColor(Color.parseColor("#F9FAFB"))
            }
            val tvTime = TextView(this).apply {
                text = "觸發時間：${EventStorage.formatDateTime(event.nextTriggerMillis)}"
                textSize = 14f
                setTextColor(Color.parseColor("#93C5FD"))
                setPadding(0, 10, 0, 0)
            }
            card.addView(tvTitle)
            card.addView(tvTime)
            layout.addView(card)
        }

        val snoozeLabel = TextView(this).apply {
            text = "⏳ 一鍵延後提醒 (限今天 23:59 前有效)："
            textSize = 15f
            setTextColor(Color.parseColor("#D1D5DB"))
            setPadding(0, 24, 0, 16)
        }
        layout.addView(snoozeLabel)

        // 三顆一鍵快捷延後按鈕
        val snoozeRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            val params = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            ).apply { bottomMargin = 36 }
            layoutParams = params
        }

        listOf(5, 10, 30).forEach { mins ->
            val btn = Button(this).apply {
                text = "+${mins} 分鐘"
                textSize = 16f
                setTextColor(Color.WHITE)
                background = GradientDrawable().apply {
                    setColor(Color.parseColor("#D97706"))
                    cornerRadius = 24f
                }
                val btnParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f).apply {
                    setMargins(8, 0, 8, 0)
                }
                layoutParams = btnParams
                setPadding(0, 28, 0, 28)
                setOnClickListener { snoozeTodayOnly(mins) }
            }
            snoozeRow.addView(btn)
        }
        layout.addView(snoozeRow)

        val btnDismiss = Button(this).apply {
            text = "✅ 確認完成 (單次事件自動刪除)"
            textSize = 18f
            setTextColor(Color.WHITE)
            background = GradientDrawable().apply {
                setColor(Color.parseColor("#16A34A"))
                cornerRadius = 28f
            }
            setPadding(32, 36, 32, 36)
            setOnClickListener { completeAndCleanup() }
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
        Toast.makeText(this, "已延後 $minutes 分鐘提醒", Toast.LENGTH_SHORT).show()
        stopAlarmAndFinish()
    }

    private fun completeAndCleanup() {
        val now = System.currentTimeMillis()
        dueEvents.forEach { event ->
            val nextTime = EventStorage.computeNextTrigger(
                event.startDateMillis,
                event.endDateMillis,
                event.dailyTimes,
                maxOf(now, event.nextTriggerMillis)
            )
            if (nextTime > 0L) {
                event.nextTriggerMillis = nextTime
                EventStorage.addOrUpdate(this, event)
            } else {
                // 所有日期與所有時段都已結束，自動刪除事件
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
