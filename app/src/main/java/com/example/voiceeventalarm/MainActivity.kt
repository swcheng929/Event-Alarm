package com.example.voiceeventalarm

import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import android.os.Bundle
import android.speech.RecognizerIntent
import android.widget.*
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AppCompatActivity
import androidx.core.content.ContextCompat

class MainActivity : AppCompatActivity() {

    private lateinit var tvList: TextView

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

        val layout = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(48, 64, 48, 48)
        }

        val btnVoice = Button(this).apply {
            text = "🎤 語音新增事件 (例：12月10號到12月15號下午3點開會)"
            setOnClickListener { startVoiceInput() }
        }

        val btnTest10s = Button(this).apply {
            text = "⏱️ 測試：10 秒後響鈴 (驗證靜音 20% 音量與鎖屏)"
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
                Toast.makeText(this@MainActivity, "請把手機切靜音並鎖屏，10秒後測試！", Toast.LENGTH_LONG).show()
            }
        }

        tvList = TextView(this).apply {
            textSize = 16f
            setPadding(0, 32, 0, 0)
        }

        layout.addView(btnVoice)
        layout.addView(btnTest10s)
        layout.addView(tvList)
        setContentView(layout)
    }

    override fun onResume() {
        super.onResume()
        refreshList()
    }

    private fun startVoiceInput() {
        val intent = Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH).apply {
            putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
            putExtra(RecognizerIntent.EXTRA_LANGUAGE, "zh-TW")
            putExtra(RecognizerIntent.EXTRA_PROMPT, "請說出日期、時間與事件內容")
        }
        speechLauncher.launch(intent)
    }

    private fun refreshList() {
        val items = EventStorage.getAll(this).sortedBy { it.nextTriggerMillis }
        tvList.text = if (items.isEmpty()) "目前沒有排程事件" else {
            "📋 目前排程事件：\n\n" + items.joinToString("\n\n") {
                "• ${it.title}\n  下次提醒：${VoiceParser.formatTime(it.nextTriggerMillis)}"
            }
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