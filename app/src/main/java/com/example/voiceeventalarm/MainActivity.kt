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

        // 頂部標題列（已移除 Gemini Key 按鈕）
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
            putExtra
