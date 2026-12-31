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
import android.view.Gravity
import android.widget.*
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AppCompatActivity
import androidx.core.content.ContextCompat
import org.json.JSONArray
import org.json.JSONObject
import java.util.*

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

    // 匯出事件備份檔 (.json)
    private val exportLauncher = registerForActivityResult(ActivityResultContracts.StartActivityForResult()) { res ->
        if (res.resultCode == RESULT_OK) {
            val uri = res.data?.data ?: return@registerForActivityResult
            try {
                val allEvents = EventStorage.getAll(this)
                val arr = JSONArray()
                allEvents.forEach { item ->
                    val obj = JSONObject().apply {
                        put("id", item.id)
                        put("title", item.title)
                        put("startDate", EventStorage.formatDate(item.startDateMillis))
                        put("endDate", EventStorage.formatDate(item.endDateMillis))
                        put("dailyTimes", JSONArray(item.dailyTimes))
                    }
                    arr.put(obj)
                }
                contentResolver.openOutputStream(uri)?.use { out ->
                    out.write(arr.toString(2).toByteArray(Charsets.UTF_8))
                }
                Toast.makeText(this, "✅ 已成功匯出 ${allEvents.size} 筆事件備份！", Toast.LENGTH_LONG).show()
            } catch (e: Exception) {
                Toast.makeText(this, "匯出失敗：${e.message}", Toast.LENGTH_LONG).show()
            }
        }
    }

    // 匯入事件備份檔 (.json)
    private val importLauncher = registerForActivityResult(ActivityResultContracts.StartActivityForResult()) { res ->
        if (res.resultCode == RESULT_OK) {
            val uri = res.data?.data ?: return@registerForActivityResult
            try {
                val rawText = contentResolver.openInputStream(uri)?.bufferedReader(Charsets.UTF_8)?.use { it.readText() }
                    ?: throw Exception("無法讀取檔案內容")
                val arr = JSONArray(rawText.trim())
                val importedList = mutableListOf<EventItem>()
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
                        importedList.add(EventItem(id, title, startMs, endMs, times, nextTrigger))
                    } else {
                        expiredCount++
                    }
                }

                // 與現有事件合併（同 ID 會更新，不會重複）
                val existing = EventStorage.getAll(this).associateBy { it.id }.toMutableMap()
                importedList.forEach { existing[it.id] = it }
                EventStorage.saveAll(this, existing.values.toList())

                val nearest = importedList.minByOrNull { it.nextTriggerMillis }
                if (nearest != null) {
                    selectedDateMillis = nearest.startDateMillis
                    displayedMonthCal.timeInMillis = nearest.startDateMillis
                    displayedMonthCal.set(Calendar.DAY_OF_MONTH, 1)
                }
                showAllEventsMode = true
                refreshAllUI()

                val msg = if (expiredCount > 0) {
                    "✅ 已還原 ${importedList.size} 筆事件（略過 $expiredCount 筆已過期）"
                } else {
                    "✅ 已成功還原 ${importedList.size} 筆事件！"
                }
                Toast.makeText(this, msg, Toast.LENGTH_LONG).show()
            } catch (e: Exception) {
                Toast.makeText(this, "匯入失敗（請確認選擇的是正確的備份檔）：${e.message}", Toast.LENGTH_LONG).show()
            }
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        requestNotificationPermission()

        val mainScroll = ScrollView(this).apply {
            setBackgroundColor(Color.parseColor("#F5F7FA"))
        }

        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(40, 44, 40, 64)
        }

        // 頂部標題列
        val titleView = TextView(this).apply {
            text = "📅 行事曆鬧鐘"
            textSize = 22f
            setTypeface(null, Typeface.BOLD)
            setTextColor(Color.parseColor("#111827"))
            setPadding(0, 0, 0, 24)
        }
        root.addView(titleView)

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
                bottomMargin = 16
            }
            layoutParams = p
            setOnClickListener { showManualAddDialog(null) }
        }
        root.addView(btnAddManual)

        // 一鍵備份 / 還原按鈕列
        val backupRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            val p = LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT).apply {
                bottomMargin = 24
            }
            layoutParams = p
        }
        val btnExport = Button(this).apply {
            text = "📤 匯出備份"
            textSize = 13f
            setTextColor(Color.parseColor("#0F766E"))
            background = GradientDrawable().apply {
                setColor(Color.parseColor("#CCFBF1"))
                cornerRadius = 20f
            }
            layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f).apply {
                rightMargin = 10
            }
            setOnClickListener { startExportEvents() }
        }
        val btnImport = Button(this).apply {
            text = "📥 匯入還原"
            textSize = 13f
            setTextColor(Color.parseColor("#1D4ED8"))
            background = GradientDrawable().apply {
                setColor(Color.parseColor("#DBEAFE"))
                cornerRadius = 20f
            }
            layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f).apply {
                leftMargin = 10
            }
            setOnClickListener { startImportEvents() }
        }
        backupRow.addView(btnExport)
        backupRow.addView(btnImport)
        root.addView(backupRow)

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

    private fun startExportEvents() {
        val allEvents = EventStorage.getAll(this)
        if (allEvents.isEmpty()) {
            Toast.makeText(this, "目前沒有事件可以匯出喔！", Toast.LENGTH_SHORT).show()
            return
        }
        val todayStr = EventStorage.formatDate(System.currentTimeMillis())
        val intent = Intent(Intent.ACTION_CREATE_DOCUMENT).apply {
            addCategory(Intent.CATEGORY_OPENABLE)
            type = "application/json"
            putExtra(Intent.EXTRA_TITLE, "event_alarm_backup_$todayStr.json")
        }
        exportLauncher.launch(intent)
    }

    private fun startImportEvents() {
        val intent = Intent(Intent.ACTION_OPEN_DOCUMENT).apply {
            addCategory(Intent.CATEGORY_OPENABLE)
            type = "*/*"
            putExtra(Intent.EXTRA_MIME_TYPES, arrayOf("application/json", "text/plain", "application/octet-stream"))
        }
        importLauncher.launch(intent)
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
                "目前沒有任何排程事件，請點擊「➕ 手動新增」建立。"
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
                            id = existingItem!!.id,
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

    private fun requestNotificationPermission() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            if (ContextCompat.checkSelfPermission(this, Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED) {
                requestPermissions(arrayOf(Manifest.permission.POST_NOTIFICATIONS), 100)
            }
        }
    }
}
