package com.example.voiceeventalarm

import android.Manifest
import android.app.AlertDialog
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
import com.google.gson.Gson
import org.json.JSONArray
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL
import java.util.*
import kotlin.concurrent.thread

class MainActivity : AppCompatActivity() {

    private var selectedDateMillis: Long = System.currentTimeMillis()
    private lateinit var tvSelectedDateTitle: TextView
    private lateinit var listContainer: LinearLayout
    private lateinit var etAiCommand: EditText
    private lateinit var btnAiSend: Button

    // 接收語音辨識文字，直接填入 Gemini 指令輸入框（可再用手機鍵盤修改）
    private val speechLauncher = registerForActivityResult(ActivityResultContracts.StartActivityForResult()) { res ->
        if (res.resultCode == RESULT_OK) {
            val spoken = res.data?.getStringArrayListExtra(RecognizerIntent.EXTRA_RESULTS)?.firstOrNull()
            if (!spoken.isNullOrBlank()) {
                val current = etAiCommand.text.toString()
                val updated = if (current.isBlank()) spoken else "$current $spoken"
                etAiCommand.setText(updated)
                etAiCommand.setSelection(updated.length)
                etAiCommand.requestFocus()
            }
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        requestAllPermissions()

        val mainScroll = ScrollView(this).apply {
            setBackgroundColor(Color.parseColor("#F5F7FA"))
        }

        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(40, 48, 40, 64)
        }

        // 頂部標題列 + Gemini API Key 設定按鈕
        val topBar = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(0, 0, 0, 24)
        }
        val titleView = TextView(this).apply {
            text = "📅 AI 行事曆鬧鐘"
            textSize = 21f
            setTypeface(null, Typeface.BOLD)
            setTextColor(Color.parseColor("#111827"))
            layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
        }
        val btnApiKey = Button(this).apply {
            text = "🔑 Gemini Key"
            textSize = 12f
            setTextColor(Color.parseColor("#4B5563"))
            background = GradientDrawable().apply {
                setColor(Color.parseColor("#E5E7EB"))
                cornerRadius = 20f
            }
            setOnClickListener { showApiKeyDialog() }
        }
        topBar.addView(titleView)
        topBar.addView(btnApiKey)
        root.addView(topBar)

        // Gemini AI 智慧編輯助理區塊（支援語音轉文字 + 手動鍵盤編輯）
        val aiCard = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            background = GradientDrawable().apply {
                setColor(Color.parseColor("#EEF2FF"))
                cornerRadius = 28f
            }
            setPadding(32, 28, 32, 28)
            val p = LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT).apply {
                bottomMargin = 28
            }
            layoutParams = p
        }
        val tvAiHint = TextView(this).apply {
            text = "✨ 語音或打字讓 Gemini 新增、修改或刪除事件："
            textSize = 14f
            setTypeface(null, Typeface.BOLD)
            setTextColor(Color.parseColor("#3730A3"))
        }

        // 輸入框 + 麥克風按鈕橫向並排
        val inputRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            val p = LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT).apply {
                topMargin = 16; bottomMargin = 16
            }
            layoutParams = p
        }

        etAiCommand = EditText(this).apply {
            hint = "可點右側🎤語音輸入，或直接打字修改..."
            textSize = 14f
            minLines = 2
            background = GradientDrawable().apply {
                setColor(Color.WHITE)
                cornerRadius = 20f
            }
            setPadding(24, 20, 24, 20)
            layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f).apply {
                rightMargin = 12
            }
        }

        val btnMic = Button(this).apply {
            text = "🎤\n語音"
            textSize = 13f
            setTextColor(Color.WHITE)
            background = GradientDrawable().apply {
                setColor(Color.parseColor("#0EA5E9"))
                cornerRadius = 20f
            }
            setPadding(24, 16, 24, 16)
            setOnClickListener { startVoiceToEditText() }
        }

        inputRow.addView(etAiCommand)
        inputRow.addView(btnMic)

        btnAiSend = Button(this).apply {
            text = "🪄 送出給 Gemini 執行"
            textSize = 15f
            setTextColor(Color.WHITE)
            background = GradientDrawable().apply {
                setColor(Color.parseColor("#4F46E5"))
                cornerRadius = 20f
            }
            setOnClickListener {
                val cmd = etAiCommand.text.toString().trim()
                if (cmd.isNotEmpty()) executeGeminiEdit(cmd)
            }
        }
        aiCard.addView(tvAiHint)
        aiCard.addView(inputRow)
        aiCard.addView(btnAiSend)
        root.addView(aiCard)

        // 視覺化月曆卡片
        val calCard = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            background = GradientDrawable().apply {
                setColor(Color.WHITE)
                cornerRadius = 28f
            }
            setPadding(16, 16, 16, 16)
            val p = LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT).apply {
                bottomMargin = 24
            }
            layoutParams = p
        }
        val calendarView = CalendarView(this).apply {
            setOnDateChangeListener { _, year, month, dayOfMonth ->
                val c = Calendar.getInstance().apply {
                    set(year, month, dayOfMonth, 12, 0, 0)
                }
                selectedDateMillis = c.timeInMillis
                refreshList()
            }
        }
        calCard.addView(calendarView)
        root.addView(calCard)

        // 手動新增事件按鈕 + 10秒測試按鈕
        val actionRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            val p = LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT).apply {
                bottomMargin = 28
            }
            layoutParams = p
        }
        val btnAddManual = Button(this).apply {
            text = "➕ 手動新增事件"
            textSize = 15f
            setTextColor(Color.WHITE)
            background = GradientDrawable().apply {
                setColor(Color.parseColor("#2563EB"))
                cornerRadius = 24f
            }
            layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1.3f).apply {
                rightMargin = 12
            }
            setOnClickListener { showManualAddDialog() }
        }
        val btnTest10s = Button(this).apply {
            text = "⏱️ 10秒測試"
            textSize = 14f
            setTextColor(Color.parseColor("#2563EB"))
            background = GradientDrawable().apply {
                setColor(Color.parseColor("#DBEAFE"))
                cornerRadius = 24f
            }
            layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 0.7f)
            setOnClickListener {
                val now = System.currentTimeMillis()
                val item = EventItem(
                    title = "測試事件提醒 (10秒後觸發)",
                    startDateMillis = now,
                    endDateMillis = now + 86400_000,
                    dailyTimes = listOf("00:00"),
                    nextTriggerMillis = now + 10_000
                )
                EventStorage.addOrUpdate(this@MainActivity, item)
                refreshList()
                Toast.makeText(this@MainActivity, "請切靜音並鎖屏，10秒後測試！", Toast.LENGTH_SHORT).show()
            }
        }
        actionRow.addView(btnAddManual)
        actionRow.addView(btnTest10s)
        root.addView(actionRow)

        // 選定日期事件標題與清單
        tvSelectedDateTitle = TextView(this).apply {
            textSize = 18f
            setTypeface(null, Typeface.BOLD)
            setTextColor(Color.parseColor("#1F2937"))
            setPadding(0, 0, 0, 16)
        }
        root.addView(tvSelectedDateTitle)

        listContainer = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
        }
        root.addView(listContainer)

        mainScroll.addView(root)
        setContentView(mainScroll)
    }

    override fun onResume() {
        super.onResume()
        refreshList()
    }

    private fun startVoiceToEditText() {
        val intent = Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH).apply {
            putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
            putExtra(RecognizerIntent.EXTRA_LANGUAGE, "zh-TW")
            putExtra(RecognizerIntent.EXTRA_PROMPT, "請說出要給 Gemini 的排程或修改指令...")
        }
        try {
            speechLauncher.launch(intent)
        } catch (e: Exception) {
            Toast.makeText(this, "找不到語音輸入服務，請直接使用鍵盤輸入或點擊鍵盤上的麥克風", Toast.LENGTH_LONG).show()
        }
    }

    private fun refreshList() {
        val dateStr = EventStorage.formatDate(selectedDateMillis)
        val dayStart = EventStorage.parseDateStart(dateStr)
        val dayEnd = EventStorage.parseDateEnd(dateStr)

        val allEvents = EventStorage.getAll(this)
        val dayEvents = allEvents.filter { it.startDateMillis <= dayEnd && it.endDateMillis >= dayStart }
            .sortedBy { it.nextTriggerMillis }

        tvSelectedDateTitle.text = "📌 $dateStr 的提醒事件 (${dayEvents.size} 筆) / 全部共 ${allEvents.size} 筆"
        listContainer.removeAllViews()

        if (dayEvents.isEmpty()) {
            listContainer.addView(TextView(this).apply {
                text = "這一天沒有安排事件，可點擊上方「➕ 手動新增事件」或用 Gemini 建立。"
                textSize = 14f
                setTextColor(Color.GRAY)
                setPadding(8, 16, 8, 32)
            })
            return
        }

        dayEvents.forEach { item ->
            val card = LinearLayout(this).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
                background = GradientDrawable().apply {
                    setColor(Color.WHITE)
                    cornerRadius = 24f
                }
                setPadding(32, 28, 24, 28)
                val p = LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT).apply {
                    bottomMargin = 20
                }
                layoutParams = p
            }

            val info = LinearLayout(this).apply {
                orientation = LinearLayout.VERTICAL
                layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
            }
            val tvTitle = TextView(this).apply {
                text = item.title
                textSize = 17f
                setTypeface(null, Typeface.BOLD)
                setTextColor(Color.parseColor("#111827"))
            }
            val rangeText = "${EventStorage.formatDate(item.startDateMillis)} ~ ${EventStorage.formatDate(item.endDateMillis)}"
            val tvDetail = TextView(this).apply {
                text = "區間：$rangeText\n每日時段：${item.dailyTimes.joinToString(", ")}\n下次響鈴：${EventStorage.formatDateTime(item.nextTriggerMillis)}"
                textSize = 13f
                setTextColor(Color.parseColor("#4B5563"))
                setPadding(0, 8, 0, 0)
            }

            val btnDel = Button(this).apply {
                text = "刪除"
                textSize = 12f
                setTextColor(Color.parseColor("#DC2626"))
                background = GradientDrawable().apply {
                    setColor(Color.parseColor("#FEE2E2"))
                    cornerRadius = 16f
                }
                setOnClickListener {
                    EventStorage.removeById(this@MainActivity, item.id)
                    refreshList()
                }
            }

            info.addView(tvTitle)
            info.addView(tvDetail)
            card.addView(info)
            card.addView(btnDel)
            listContainer.addView(card)
        }
    }

    private fun showManualAddDialog() {
        val defaultDate = EventStorage.formatDate(selectedDateMillis)
        val box = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(48, 32, 48, 16)
        }

        val etTitle = EditText(this).apply { hint = "事件說明（例如：吃藥、開會）" }
        val etStart = EditText(this).apply { setText(defaultDate); hint = "開始日期 (yyyy-MM-dd)" }
        val etEnd = EditText(this).apply { setText(defaultDate); hint = "結束日期 (yyyy-MM-dd)" }
        val etTimes = EditText(this).apply {
            setText("12:00, 13:00, 19:00")
            hint = "每日提醒時間，多時段用逗號分隔 (例 12:00, 13:00, 19:00)"
        }

        box.addView(TextView(this).apply { text = "事件內容：" })
        box.addView(etTitle)
        box.addView(TextView(this).apply { text = "開始日期 (年-月-日)："; setPadding(0, 16, 0, 0) })
        box.addView(etStart)
        box.addView(TextView(this).apply { text = "結束日期 (年-月-日)："; setPadding(0, 16, 0, 0) })
        box.addView(etEnd)
        box.addView(TextView(this).apply { text = "每日重複提醒時間 (24小時制，逗號分隔)："; setPadding(0, 16, 0, 0) })
        box.addView(etTimes)

        AlertDialog.Builder(this)
            .setTitle("新增行事曆提醒")
            .setView(box)
            .setPositiveButton("儲存") { _, _ ->
                val title = etTitle.text.toString().trim().ifEmpty { "未命名事件" }
                val startMs = EventStorage.parseDateStart(etStart.text.toString().trim())
                val endMs = EventStorage.parseDateEnd(etEnd.text.toString().trim())
                val times = etTimes.text.toString().split(",", "，", " ").map { it.trim() }.filter { it.contains(":") }

                val nextTrigger = EventStorage.computeNextTrigger(startMs, endMs, times, System.currentTimeMillis())
                if (nextTrigger <= 0L) {
                    Toast.makeText(this, "設定的日期或時間都已經過期了！", Toast.LENGTH_LONG).show()
                } else {
                    val item = EventItem(
                        title = title,
                        startDateMillis = startMs,
                        endDateMillis = endMs,
                        dailyTimes = times,
                        nextTriggerMillis = nextTrigger
                    )
                    EventStorage.addOrUpdate(this, item)
                    refreshList()
                    Toast.makeText(this, "已建立！下次提醒：${EventStorage.formatDateTime(nextTrigger)}", Toast.LENGTH_LONG).show()
                }
            }
            .setNegativeButton("取消", null)
            .show()
    }

    private fun showApiKeyDialog() {
        val etKey = EditText(this).apply {
            setText(EventStorage.getApiKey(this@MainActivity))
            hint = "貼上 Google AI Studio API Key (AQ.Ab...)"
        }
        AlertDialog.Builder(this)
            .setTitle("設定 Gemini API Key")
            .setMessage("設定後即可讓 Gemini 直接幫你新增、修改或刪除行事曆事件。")
            .setView(etKey)
            .setPositiveButton("儲存") { _, _ ->
                EventStorage.saveApiKey(this, etKey.text.toString())
                Toast.makeText(this, "Gemini API Key 已儲存", Toast.LENGTH_SHORT).show()
            }
            .setNegativeButton("取消", null)
            .show()
    }

    private fun executeGeminiEdit(userPrompt: String) {
        val apiKey = EventStorage.getApiKey(this)
        if (apiKey.isBlank()) {
            Toast.makeText(this, "請先點擊右上角「🔑 Gemini Key」設定 API Key", Toast.LENGTH_LONG).show()
            showApiKeyDialog()
            return
        }

        btnAiSend.isEnabled = false
        btnAiSend.text = "⏳ Gemini 處理中..."

        val currentEvents = EventStorage.getAll(this).map {
            mapOf(
                "id" to it.id,
                "title" to it.title,
                "startDate" to EventStorage.formatDate(it.startDateMillis),
                "endDate" to EventStorage.formatDate(it.endDateMillis),
                "dailyTimes" to it.dailyTimes
            )
        }
        val todayStr = EventStorage.formatDate(System.currentTimeMillis())

        val systemInstruction = """
            你是行事曆事件編輯助手。今天日期是 $todayStr。
            使用者目前的所有事件清單 JSON 如下：
            ${Gson().toJson(currentEvents)}

            請根據使用者的自然語言指令，回傳更新後的完整事件清單 JSON 陣列（只回傳純 JSON 陣列，不要任何 markdown 標記或解釋文字）。
            每個物件格式必須嚴格包含：
            - "id": 若是修改現有事件請保留原 id，若是新增事件請產生新的 UUID 字串
            - "title": 事件標題字串
            - "startDate": "yyyy-MM-dd"
            - "endDate": "yyyy-MM-dd"
            - "dailyTimes": 字串陣列，24小時制 "HH:mm"，例如 ["12:00", "13:00", "19:00"]
            若使用者要求刪除某事件，請直接從回傳陣列中移除該事件。
        """.trimIndent()

        thread {
            try {
                val url = URL("https://generativelanguage.googleapis.com/v1beta/models/gemini-3.5-flash-lite:generateContent?key=$apiKey")
                val conn = (url.openConnection() as HttpURLConnection).apply {
                    requestMethod = "POST"
                    setRequestProperty("Content-Type", "application/json; charset=UTF-8")
                    doOutput = true
                }

                val payload = JSONObject().apply {
                    put("contents", JSONArray().put(JSONObject().apply {
                        put("parts", JSONArray().put(JSONObject().put("text", "$systemInstruction\n\n使用者指令：$userPrompt")))
                    }))
                    put("generationConfig", JSONObject().apply {
                        put("responseMimeType", "application/json")
                    })
                }

                conn.outputStream.use { it.write(payload.toString().toByteArray(Charsets.UTF_8)) }

                val responseText = if (conn.responseCode in 200..299) {
                    conn.inputStream.bufferedReader().readText()
                } else {
                    throw Exception("HTTP ${conn.responseCode}: ${conn.errorStream?.bufferedReader()?.readText()}")
                }

                val jsonRes = JSONObject(responseText)
                val rawArrayText = jsonRes.getJSONArray("candidates")
                    .getJSONObject(0)
                    .getJSONObject("content")
                    .getJSONArray("parts")
                    .getJSONObject(0)
                    .getString("text")
                    .trim()

                val arr = JSONArray(rawArrayText)
                val updatedList = mutableListOf<EventItem>()
                val now = System.currentTimeMillis()

                for (i in 0 until arr.length()) {
                    val obj = arr.getJSONObject(i)
                    val id = obj.optString("id").ifBlank { UUID.randomUUID().toString() }
                    val title = obj.getString("title")
                    val startMs = EventStorage.parseDateStart(obj.getString("startDate"))
                    val endMs = EventStorage.parseDateEnd(obj.getString("endDate"))
                    val timesArr = obj.getJSONArray("dailyTimes")
                    val times = (0 until timesArr.length()).map { timesArr.getString(it) }

                    val nextTrigger = EventStorage.computeNextTrigger(startMs, endMs, times, now)
                    if (nextTrigger > 0L) {
                        updatedList.add(EventItem(id, title, startMs, endMs, times, nextTrigger))
                    }
                }

                EventStorage.saveAll(this, updatedList)

                runOnUiThread {
                    btnAiSend.isEnabled = true
                    btnAiSend.text = "🪄 送出給 Gemini 執行"
                    etAiCommand.setText("")
                    refreshList()
                    Toast.makeText(this, "✨ Gemini 已完成更新！(目前共 ${updatedList.size} 筆有效事件)", Toast.LENGTH_LONG).show()
                }
            } catch (e: Exception) {
                runOnUiThread {
                    btnAiSend.isEnabled = true
                    btnAiSend.text = "🪄 送出給 Gemini 執行"
                    Toast.makeText(this, "執行失敗：${e.message}", Toast.LENGTH_LONG).show()
                }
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
