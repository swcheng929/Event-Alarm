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
