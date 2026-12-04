package com.example.voiceeventalarm

import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.os.Build
import android.os.Bundle
import android.speech.RecognizerIntent
import android.view.Gravity
import android.widget.*
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AppCompatActivity
import androidx.core.content.ContextCompat

class MainActivity : AppCompatActivity() {

    private lateinit var listContainer: LinearLayout

    private val speechLauncher = registerForActivityResult(ActivityResultContracts.StartActivityForResult()) { res ->
        if (res.resultCode == RESULT_OK) {
            val spoken = res.data?.getStringArrayListExtra(RecognizerIntent.EXTRA_RESULTS)?.firstOrNull()
            if (!spoken.isNullOrBlank()) {
                val item = VoiceParser.parse(spoken)
                EventStorage.addOrUpdate(this, item)
                refreshList()
                Toast.makeText(this, "已建立：${item.title}", Toast.LENGTH_LONG).show()
            }
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        requestAllPermissions()

        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setBackgroundColor(Color.parseColor("#F5F7FA"))
            setPadding(48, 64, 48, 48)
        }

        val titleView = TextView(this).apply {
            text = "⏰ 語音事件鬧鐘"
            textSize = 26f
            setTypeface(null, Typeface.BOLD)
            setTextColor(Color.parseColor("#1A1C1E"))
            setPadding(0, 0, 0, 32)
        }

        val btnVoice = Button(this).apply {
            text = "🎤 按下說話新增事件"
            textSize = 18f
            setTextColor(Color.WHITE)
            background = GradientDrawable().apply {
                setColor(Color.parseColor("#2563EB"))
                cornerRadius = 32f
            }
            setPadding(32, 36, 32, 36)
            setOnClickListener { startVoiceInput() }
        }

        val btnTest10s = Button(this).apply {
            text = "⏱️ 10 秒快速測試 (20% 靜音突破)"
            textSize = 14f
            setTextColor(Color.parseColor("#2563EB"))
            background = GradientDrawable().apply {
                setColor(Color.parseColor("#EFF6FF"))
                cornerRadius = 24f
            }
            val params = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            ).apply { topMargin = 24; bottomMargin = 36 }
            layoutParams = params
            setOnClickListener {
                val item = EventItem(
                    title = "測試事件提醒 (10秒後觸發)",
                    startDateMillis = System.currentTimeMillis(),
                    endDateMillis = System.currentTimeMillis() + 86400_000,
                    hour = 0, minute = 0,
                    nextTriggerMillis = System.currentTimeMillis() + 10_000
                )
                EventStorage.addOrUpdate(this@MainActivity, item)
                refreshList()
                Toast.makeText(this@MainActivity, "請切靜音並鎖屏，10秒後測試！", Toast.LENGTH_SHORT).show()
            }
        }

        val scroll = ScrollView(this)
        listContainer = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
        }
        scroll.addView(listContainer)

        root.addView(titleView)
        root.addView(btnVoice)
        root.addView(btnTest10s)
        root.addView(scroll)
        setContentView(root)
    }

    override fun onResume() {
        super.onResume()
        refreshList()
    }

    private fun startVoiceInput() {
        val intent = Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH).apply {
            putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
            putExtra(RecognizerIntent.EXTRA_LANGUAGE, "zh-TW")
            putExtra(RecognizerIntent.EXTRA_PROMPT, "例：明天下午3點半開會、12月10號到15號早上8點吃藥")
        }
        speechLauncher.launch(intent)
    }

    private fun refreshList() {
        listContainer.removeAllViews()
        val items = EventStorage.getAll(this).sortedBy { it.nextTriggerMillis }
        if (items.isEmpty()) {
            listContainer.addView(TextView(this).apply {
                text = "目前沒有排程事件，點擊上方藍色按鈕開始語音建立。"
                textSize = 15f
                setTextColor(Color.GRAY)
            })
            return
        }

        items.forEach { item ->
            val card = LinearLayout(this).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
                background = GradientDrawable().apply {
                    setColor(Color.WHITE)
                    cornerRadius = 28f
                }
                setPadding(36, 32, 24, 32)
                val params = LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.MATCH_PARENT,
                    LinearLayout.LayoutParams.WRAP_CONTENT
                ).apply { bottomMargin = 24 }
                layoutParams = params
            }

            val infoLayout = LinearLayout(this).apply {
                orientation = LinearLayout.VERTICAL
                layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
            }

            val tvTitle = TextView(this).apply {
                text = item.title
                textSize = 17f
                setTypeface(null, Typeface.BOLD)
                setTextColor(Color.parseColor("#111827"))
            }

            val tvTime = TextView(this).apply {
                text = "🔔 下次提醒：${VoiceParser.formatTime(item.nextTriggerMillis)}"
                textSize = 14f
                setTextColor(Color.parseColor("#2563EB"))
                setPadding(0, 8, 0, 0)
            }

            val btnDel = Button(this).apply {
                text = "刪除"
                textSize = 13f
                setTextColor(Color.parseColor("#DC2626"))
                background = GradientDrawable().apply {
                    setColor(Color.parseColor("#FEE2E2"))
                    cornerRadius = 20f
                }
                setOnClickListener {
                    EventStorage.removeById(this@MainActivity, item.id)
                    refreshList()
                }
            }

            infoLayout.addView(tvTitle)
            infoLayout.addView(tvTime)
            card.addView(infoLayout)
            card.addView(btnDel)
            listContainer.addView(card)
        }
    }

    private fun requestAllPermissions() {
        val perms = mutableListOf(Manifest.permission.RECORD_AUDIO)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            perms.add(Manifest.permission.POST_NOTIFICATIONS)
        }
        val missing = perms.filter { ContextCompat.checkSelfPermission(this, it) != PackageManager.PERMISSION_GRANTED }
        if (missing.isNotEmpty()) requestPermissions(missing.toTypedArray(), 100)
    }
}
