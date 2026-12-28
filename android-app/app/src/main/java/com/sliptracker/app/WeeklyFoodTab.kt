package com.sliptracker.app

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ChevronLeft
import androidx.compose.material.icons.filled.ChevronRight
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Restaurant
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.sliptracker.app.data.ExpenseItem
import com.sliptracker.app.data.SettingsStore
import java.text.NumberFormat
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Date
import java.util.Locale
import java.util.TimeZone
import kotlin.math.abs
import kotlin.math.roundToInt

private const val FOOD_CATEGORY = "อาหารและเครื่องดื่ม"
private val THAI_DAYS_SHORT = listOf("จ.", "อ.", "พ.", "พฤ.", "ศ.", "ส.", "อา.")
private val THAI_MONTHS_SHORT = listOf(
    "ม.ค.", "ก.พ.", "มี.ค.", "เม.ย.", "พ.ค.", "มิ.ย.",
    "ก.ค.", "ส.ค.", "ก.ย.", "ต.ค.", "พ.ย.", "ธ.ค."
)

private data class WeekDaySummary(
    val index: Int,
    val ymd: String,
    val dow: String,
    val shortDate: String,
    val isToday: Boolean,
    val total: Double
)

private data class WeekTrendPoint(
    val mondayYmd: String,
    val shortLabel: String,
    val total: Double,
    val isSelected: Boolean
)

private object ThaiWeekCalendar {
    private val utcTz: TimeZone = TimeZone.getTimeZone("UTC")
    private val bkkTz: TimeZone = TimeZone.getTimeZone("Asia/Bangkok")

    fun todayBangkokYmd(): String {
        val fmt = SimpleDateFormat("yyyy-MM-dd", Locale.US).apply { timeZone = bkkTz }
        return fmt.format(Date())
    }

    private fun parseYmdToCal(ymd: String): Calendar? {
        val parts = ymd.split("-")
        if (parts.size != 3) return null
        val y = parts[0].toIntOrNull() ?: return null
        val m = parts[1].toIntOrNull() ?: return null
        val d = parts[2].toIntOrNull() ?: return null
        return Calendar.getInstance(utcTz).apply {
            clear()
            set(y, m - 1, d, 0, 0, 0)
        }
    }

    private fun formatCal(cal: Calendar): String {
        return String.format(
            Locale.US,
            "%04d-%02d-%02d",
            cal.get(Calendar.YEAR),
            cal.get(Calendar.MONTH) + 1,
            cal.get(Calendar.DAY_OF_MONTH)
        )
    }

    fun addDays(ymd: String, deltaDays: Int): String {
        val cal = parseYmdToCal(ymd) ?: return ymd
        cal.add(Calendar.DAY_OF_MONTH, deltaDays)
        return formatCal(cal)
    }

    /** Returns Monday (YYYY-MM-DD) of the week containing [ymd], where weeks start on Monday. */
    fun mondayOf(ymd: String): String {
        val cal = parseYmdToCal(ymd) ?: return ""
        val dow = cal.get(Calendar.DAY_OF_WEEK) // Sun=1, Mon=2, ..., Sat=7
        val diffToMon = if (dow == Calendar.SUNDAY) -6 else Calendar.MONDAY - dow
        cal.add(Calendar.DAY_OF_MONTH, diffToMon)
        return formatCal(cal)
    }

    /** Returns 0 for Monday ... 6 for Sunday. */
    fun dayIndexMon0(ymd: String): Int {
        val cal = parseYmdToCal(ymd) ?: return 0
        val dow = cal.get(Calendar.DAY_OF_WEEK) // Sun=1, Mon=2, ..., Sat=7
        return (dow + 5) % 7
    }

    fun formatShortDateTH(ymd: String): String {
        val parts = ymd.split("-")
        if (parts.size != 3) return ymd
        val m = parts[1].toIntOrNull() ?: return ymd
        val d = parts[2].toIntOrNull() ?: return ymd
        val moLabel = THAI_MONTHS_SHORT.getOrElse(m - 1) { parts[1] }
        return "$d $moLabel"
    }

    fun formatDateWithDowTH(ymd: String): String {
        if (!ymd.matches(Regex("""\d{4}-\d{2}-\d{2}"""))) return ymd
        return "${THAI_DAYS_SHORT[dayIndexMon0(ymd)]} ${formatShortDateTH(ymd)}"
    }

    fun formatWeekRangeTH(mondayYmd: String): String {
        val sundayYmd = addDays(mondayYmd, 6)
        val sp = mondayYmd.split("-")
        val ep = sundayYmd.split("-")
        if (sp.size != 3 || ep.size != 3) return "$mondayYmd – $sundayYmd"

        val sy = (sp[0].toIntOrNull() ?: 0) + 543
        val sm = sp[1].toIntOrNull() ?: 1
        val sd = sp[2].toIntOrNull() ?: 1
        val ey = (ep[0].toIntOrNull() ?: 0) + 543
        val em = ep[1].toIntOrNull() ?: 1
        val ed = ep[2].toIntOrNull() ?: 1

        val sMo = THAI_MONTHS_SHORT.getOrElse(sm - 1) { sp[1] }
        val eMo = THAI_MONTHS_SHORT.getOrElse(em - 1) { ep[1] }

        return when {
            sy == ey && sm == em -> "จ. $sd – อา. $ed $eMo $ey"
            sy == ey -> "จ. $sd $sMo – อา. $ed $eMo $ey"
            else -> "จ. $sd $sMo $sy – อา. $ed $eMo $ey"
        }
    }
}

@Composable
fun WeeklyFoodTab(
    expenses: List<ExpenseItem>,
    settings: SettingsStore,
    isLoading: Boolean,
    selectedSender: String,
    onSelectSender: (String) -> Unit,
    onUpdateItem: (ExpenseItem) -> Unit,
    onDeleteItem: (ExpenseItem) -> Unit,
    onBudgetSaved: (String) -> Unit
) {
    val todayYmd = remember { ThaiWeekCalendar.todayBangkokYmd() }
    val currentWeekMonday = remember(todayYmd) { ThaiWeekCalendar.mondayOf(todayYmd) }

    var selectedWeekMonday by remember { mutableStateOf(currentWeekMonday) }
    var selectedDayFilter by remember { mutableStateOf<String?>(null) }
    var weeklyBudget by remember { mutableDoubleStateOf(settings.weeklyFoodBudget) }
    var showBudgetDialog by remember { mutableStateOf(false) }
    var detailItem by remember { mutableStateOf<ExpenseItem?>(null) }
    var editingItem by remember { mutableStateOf<ExpenseItem?>(null) }

    val selectedWeekSunday = remember(selectedWeekMonday) {
        ThaiWeekCalendar.addDays(selectedWeekMonday, 6)
    }

    LaunchedEffect(selectedWeekMonday) {
        val currentDay = selectedDayFilter
        if (currentDay != null && (currentDay < selectedWeekMonday || currentDay > selectedWeekSunday)) {
            selectedDayFilter = null
        }
    }

    val senders = remember(expenses) {
        listOf("ทั้งหมด") + expenses.map { it.sender }.distinct()
    }

    val allFoodExpenses = remember(expenses) {
        expenses.filter { it.category == FOOD_CATEGORY && it.date.matches(Regex("""\d{4}-\d{2}-\d{2}""")) }
    }

    val weekAllSenders = remember(allFoodExpenses, selectedWeekMonday, selectedWeekSunday) {
        allFoodExpenses
            .filter { it.date >= selectedWeekMonday && it.date <= selectedWeekSunday }
            .sortedByDescending { "${it.date} ${it.time}" }
    }

    val weekItems = remember(weekAllSenders, selectedSender) {
        if (selectedSender == "ทั้งหมด") weekAllSenders else weekAllSenders.filter { it.sender == selectedSender }
    }

    val prevWeekTotal = remember(allFoodExpenses, selectedWeekMonday, selectedSender) {
        val prevMon = ThaiWeekCalendar.addDays(selectedWeekMonday, -7)
        val prevSun = ThaiWeekCalendar.addDays(prevMon, 6)
        allFoodExpenses
            .filter {
                it.date >= prevMon && it.date <= prevSun &&
                    (selectedSender == "ทั้งหมด" || it.sender == selectedSender)
            }
            .sumOf { it.amount }
    }

    val weekTotal = remember(weekItems) { weekItems.sumOf { it.amount } }
    val isCurrentWeek = selectedWeekMonday == currentWeekMonday
    val isFutureWeek = selectedWeekMonday > currentWeekMonday
    val elapsedDays = if (isCurrentWeek) (ThaiWeekCalendar.dayIndexMon0(todayYmd) + 1).coerceIn(1, 7) else 7
    val daysRemaining = if (isCurrentWeek) (8 - elapsedDays).coerceAtLeast(1) else 7

    val weekDays = remember(selectedWeekMonday, weekItems, todayYmd) {
        (0..6).map { i ->
            val ymd = ThaiWeekCalendar.addDays(selectedWeekMonday, i)
            WeekDaySummary(
                index = i,
                ymd = ymd,
                dow = THAI_DAYS_SHORT[i],
                shortDate = ThaiWeekCalendar.formatShortDateTH(ymd),
                isToday = ymd == todayYmd,
                total = weekItems.filter { it.date == ymd }.sumOf { it.amount }
            )
        }
    }

    val trendWeeks = remember(allFoodExpenses, selectedWeekMonday, selectedSender) {
        (7 downTo 0).map { offset ->
            val mon = ThaiWeekCalendar.addDays(selectedWeekMonday, -offset * 7)
            val sun = ThaiWeekCalendar.addDays(mon, 6)
            val sum = allFoodExpenses
                .filter {
                    it.date >= mon && it.date <= sun &&
                        (selectedSender == "ทั้งหมด" || it.sender == selectedSender)
                }
                .sumOf { it.amount }
            WeekTrendPoint(
                mondayYmd = mon,
                shortLabel = ThaiWeekCalendar.formatShortDateTH(mon),
                total = sum,
                isSelected = mon == selectedWeekMonday
            )
        }
    }

    val senderTotals = remember(weekAllSenders) {
        weekAllSenders.groupBy { it.sender }
            .mapValues { (_, list) -> list.sumOf { it.amount } }
            .entries.sortedByDescending { it.value }
    }
    val weekAllSendersTotal = remember(weekAllSenders) { weekAllSenders.sumOf { it.amount } }

    val topMerchants = remember(weekItems) {
        weekItems.groupBy { it.recipient.ifBlank { "ไม่ระบุร้าน" }.trim() }
            .mapValues { (_, list) -> Pair(list.sumOf { it.amount }, list.size) }
            .entries.sortedByDescending { it.value.first }
            .take(5)
    }

    val displayItems = remember(weekItems, selectedDayFilter) {
        val day = selectedDayFilter
        if (day == null) weekItems else weekItems.filter { it.date == day }
    }

    val formatter = remember {
        NumberFormat.getNumberInstance(Locale("th", "TH")).apply {
            minimumFractionDigits = 2
            maximumFractionDigits = 2
        }
    }
    val intFormatter = remember {
        NumberFormat.getIntegerInstance(Locale("th", "TH"))
    }

    if (showBudgetDialog) {
        WeeklyFoodBudgetDialog(
            currentBudget = weeklyBudget,
            onDismiss = { showBudgetDialog = false },
            onSave = { newVal ->
                weeklyBudget = newVal
                settings.weeklyFoodBudget = newVal
                showBudgetDialog = false
                onBudgetSaved(
                    if (newVal > 0) "ตั้งงบอาหารสัปดาห์ละ ฿${formatter.format(newVal)} แล้ว"
                    else "ปิดการแสดงงบอาหารรายสัปดาห์แล้ว"
                )
            }
        )
    }

    detailItem?.let { current ->
        ExpenseDetailDialog(
            item = current,
            onDismiss = { detailItem = null },
            onEdit = {
                detailItem = null
                editingItem = current
            },
            onDelete = {
                detailItem = null
                onDeleteItem(current)
            }
        )
    }

    editingItem?.let { current ->
        EditExpenseDialog(
            item = current,
            onDismiss = { editingItem = null },
            onSave = { updated ->
                editingItem = null
                onUpdateItem(updated)
            }
        )
    }

    Column(modifier = Modifier.fillMaxSize()) {
        if (isLoading) {
            LinearProgressIndicator(modifier = Modifier.fillMaxWidth())
        }

        LazyColumn(
            modifier = Modifier.fillMaxSize(),
            contentPadding = PaddingValues(16.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp)
        ) {
            // 1. Week Navigator Card (Monday -> Sunday)
            item {
                Card(
                    modifier = Modifier.fillMaxWidth(),
                    shape = RoundedCornerShape(16.dp),
                    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface)
                ) {
                    Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(6.dp)
                            ) {
                                Icon(
                                    Icons.Default.Restaurant,
                                    contentDescription = null,
                                    modifier = Modifier.size(16.dp),
                                    tint = MaterialTheme.colorScheme.primary
                                )
                                Text(
                                    "อาหารและเครื่องดื่ม • เริ่มวันจันทร์",
                                    style = MaterialTheme.typography.labelMedium,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    fontWeight = FontWeight.SemiBold
                                )
                            }
                            Surface(
                                shape = RoundedCornerShape(99.dp),
                                color = if (isCurrentWeek) MaterialTheme.colorScheme.secondaryContainer
                                else MaterialTheme.colorScheme.surfaceVariant
                            ) {
                                Text(
                                    when {
                                        isCurrentWeek -> "สัปดาห์นี้"
                                        isFutureWeek -> "ล่วงหน้า"
                                        else -> "ย้อนหลัง"
                                    },
                                    modifier = Modifier.padding(horizontal = 10.dp, vertical = 3.dp),
                                    style = MaterialTheme.typography.labelSmall,
                                    fontWeight = FontWeight.Bold,
                                    color = if (isCurrentWeek) MaterialTheme.colorScheme.onSecondaryContainer
                                    else MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                        }

                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            IconButton(
                                onClick = {
                                    selectedWeekMonday = ThaiWeekCalendar.addDays(selectedWeekMonday, -7)
                                    selectedDayFilter = null
                                }
                            ) {
                                Icon(Icons.Default.ChevronLeft, contentDescription = "สัปดาห์ก่อน")
                            }

                            Column(
                                modifier = Modifier.weight(1f),
                                horizontalAlignment = Alignment.CenterHorizontally
                            ) {
                                Text(
                                    ThaiWeekCalendar.formatWeekRangeTH(selectedWeekMonday),
                                    style = MaterialTheme.typography.titleMedium,
                                    fontWeight = FontWeight.Bold,
                                    textAlign = TextAlign.Center
                                )
                                if (!isCurrentWeek) {
                                    TextButton(
                                        onClick = {
                                            selectedWeekMonday = currentWeekMonday
                                            selectedDayFilter = null
                                        },
                                        contentPadding = PaddingValues(horizontal = 8.dp, vertical = 0.dp),
                                        modifier = Modifier.height(28.dp)
                                    ) {
                                        Text("กลับสัปดาห์นี้", style = MaterialTheme.typography.labelMedium)
                                    }
                                }
                            }

                            IconButton(
                                onClick = {
                                    selectedWeekMonday = ThaiWeekCalendar.addDays(selectedWeekMonday, 7)
                                    selectedDayFilter = null
                                }
                            ) {
                                Icon(Icons.Default.ChevronRight, contentDescription = "สัปดาห์ถัดไป")
                            }
                        }

                        LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            items(senders) { sender ->
                                FilterChip(
                                    selected = selectedSender == sender,
                                    onClick = { onSelectSender(sender) },
                                    label = { Text(sender) }
                                )
                            }
                        }
                    }
                }
            }

            // 2. Hero Total Card + WoW Badge + Daily Average & Peak Day
            item {
                val dailyAvg = if (elapsedDays > 0) weekTotal / elapsedDays else 0.0
                val mealAvg = if (weekItems.isNotEmpty()) weekTotal / weekItems.size else 0.0
                val peakDay = weekDays.maxByOrNull { it.total }

                Card(
                    modifier = Modifier.fillMaxWidth(),
                    shape = RoundedCornerShape(18.dp),
                    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.primaryContainer)
                ) {
                    Column(modifier = Modifier.padding(18.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text(
                                "ยอดค่าอาหารสัปดาห์นี้ ($selectedSender)",
                                style = MaterialTheme.typography.labelMedium,
                                color = Color(0xFFE5BF89)
                            )
                            if (prevWeekTotal > 0.0) {
                                val diffPct = ((weekTotal - prevWeekTotal) / prevWeekTotal) * 100.0
                                val sign = if (diffPct > 0) "+" else ""
                                val pillBg = when {
                                    diffPct > 2.0 -> Color(0x38E07A68)
                                    diffPct < -2.0 -> Color(0x3D8FB884)
                                    else -> Color(0x28F6EBCE)
                                }
                                val pillFg = when {
                                    diffPct > 2.0 -> Color(0xFFFFD2C8)
                                    diffPct < -2.0 -> Color(0xFFD7F2CF)
                                    else -> Color(0xFFF6EBCE)
                                }
                                Surface(shape = RoundedCornerShape(99.dp), color = pillBg) {
                                    Text(
                                        String.format(Locale.US, "%s%.1f%% เทียบสัปดาห์ก่อน", sign, diffPct),
                                        modifier = Modifier.padding(horizontal = 8.dp, vertical = 2.dp),
                                        style = MaterialTheme.typography.labelSmall,
                                        fontWeight = FontWeight.Bold,
                                        color = pillFg
                                    )
                                }
                            }
                        }

                        Text(
                            "฿${formatter.format(weekTotal)}",
                            style = MaterialTheme.typography.headlineMedium,
                            fontWeight = FontWeight.Bold,
                            color = MaterialTheme.colorScheme.onPrimaryContainer
                        )

                        Text(
                            "เฉลี่ย ฿${formatter.format(dailyAvg)}/วัน (หาร $elapsedDays วัน) • ${weekItems.size} รายการ (เฉลี่ย ฿${formatter.format(mealAvg)}/รายการ)",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onPrimaryContainer.copy(alpha = 0.88f)
                        )

                        if (peakDay != null && peakDay.total > 0.0) {
                            Text(
                                "จ่ายหนักสุด: ${peakDay.dow} ${peakDay.shortDate} (฿${formatter.format(peakDay.total)})",
                                style = MaterialTheme.typography.labelMedium,
                                color = Color(0xFFE5BF89)
                            )
                        }
                    }
                }
            }

            // 3. Weekly Food Budget Card
            item {
                Card(
                    modifier = Modifier.fillMaxWidth(),
                    shape = RoundedCornerShape(16.dp),
                    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface)
                ) {
                    Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text("งบค่าอาหารรายสัปดาห์", fontWeight = FontWeight.Bold)
                            OutlinedButton(
                                onClick = { showBudgetDialog = true },
                                contentPadding = PaddingValues(horizontal = 10.dp, vertical = 2.dp),
                                modifier = Modifier.height(32.dp)
                            ) {
                                Text("ตั้งงบ/สัปดาห์", style = MaterialTheme.typography.labelSmall)
                            }
                        }

                        if (weeklyBudget > 0.0) {
                            val ratio = (weekTotal / weeklyBudget).toFloat().coerceIn(0f, 1f)
                            val pct = ((weekTotal / weeklyBudget) * 100.0).roundToInt()
                            val remain = weeklyBudget - weekTotal
                            val barColor = when {
                                pct >= 100 -> MaterialTheme.colorScheme.error
                                pct >= 80 -> Color(0xFFC07D2D)
                                else -> MaterialTheme.colorScheme.primary
                            }

                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween
                            ) {
                                Text(
                                    "฿${formatter.format(weekTotal)} / ฿${formatter.format(weeklyBudget)}",
                                    fontWeight = FontWeight.SemiBold,
                                    style = MaterialTheme.typography.bodyMedium
                                )
                                Text("$pct%", fontWeight = FontWeight.Bold, color = barColor)
                            }
                            LinearProgressIndicator(
                                progress = { ratio },
                                modifier = Modifier.fillMaxWidth().height(9.dp).clip(RoundedCornerShape(99.dp)),
                                color = barColor
                            )
                            Text(
                                if (remain >= 0) {
                                    if (isCurrentWeek) {
                                        "เหลือ ฿${formatter.format(remain)} • เฉลี่ยใช้ได้ ฿${formatter.format(remain / daysRemaining)}/วัน"
                                    } else {
                                        "ประหยัดจากงบไป ฿${formatter.format(remain)}"
                                    }
                                } else {
                                    "เกินงบอาหารสัปดาห์นี้แล้ว ฿${formatter.format(abs(remain))}"
                                },
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        } else {
                            Text(
                                "ยังไม่ได้ตั้งงบอาหารรายสัปดาห์ กด 'ตั้งงบ/สัปดาห์' เพื่อช่วยคุมค่ากินในแต่ละสัปดาห์",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }
                }
            }

            // 4. 7-Day Interactive Bar Chart (Mon -> Sun)
            item {
                val maxDayAmt = (weekDays.maxOfOrNull { it.total } ?: 0.0).coerceAtLeast(1.0)
                Card(
                    modifier = Modifier.fillMaxWidth(),
                    shape = RoundedCornerShape(16.dp),
                    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface)
                ) {
                    Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                        Text(
                            "รายวัน (จันทร์ → อาทิตย์)",
                            fontWeight = FontWeight.Bold,
                            style = MaterialTheme.typography.titleMedium
                        )
                        Text(
                            "แตะที่วันใดก็ได้เพื่อกรองรายการอาหารเฉพาะวันนั้น",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )

                        Row(
                            modifier = Modifier.fillMaxWidth().padding(top = 4.dp),
                            horizontalArrangement = Arrangement.spacedBy(5.dp),
                            verticalAlignment = Alignment.Bottom
                        ) {
                            weekDays.forEach { day ->
                                val isSelected = selectedDayFilter == day.ymd
                                val barFraction = if (day.total > 0.0) {
                                    (day.total / maxDayAmt).toFloat().coerceIn(0.08f, 1f)
                                } else {
                                    0.03f
                                }
                                val barColor = when {
                                    isSelected -> MaterialTheme.colorScheme.primary
                                    day.total > 0.0 -> MaterialTheme.colorScheme.primary.copy(alpha = 0.65f)
                                    else -> MaterialTheme.colorScheme.outline.copy(alpha = 0.4f)
                                }
                                val cellBg = if (isSelected) {
                                    MaterialTheme.colorScheme.secondaryContainer
                                } else {
                                    MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.35f)
                                }

                                Column(
                                    modifier = Modifier
                                        .weight(1f)
                                        .clip(RoundedCornerShape(10.dp))
                                        .background(cellBg)
                                        .then(
                                            if (day.isToday) {
                                                Modifier.border(
                                                    1.5.dp,
                                                    MaterialTheme.colorScheme.primary,
                                                    RoundedCornerShape(10.dp)
                                                )
                                            } else {
                                                Modifier
                                            }
                                        )
                                        .clickable {
                                            selectedDayFilter = if (isSelected) null else day.ymd
                                        }
                                        .padding(vertical = 8.dp, horizontal = 2.dp),
                                    horizontalAlignment = Alignment.CenterHorizontally,
                                    verticalArrangement = Arrangement.spacedBy(4.dp)
                                ) {
                                    Text(
                                        if (day.total > 0.0) "฿${intFormatter.format(day.total.roundToInt())}" else "-",
                                        fontSize = 9.sp,
                                        fontWeight = if (day.total > 0.0) FontWeight.Bold else FontWeight.Normal,
                                        color = if (isSelected) MaterialTheme.colorScheme.onSecondaryContainer
                                        else MaterialTheme.colorScheme.onSurfaceVariant,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                    Box(
                                        modifier = Modifier.height(84.dp).fillMaxWidth(),
                                        contentAlignment = Alignment.BottomCenter
                                    ) {
                                        Box(
                                            modifier = Modifier
                                                .width(18.dp)
                                                .fillMaxHeight(barFraction)
                                                .clip(RoundedCornerShape(topStart = 6.dp, topEnd = 6.dp))
                                                .background(barColor)
                                        )
                                    }
                                    Text(
                                        day.dow,
                                        fontSize = 11.sp,
                                        fontWeight = FontWeight.Bold,
                                        color = if (isSelected) MaterialTheme.colorScheme.onSecondaryContainer
                                        else MaterialTheme.colorScheme.onSurface
                                    )
                                    Text(
                                        day.shortDate.substringBefore(" "),
                                        fontSize = 10.sp,
                                        color = if (isSelected) MaterialTheme.colorScheme.onSecondaryContainer
                                        else MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                }
                            }
                        }
                    }
                }
            }

            // 5. 8-Week Trend Card (Tap any week to jump)
            item {
                val maxWeekAmt = (trendWeeks.maxOfOrNull { it.total } ?: 0.0).coerceAtLeast(1.0)
                Card(
                    modifier = Modifier.fillMaxWidth(),
                    shape = RoundedCornerShape(16.dp),
                    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface)
                ) {
                    Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                        Text(
                            "แนวโน้ม 8 สัปดาห์ล่าสุด (เริ่มวันจันทร์)",
                            fontWeight = FontWeight.Bold,
                            style = MaterialTheme.typography.titleMedium
                        )
                        Text(
                            "แตะแท่งสัปดาห์เพื่อสลับไปดูข้อมูลสัปดาห์นั้น",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )

                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(4.dp),
                            verticalAlignment = Alignment.Bottom
                        ) {
                            trendWeeks.forEach { pt ->
                                val fraction = if (pt.total > 0.0) {
                                    (pt.total / maxWeekAmt).toFloat().coerceIn(0.08f, 1f)
                                } else {
                                    0.03f
                                }
                                Column(
                                    modifier = Modifier
                                        .weight(1f)
                                        .clip(RoundedCornerShape(8.dp))
                                        .clickable {
                                            selectedWeekMonday = pt.mondayYmd
                                            selectedDayFilter = null
                                        }
                                        .padding(vertical = 4.dp, horizontal = 1.dp),
                                    horizontalAlignment = Alignment.CenterHorizontally,
                                    verticalArrangement = Arrangement.spacedBy(4.dp)
                                ) {
                                    Text(
                                        if (pt.total > 0.0) intFormatter.format(pt.total.roundToInt()) else "0",
                                        fontSize = 9.sp,
                                        fontWeight = if (pt.isSelected) FontWeight.Bold else FontWeight.Normal,
                                        color = if (pt.isSelected) MaterialTheme.colorScheme.primary
                                        else MaterialTheme.colorScheme.onSurfaceVariant,
                                        maxLines = 1
                                    )
                                    Box(
                                        modifier = Modifier.height(72.dp).fillMaxWidth(),
                                        contentAlignment = Alignment.BottomCenter
                                    ) {
                                        Box(
                                            modifier = Modifier
                                                .width(16.dp)
                                                .fillMaxHeight(fraction)
                                                .clip(RoundedCornerShape(topStart = 5.dp, topEnd = 5.dp))
                                                .background(
                                                    if (pt.isSelected) MaterialTheme.colorScheme.primary
                                                    else MaterialTheme.colorScheme.secondary.copy(alpha = 0.45f)
                                                )
                                        )
                                    }
                                    Text(
                                        pt.shortLabel,
                                        fontSize = 9.sp,
                                        fontWeight = if (pt.isSelected) FontWeight.Bold else FontWeight.Normal,
                                        color = if (pt.isSelected) MaterialTheme.colorScheme.primary
                                        else MaterialTheme.colorScheme.onSurfaceVariant,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                }
                            }
                        }
                    }
                }
            }

            // 6. Sender Split + Top Merchants (Food Only)
            if (senderTotals.isNotEmpty() || topMerchants.isNotEmpty()) {
                item {
                    Card(
                        modifier = Modifier.fillMaxWidth(),
                        shape = RoundedCornerShape(16.dp),
                        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface)
                    ) {
                        Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                            if (senderTotals.isNotEmpty()) {
                                Text(
                                    "สัดส่วนค่าอาหารตามผู้ส่ง",
                                    fontWeight = FontWeight.Bold,
                                    style = MaterialTheme.typography.titleMedium
                                )
                                senderTotals.forEach { (sender, amt) ->
                                    val ratio = if (weekAllSendersTotal > 0) (amt / weekAllSendersTotal).toFloat() else 0f
                                    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                                        Row(
                                            modifier = Modifier.fillMaxWidth(),
                                            horizontalArrangement = Arrangement.SpaceBetween
                                        ) {
                                            Text(sender, fontWeight = if (selectedSender == sender) FontWeight.Bold else FontWeight.Medium)
                                            Text("฿${formatter.format(amt)} (${(ratio * 100).roundToInt()}%)", fontWeight = FontWeight.SemiBold)
                                        }
                                        LinearProgressIndicator(
                                            progress = { ratio },
                                            modifier = Modifier.fillMaxWidth().height(8.dp).clip(RoundedCornerShape(99.dp))
                                        )
                                    }
                                }
                            }

                            if (topMerchants.isNotEmpty()) {
                                if (senderTotals.isNotEmpty()) HorizontalDivider(modifier = Modifier.padding(vertical = 2.dp))
                                Text(
                                    "ร้าน / รายการอาหารยอดนิยมสัปดาห์นี้",
                                    fontWeight = FontWeight.Bold,
                                    style = MaterialTheme.typography.titleMedium
                                )
                                topMerchants.forEach { (name, pair) ->
                                    val (amt, cnt) = pair
                                    val pct = if (weekTotal > 0) ((amt / weekTotal) * 100).roundToInt() else 0
                                    Row(
                                        modifier = Modifier.fillMaxWidth(),
                                        horizontalArrangement = Arrangement.SpaceBetween,
                                        verticalAlignment = Alignment.CenterVertically
                                    ) {
                                        Text(
                                            "$name ($cnt ครั้ง)",
                                            modifier = Modifier.weight(1f).padding(end = 8.dp),
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis,
                                            style = MaterialTheme.typography.bodyMedium
                                        )
                                        Text(
                                            "฿${formatter.format(amt)} ($pct%)",
                                            fontWeight = FontWeight.SemiBold,
                                            style = MaterialTheme.typography.bodyMedium
                                        )
                                    }
                                }
                            }
                        }
                    }
                }
            }

            // 7. Weekly Food Transactions Header + Filter Chip
            item {
                Row(
                    modifier = Modifier.fillMaxWidth().padding(top = 2.dp),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        "รายการอาหารในสัปดาห์ (${displayItems.size})",
                        fontWeight = FontWeight.Bold,
                        style = MaterialTheme.typography.titleMedium
                    )
                    selectedDayFilter?.let { dayYmd ->
                        InputChip(
                            selected = true,
                            onClick = { selectedDayFilter = null },
                            label = { Text(ThaiWeekCalendar.formatDateWithDowTH(dayYmd)) },
                            trailingIcon = {
                                Icon(
                                    Icons.Default.Close,
                                    contentDescription = "ล้างตัวกรองวัน",
                                    modifier = Modifier.size(16.dp)
                                )
                            }
                        )
                    }
                }
            }

            if (displayItems.isEmpty() && !isLoading) {
                item {
                    Card(
                        modifier = Modifier.fillMaxWidth(),
                        shape = RoundedCornerShape(16.dp),
                        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface)
                    ) {
                        Box(
                            modifier = Modifier.fillMaxWidth().padding(28.dp),
                            contentAlignment = Alignment.Center
                        ) {
                            Text(
                                selectedDayFilter?.let {
                                    "ไม่มีรายการอาหารและเครื่องดื่มในวัน ${ThaiWeekCalendar.formatDateWithDowTH(it)}"
                                } ?: "ยังไม่มีรายการอาหารและเครื่องดื่มในสัปดาห์นี้",
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                textAlign = TextAlign.Center
                            )
                        }
                    }
                }
            } else {
                items(displayItems, key = { "food-${it.row}-${it.date}-${it.time}-${it.recipient}" }) { item ->
                    ExpenseRowCard(
                        item = item.copy(date = ThaiWeekCalendar.formatDateWithDowTH(item.date)),
                        formattedAmount = formatter.format(item.amount),
                        onClick = { detailItem = item }
                    )
                }
            }
        }
    }
}

@Composable
private fun WeeklyFoodBudgetDialog(
    currentBudget: Double,
    onDismiss: () -> Unit,
    onSave: (Double) -> Unit
) {
    var input by remember {
        mutableStateOf(if (currentBudget > 0.0) currentBudget.toInt().toString() else "")
    }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("ตั้งงบค่าอาหารรายสัปดาห์", fontWeight = FontWeight.Bold) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(
                    "กำหนดงบค่าอาหารและเครื่องดื่มต่อสัปดาห์ (วันจันทร์–วันอาทิตย์) เพื่อช่วยคำนวณยอดใช้ได้ต่อวัน (ใส่ 0 เพื่อปิด)",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                OutlinedTextField(
                    value = input,
                    onValueChange = { input = it },
                    label = { Text("งบต่อสัปดาห์ (บาท)") },
                    placeholder = { Text("เช่น 2000") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
            }
        },
        confirmButton = {
            Button(
                onClick = {
                    val value = (input.trim().toDoubleOrNull() ?: 0.0).coerceAtLeast(0.0)
                    onSave(value)
                }
            ) {
                Text("บันทึก")
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text("ยกเลิก")
            }
        }
    )
}
