package com.example.voiceeventalarm

import android.Manifest
import android.app.AlertDialog
import android.app.DatePickerDialog
import android.app.TimePickerDialog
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
    private var displayedMonthCal: Calendar = Calendar.getInstance().apply {
        set(Calendar.DAY_OF_MONTH, 1)
    }
    private var showAllEventsMode: Boolean = true

    private lateinit var tvCalendarMonthHeader: TextView
    private lateinit var calendarGridContainer: LinearLayout
    private lateinit var tvSelectedDateTitle: TextView
    private lateinit var btnToggleFilter: Button
    private lateinit var listContainer: LinearLayout
    private lateinit var etAiCommand: EditText
    private lateinit var btnAiSend: Button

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
            setPadding(40, 44, 40, 64)
        }

        // 頂部標題列 + Gemini API Key 設定按鈕
        val topBar = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(0, 0, 0, 20)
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

        // Gemini AI 智慧編輯助理區塊
        val aiCard = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            background = GradientDrawable().apply {
                setColor(Color.parseColor("#EEF2FF"))
                cornerRadius = 28f
            }
            setPadding(28, 22, 28, 22)
            val p = LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT).apply {
                bottomMargin = 24
            }
            layoutParams = p
        }

        val inputRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            val p = LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT).apply {
                bottomMargin = 14
            }
            layoutParams = p
        }

        etAiCommand = EditText(this).apply {
            hint = "點右側🎤語音輸入，或直接用鍵盤打字修改..."
            textSize = 12.5f
            minLines = 2
            background = GradientDrawable().apply {
                setColor(Color.WHITE)
                cornerRadius = 20f
            }
            setPadding(22, 16, 22, 16)
            layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f).apply {
                rightMargin = 12
            }
        }

        val btnMic = Button(this).apply {
            text = "🎤\n語音"
            textSize = 12.5f
            setTextColor(Color.WHITE)
            background = GradientDrawable().apply {
                setColor(Color.parseColor("#0EA5E9"))
                cornerRadius = 20f
            }
            setPadding(22, 14, 22, 14)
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
        aiCard.addView(inputRow)
        aiCard.addView(btnAiSend)
        root.addView(aiCard)

        // 自訂視覺化月曆卡片
        val calCard = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            background = GradientDrawable().apply {
                setColor(Color.WHITE)
                cornerRadius = 28f
            }
            setPadding(20, 20, 20, 20)
            val p = LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT).apply {
                bottomMargin = 22
            }
            layoutParams = p
        }

        val calHeaderRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(8, 0, 8, 12)
        }
        val btnPrevMonth = Button(this).apply {
            text = "<"
            textSize = 16f
            setTextColor(Color.parseColor("#374151"))
            setBackgroundColor(Color.TRANSPARENT)
            setOnClickListener {
                displayedMonthCal.add(Calendar.MONTH, -1)
                refreshAllUI()
            }
        }
        tvCalendarMonthHeader = TextView(this).apply {
            textSize = 17f
            setTypeface(null, Typeface.BOLD)
            setTextColor(Color.parseColor("#111827"))
            gravity = Gravity.CENTER
            layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
        }
        val btnNextMonth = Button(this).apply {
            text = ">"
            textSize = 16f
            setTextColor(Color.parseColor("#374151"))
            setBackgroundColor(Color.TRANSPARENT)
            setOnClickListener {
                displayedMonthCal.add(Calendar.MONTH, 1)
                refreshAllUI()
            }
        }
        calHeaderRow.addView(btnPrevMonth)
        calHeaderRow.addView(tvCalendarMonthHeader)
        calHeaderRow.addView(btnNextMonth)
        calCard.addView(calHeaderRow)

        val weekHeaderRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            setPadding(0, 4, 0, 8)
        }
        listOf("日", "一", "二", "三", "四", "五", "六").forEach { dayLabel ->
            weekHeaderRow.addView(TextView(this).apply {
                text = dayLabel
                textSize = 13f
                setTextColor(Color.parseColor("#6B7280"))
                gravity = Gravity.CENTER
                layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
            })
        }
        calCard.addView(weekHeaderRow)

        calendarGridContainer = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
        }
        calCard.addView(calendarGridContainer)
        root.addView(calCard)

        // 手動新增按鈕
        val btnAddManual = Button(this).apply {
            text = "➕ 手動新增 (日曆/時鐘)"
            textSize = 15f
            setTextColor(Color.WHITE)
            background = GradientDrawable().apply {
                setColor(Color.parseColor("#2563EB"))
                cornerRadius = 24f
            }
            setPadding(24, 28, 24, 28)
            val p = LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT).apply {
                bottomMargin = 24
            }
            layoutParams = p
            setOnClickListener { showManualAddDialog(null) }
        }
        root.addView(btnAddManual)

        // 選定日期事件標題與「顯示全部 / 僅看當日」切換鈕
        val listHeaderRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(0, 0, 0, 16)
        }
        tvSelectedDateTitle = TextView(this).apply {
            textSize = 15f
            setTypeface(null, Typeface.BOLD)
            setTextColor(Color.parseColor("#1F2937"))
            layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f).apply {
                rightMargin = 12
            }
        }
        btnToggleFilter = Button(this).apply {
            text = "顯示全部"
            textSize = 12f
            setTextColor(Color.parseColor("#1D4ED8"))
            background = GradientDrawable().apply {
                setColor(Color.parseColor("#DBEAFE"))
                cornerRadius = 16f
            }
            setOnClickListener {
                showAllEventsMode = !showAllEventsMode
                refreshList()
            }
        }
        listHeaderRow.addView(tvSelectedDateTitle)
        listHeaderRow.addView(btnToggleFilter)
        root.addView(listHeaderRow)

        listContainer = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
        }
        root.addView(listContainer)

        mainScroll.addView(root)
        setContentView(mainScroll)
    }

    override fun onResume() {
        super.onResume()
        refreshAllUI()
    }

    private fun refreshAllUI() {
        renderCustomCalendar()
        refreshList()
    }

    private fun renderCustomCalendar() {
        val year = displayedMonthCal.get(Calendar.YEAR)
        val month = displayedMonthCal.get(Calendar.MONTH)
        tvCalendarMonthHeader.text = "${year}年${month + 1}月"

        val allEvents = EventStorage.getAll(this)
        val selectedDateStr = EventStorage.formatDate(selectedDateMillis)

        calendarGridContainer.removeAllViews()

        val firstDayCal = Calendar.getInstance().apply {
            set(year, month, 1, 0, 0, 0)
            set(Calendar.MILLISECOND, 0)
        }
        val firstDayOfWeek = firstDayCal.get(Calendar.DAY_OF_WEEK) - 1
        val maxDaysInMonth = firstDayCal.getActualMaximum(Calendar.DAY_OF_MONTH)

        var currentDay = 1
        for (week in 0 until 6) {
            if (currentDay > maxDaysInMonth) break
            val weekRow = LinearLayout(this).apply {
                orientation = LinearLayout.HORIZONTAL
                setPadding(0, 4, 0, 4)
            }

            for (dow in 0 until 7) {
                val cell = LinearLayout(this).apply {
                    orientation = LinearLayout.VERTICAL
                    gravity = Gravity.CENTER
                    layoutParams = LinearLayout.LayoutParams(0, 128, 1f)
                }

                if ((week == 0 && dow < firstDayOfWeek) || currentDay > maxDaysInMonth) {
                    weekRow.addView(cell)
                    continue
                }

                val dayNum = currentDay++
                val cellDateStr = String.format(Locale.getDefault(), "%04d-%02d-%02d", year, month + 1, dayNum)
                val dayStart = EventStorage.parseDateStart(cellDateStr)
                val dayEnd = EventStorage.parseDateEnd(cellDateStr)

                val eventCount = allEvents.count { it.startDateMillis <= dayEnd && it.endDateMillis >= dayStart }
                val isSelected = (cellDateStr == selectedDateStr)

                val tvDay = TextView(this).apply {
                    text = dayNum.toString()
                    textSize = 14f
                    gravity = Gravity.CENTER
                    layoutParams = LinearLayout.LayoutParams(76, 76)
                    if (isSelected) {
                        setTextColor(Color.WHITE)
                        setTypeface(null, Typeface.BOLD)
                        background = GradientDrawable().apply {
                            shape = GradientDrawable.OVAL
                            setColor(Color.parseColor("#575366"))
                        }
                    } else {
                        setTextColor(Color.parseColor("#1F2937"))
                    }
                }
                cell.addView(tvDay)

                val dotsRow = LinearLayout(this).apply {
                    orientation = LinearLayout.HORIZONTAL
                    gravity = Gravity.CENTER
                    layoutParams = LinearLayout.LayoutParams(LinearLayout.LayoutParams.WRAP_CONTENT, 24)
                }

                val dotColors = when {
                    eventCount == 1 -> listOf("#EF4444")
                    eventCount == 2 -> listOf("#EF4444", "#F59E0B")
                    eventCount >= 3 -> listOf("#EF4444", "#F59E0B", "#3B82F6")
                    else -> emptyList()
                }

                dotColors.forEach { hexColor ->
                    val dot = android.view.View(this).apply {
                        background = GradientDrawable().apply {
                            shape = GradientDrawable.OVAL
                            setColor(Color.parseColor(hexColor))
                        }
                        layoutParams = LinearLayout.LayoutParams(13, 13).apply {
                            setMargins(3, 4, 3, 0)
                        }
                    }
                    dotsRow.addView(dot)
                }
                cell.addView(dotsRow)

                cell.setOnClickListener {
                    selectedDateMillis = dayStart + 12 * 3600_000L
                    showAllEventsMode = false
                    refreshAllUI()
                }

                weekRow.addView(cell)
            }
            calendarGridContainer.addView(weekRow)
        }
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
            Toast.makeText(this, "無法啟動語音辨識，請確認手機已安裝 Google 語音服務", Toast.LENGTH_LONG).show()
        }
    }

    private fun refreshList() {
        val dateStr = EventStorage.formatDate(selectedDateMillis)
        val dayStart = EventStorage.parseDateStart(dateStr)
        val dayEnd = EventStorage.parseDateEnd(dateStr)

        val allEvents = EventStorage.getAll(this).sortedBy { it.nextTriggerMillis }
        val displayEvents = if (showAllEventsMode) {
            allEvents
        } else {
            allEvents.filter { it.startDateMillis <= dayEnd && it.endDateMillis >= dayStart }
        }

        if (showAllEventsMode) {
            tvSelectedDateTitle.text = "📋 全部排程 (${allEvents.size} 筆)"
            btnToggleFilter.text = "只看 $dateStr"
        } else {
            tvSelectedDateTitle.text = "📌 $dateStr (${displayEvents.size}/${allEvents.size} 筆)"
            btnToggleFilter.text = "顯示全部 (${allEvents.size})"
        }

        listContainer.removeAllViews()

        if (displayEvents.isEmpty()) {
            val emptyMsg = if (allEvents.isNotEmpty() && !showAllEventsMode) {
                "$dateStr 沒有事件，其他日期共有 ${allEvents.size} 筆排程（點右側「顯示全部」查看）。"
            } else {
                "目前沒有任何排程事件，請用上方輸入框或「➕ 手動新增」建立。"
            }
            listContainer.addView(TextView(this).apply {
                text = emptyMsg
                textSize = 14f
                setTextColor(Color.GRAY)
                setPadding(8, 16, 8, 32)
            })
            return
        }

        displayEvents.forEach { item ->
            val card = LinearLayout(this).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
                background = GradientDrawable().apply {
                    setColor(Color.WHITE)
                    cornerRadius = 24f
                }
                setPadding(32, 26, 24, 26)
                val p = LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT).apply {
                    bottomMargin = 20
                }
                layoutParams = p
            }

            val info = LinearLayout(this).apply {
                orientation = LinearLayout.VERTICAL
                layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f).apply {
                    rightMargin = 16
                }
            }
            val tvTitle = TextView(this).apply {
                text = item.title
                textSize = 17f
                setTypeface(null, Typeface.BOLD)
                setTextColor(Color.parseColor("#111827"))
            }
            val startStr = EventStorage.formatDate(item.startDateMillis)
            val endStr = EventStorage.formatDate(item.endDateMillis)
            val modeText = if (startStr == endStr) "單日 ($startStr)" else "每天重複 ($startStr ~ $endStr)"
            val tvDetail = TextView(this).apply {
                text = "日期：$modeText\n時段：${item.dailyTimes.joinToString(", ")}\n下次響鈴：${EventStorage.formatDateTime(item.nextTriggerMillis)}"
                textSize = 13f
                setTextColor(Color.parseColor("#4B5563"))
                setPadding(0, 8, 0, 0)
            }

            // 右側操作按鈕列：上下排列「修改」與「刪除」
            val btnCol = LinearLayout(this).apply {
                orientation = LinearLayout.VERTICAL
                gravity = Gravity.CENTER_HORIZONTAL
            }

            val btnEdit = Button(this).apply {
                text = "修改"
                textSize = 12f
                setTextColor(Color.parseColor("#1D4ED8"))
                background = GradientDrawable().apply {
                    setColor(Color.parseColor("#DBEAFE"))
                    cornerRadius = 16f
                }
                minHeight = 0
                minimumHeight = 0
                setPadding(28, 18, 28, 18)
                val p = LinearLayout.LayoutParams(LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT).apply {
                    bottomMargin = 12
                }
                layoutParams = p
                setOnClickListener {
                    showManualAddDialog(item)
                }
            }

            val btnDel = Button(this).apply {
                text = "刪除"
                textSize = 12f
                setTextColor(Color.parseColor("#DC2626"))
                background = GradientDrawable().apply {
                    setColor(Color.parseColor("#FEE2E2"))
                    cornerRadius = 16f
                }
                minHeight = 0
                minimumHeight = 0
                setPadding(28, 18, 28, 18)
                setOnClickListener {
                    EventStorage.removeById(this@MainActivity, item.id)
                    refreshAllUI()
                }
            }

            btnCol.addView(btnEdit)
            btnCol.addView(btnDel)

            info.addView(tvTitle)
            info.addView(tvDetail)
            card.addView(info)
            card.addView(btnCol)
            listContainer.addView(card)
        }
    }

    // 同時支援「新增」與「修改」事件（傳入 existingItem 即為修改模式）
    private fun showManualAddDialog(existingItem: EventItem? = null) {
        val isEdit = existingItem != null
        val scroll = ScrollView(this)
        val box = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(48, 28, 48, 20)
        }
        scroll.addView(box)

        val etTitle = EditText(this).apply {
            hint = "輸入事件內容"
            textSize = 16f
            if (isEdit) setText(existingItem!!.title)
        }

        val startCal = Calendar.getInstance().apply {
            timeInMillis = existingItem?.startDateMillis ?: selectedDateMillis
        }
        val endCal = Calendar.getInstance().apply {
            timeInMillis = existingItem?.endDateMillis ?: selectedDateMillis
        }
        val selectedTimes = existingItem?.dailyTimes?.toMutableList() ?: mutableListOf()

        fun formatCal(c: Calendar): String = String.format(
            Locale.getDefault(), "%04d-%02d-%02d",
            c.get(Calendar.YEAR), c.get(Calendar.MONTH) + 1, c.get(Calendar.DAY_OF_MONTH)
        )

        val btnDateRange = Button(this).apply {
            textSize = 14f
            setTextColor(Color.parseColor("#1E3A8A"))
            background = GradientDrawable().apply {
                setColor(Color.parseColor("#EFF6FF"))
                cornerRadius = 18f
            }
            setPadding(24, 24, 24, 24)
        }

        fun updateDateButtonText() {
            val s = formatCal(startCal)
            val e = formatCal(endCal)
            btnDateRange.text = if (s == e) {
                "📅 $s (預設單日，點擊可改起訖)"
            } else {
                "📅 $s ~ $e (每天重複)"
            }
        }
        updateDateButtonText()

        btnDateRange.setOnClickListener {
            val startPicker = DatePickerDialog(
                this,
                { _, y, m, d ->
                    startCal.set(y, m, d)
                    endCal.set(y, m, d)
                    updateDateButtonText()

                    AlertDialog.Builder(this)
                        .setTitle("起始日期已設為 ${formatCal(startCal)}")
                        .setMessage("結束日期目前預設為同一天（單日提醒）。\n若需要連續多天重複提醒，請點「選擇結束日期」。")
                        .setPositiveButton("單日即可 (同日)", null)
                        .setNegativeButton("選擇結束日期") { _, _ ->
                            val endPicker = DatePickerDialog(
                                this,
                                { _, ey, em, ed ->
                                    endCal.set(ey, em, ed)
                                    if (endCal.timeInMillis < startCal.timeInMillis) {
                                        endCal.timeInMillis = startCal.timeInMillis
                                        Toast.makeText(this, "結束日期不可早於起始日期，已自動設為同日", Toast.LENGTH_SHORT).show()
                                    }
                                    updateDateButtonText()
                                },
                                endCal.get(Calendar.YEAR), endCal.get(Calendar.MONTH), endCal.get(Calendar.DAY_OF_MONTH)
                            )
                            endPicker.setTitle("選擇結束日期")
                            endPicker.datePicker.minDate = startCal.timeInMillis
                            endPicker.show()
                        }
                        .show()
                },
                startCal.get(Calendar.YEAR), startCal.get(Calendar.MONTH), startCal.get(Calendar.DAY_OF_MONTH)
            )
            startPicker.setTitle("選擇起始日期")
            startPicker.show()
        }

        val timesListLayout = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            val p = LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT).apply {
                topMargin = 10; bottomMargin = 10
            }
            layoutParams = p
        }

        fun renderTimeChips() {
            timesListLayout.removeAllViews()
            if (selectedTimes.isEmpty()) {
                timesListLayout.addView(TextView(this).apply {
                    text = "尚未加入提醒時間，請點擊下方按鈕開啟時鐘選擇"
                    textSize = 13f
                    setTextColor(Color.GRAY)
                })
                return
            }
            selectedTimes.sorted().forEach { timeStr ->
                val row = LinearLayout(this).apply {
                    orientation = LinearLayout.HORIZONTAL
                    gravity = Gravity.CENTER_VERTICAL
                    background = GradientDrawable().apply {
                        setColor(Color.parseColor("#F3F4F6"))
                        cornerRadius = 16f
                    }
                    setPadding(24, 12, 16, 12)
                    val p = LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT).apply {
                        bottomMargin = 8
                    }
                    layoutParams = p
                }
                val tv = TextView(this).apply {
                    text = "⏰ $timeStr 提醒"
                    textSize = 15f
                    setTextColor(Color.parseColor("#111827"))
                    layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
                }
                val btnRemove = Button(this).apply {
                    text = "移除"
                    textSize = 12f
                    setTextColor(Color.parseColor("#DC2626"))
                    setBackgroundColor(Color.TRANSPARENT)
                    setOnClickListener {
                        selectedTimes.remove(timeStr)
                        renderTimeChips()
                    }
                }
                row.addView(tv)
                row.addView(btnRemove)
                timesListLayout.addView(row)
            }
        }
        renderTimeChips()

        val btnPickClock = Button(this).apply {
            text = "⏰ 點擊開啟時鐘加入「時 : 分」"
            textSize = 14f
            setTextColor(Color.WHITE)
            background = GradientDrawable().apply {
                setColor(Color.parseColor("#0D9488"))
                cornerRadius = 18f
            }
            setPadding(24, 22, 24, 22)
            setOnClickListener {
                val nowCal = Calendar.getInstance()
                TimePickerDialog(
                    this@MainActivity,
                    { _, hourOfDay, minute ->
                        val formatted = String.format(Locale.getDefault(), "%02d:%02d", hourOfDay, minute)
                        if (!selectedTimes.contains(formatted)) {
                            selectedTimes.add(formatted)
                            renderTimeChips()
                        }
                    },
                    nowCal.get(Calendar.HOUR_OF_DAY),
                    nowCal.get(Calendar.MINUTE),
                    true
                ).show()
            }
        }

        box.addView(TextView(this).apply { text = "1. 事件說明："; setTypeface(null, Typeface.BOLD) })
        box.addView(etTitle)
        box.addView(TextView(this).apply { text = "2. 選擇日期："; setTypeface(null, Typeface.BOLD); setPadding(0, 18, 0, 10) })
        box.addView(btnDateRange)
        box.addView(TextView(this).apply { text = "3. 選擇提醒時間 (可選多個時段)："; setTypeface(null, Typeface.BOLD); setPadding(0, 18, 0, 6) })
        box.addView(timesListLayout)
        box.addView(btnPickClock)

        val dialog = AlertDialog.Builder(this)
            .setTitle(if (isEdit) "修改行事曆提醒" else "新增行事曆提醒")
            .setView(scroll)
            .setPositiveButton("儲存", null)
            .setNegativeButton("取消", null)
            .create()

        dialog.setOnShowListener {
            dialog.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener {
                val title = etTitle.text.toString().trim().ifEmpty { "未命名事件" }
                if (selectedTimes.isEmpty()) {
                    Toast.makeText(this, "請先點擊綠色「⏰ 開啟時鐘」加入至少一個時間！", Toast.LENGTH_LONG).show()
                    return@setOnClickListener
                }
                val startStr = formatCal(startCal)
                val endStr = formatCal(endCal)
                val startMs = EventStorage.parseDateStart(startStr)
                val endMs = EventStorage.parseDateEnd(endStr)
                val nextTrigger = EventStorage.computeNextTrigger(startMs, endMs, selectedTimes, System.currentTimeMillis())

                if (nextTrigger <= 0L) {
                    Toast.makeText(this, "選擇的日期與時間都已經過期了，請選未來的時間！", Toast.LENGTH_LONG).show()
                } else {
                    val item = if (isEdit) {
                        EventItem(
                            id = existingItem!!.id, // 保留原本 ID 進行覆蓋更新
                            title = title,
                            startDateMillis = startMs,
                            endDateMillis = endMs,
                            dailyTimes = selectedTimes.sorted(),
                            nextTriggerMillis = nextTrigger
                        )
                    } else {
                        EventItem(
                            title = title,
                            startDateMillis = startMs,
                            endDateMillis = endMs,
                            dailyTimes = selectedTimes.sorted(),
                            nextTriggerMillis = nextTrigger
                        )
                    }
                    EventStorage.addOrUpdate(this, item)
                    selectedDateMillis = startMs
                    displayedMonthCal.timeInMillis = startMs
                    displayedMonthCal.set(Calendar.DAY_OF_MONTH, 1)
                    showAllEventsMode = true
                    refreshAllUI()
                    val actionMsg = if (isEdit) "✅ 已修改！下次提醒：" else "✅ 已建立！下次提醒："
                    Toast.makeText(this, "$actionMsg${EventStorage.formatDateTime(nextTrigger)}", Toast.LENGTH_LONG).show()
                    dialog.dismiss()
                }
            }
        }
        dialog.show()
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
            你是行事曆事件編輯助手。今天日期是 $todayStr (目前年份為 ${todayStr.substring(0, 4)})。
            使用者目前的所有事件清單 JSON 如下：
            ${Gson().toJson(currentEvents)}

            請根據使用者的自然語言指令，回傳更新後的完整事件清單 JSON 陣列（只回傳純 JSON 陣列，不要任何 markdown 標記或解釋文字）。
            每個物件格式必須嚴格包含：
            - "id": 若是修改現有事件請保留原 id，若是新增事件請產生新的 UUID 字串
            - "title": 事件標題字串
            - "startDate": "yyyy-MM-dd" (若未指定年份，請使用目前年份 ${todayStr.substring(0, 4)}，若該月日已過則順延至明年)
            - "endDate": "yyyy-MM-dd" (若為單日事件則與 startDate 相同)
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
                var expiredCount = 0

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
                    } else {
                        expiredCount++
                    }
                }

                EventStorage.saveAll(this, updatedList)

                runOnUiThread {
                    btnAiSend.isEnabled = true
                    btnAiSend.text = "🪄 送出給 Gemini 執行"
                    etAiCommand.setText("")

                    val nearest = updatedList.minByOrNull { it.nextTriggerMillis }
                    if (nearest != null) {
                        selectedDateMillis = nearest.startDateMillis
                        displayedMonthCal.timeInMillis = nearest.startDateMillis
                        displayedMonthCal.set(Calendar.DAY_OF_MONTH, 1)
                    }
                    showAllEventsMode = true
                    refreshAllUI()

                    val msg = if (expiredCount > 0) {
                        "✨ 已更新 ${updatedList.size} 筆（另有 $expiredCount 筆因時間已過期未排入）"
                    } else {
                        "✨ Gemini 已完成更新！(目前共 ${updatedList.size} 筆排程事件)"
                    }
                    Toast.makeText(this, msg, Toast.LENGTH_LONG).show()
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
