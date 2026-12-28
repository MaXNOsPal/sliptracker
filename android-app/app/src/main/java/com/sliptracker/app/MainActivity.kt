package com.sliptracker.app

import android.content.Intent
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.provider.Settings
import android.util.Base64
import androidx.activity.ComponentActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.sliptracker.app.data.EXPENSE_CATEGORIES
import com.sliptracker.app.data.ExpenseItem
import com.sliptracker.app.data.SettingsStore
import com.sliptracker.app.data.SlipApiClient
import com.sliptracker.app.update.AppUpdater
import com.sliptracker.app.update.ReleaseUpdateInfo
import kotlinx.coroutines.launch
import java.io.File
import java.text.NumberFormat
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

// Brand Palette: #6F5849, #A78B71, #E5BF89, #F6EBCE
private val Espresso = Color(0xFF6F5849)
private val EspressoDeep = Color(0xFF3B2D24)
private val Latte = Color(0xFFA78B71)
private val Honey = Color(0xFFE5BF89)
private val Cream = Color(0xFFF6EBCE)
private val WarmMilk = Color(0xFFFFFDF8)
private val WarmSandSurface = Color(0xFFEEE0BF)
private val WarmOutline = Color(0xFFDFC9A3)
private val WarmDanger = Color(0xFFB84A39)

private val DarkRoastBg = Color(0xFF1B1512)
private val DarkEspressoSurface = Color(0xFF281F1A)
private val DarkCardVariant = Color(0xFF352A23)
private val DarkOutline = Color(0xFF4A3B31)
private val DarkMutedText = Color(0xFFB69B82)
private val DarkDanger = Color(0xFFE07A68)

private val WarmLightColorScheme = lightColorScheme(
    primary = Espresso,
    onPrimary = WarmMilk,
    primaryContainer = Espresso,
    onPrimaryContainer = Cream,
    secondary = Latte,
    onSecondary = WarmMilk,
    secondaryContainer = Honey,
    onSecondaryContainer = EspressoDeep,
    tertiary = Color(0xFFC78D57),
    onTertiary = WarmMilk,
    background = Cream,
    onBackground = EspressoDeep,
    surface = WarmMilk,
    onSurface = EspressoDeep,
    surfaceVariant = WarmSandSurface,
    onSurfaceVariant = Espresso,
    outline = WarmOutline,
    error = WarmDanger,
    onError = WarmMilk
)

private val WarmDarkColorScheme = darkColorScheme(
    primary = Honey,
    onPrimary = DarkEspressoSurface,
    primaryContainer = Espresso,
    onPrimaryContainer = Cream,
    secondary = Latte,
    onSecondary = DarkRoastBg,
    secondaryContainer = DarkCardVariant,
    onSecondaryContainer = Honey,
    tertiary = Color(0xFFC78D57),
    onTertiary = DarkRoastBg,
    background = DarkRoastBg,
    onBackground = Cream,
    surface = DarkEspressoSurface,
    onSurface = Cream,
    surfaceVariant = DarkCardVariant,
    onSurfaceVariant = DarkMutedText,
    outline = DarkOutline,
    error = DarkDanger,
    onError = DarkRoastBg
)

class MainActivity : ComponentActivity() {

    private var sharedImageUriState = mutableStateOf<Uri?>(null)

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        handleIncomingShare(intent)

        setContent {
            val darkTheme = isSystemInDarkTheme()
            val colorScheme = if (darkTheme) WarmDarkColorScheme else WarmLightColorScheme

            MaterialTheme(colorScheme = colorScheme) {
                Surface(modifier = Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.background) {
                    SlipTrackerApp(
                        sharedImageUri = sharedImageUriState.value,
                        onConsumeSharedImage = { sharedImageUriState.value = null }
                    )
                }
            }
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        handleIncomingShare(intent)
    }

    private fun handleIncomingShare(intent: Intent?) {
        if (intent?.action == Intent.ACTION_SEND && intent.type?.startsWith("image/") == true) {
            val uri = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                intent.getParcelableExtra(Intent.EXTRA_STREAM, Uri::class.java)
            } else {
                @Suppress("DEPRECATION")
                intent.getParcelableExtra(Intent.EXTRA_STREAM)
            }
            if (uri != null) {
                sharedImageUriState.value = uri
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SlipTrackerApp(
    sharedImageUri: Uri?,
    onConsumeSharedImage: () -> Unit
) {
    val context = LocalContext.current
    val settings = remember { SettingsStore(context) }
    val api = remember { SlipApiClient(settings) }
    val scope = rememberCoroutineScope()
    val snackbarHostState = remember { SnackbarHostState() }

    var selectedTab by remember { mutableIntStateOf(if (sharedImageUri != null) 3 else 0) }
    var expenses by remember { mutableStateOf<List<ExpenseItem>>(emptyList()) }
    var isLoading by remember { mutableStateOf(false) }
    var selectedSender by remember { mutableStateOf("ทั้งหมด") }
    var pendingSlipUri by remember { mutableStateOf<Uri?>(sharedImageUri) }
    var budgetState by remember { mutableDoubleStateOf(settings.monthlyBudget) }
    var availableUpdate by remember { mutableStateOf<ReleaseUpdateInfo?>(null) }
    var showUpdateDialog by remember { mutableStateOf(false) }
    var isCheckingUpdate by remember { mutableStateOf(false) }

    LaunchedEffect(sharedImageUri) {
        if (sharedImageUri != null) {
            pendingSlipUri = sharedImageUri
            selectedTab = 3
            onConsumeSharedImage()
        }
    }

    fun refreshData() {
        scope.launch {
            isLoading = true
            api.fetchExpenses()
                .onSuccess {
                    expenses = it
                    budgetState = settings.monthlyBudget
                }
                .onFailure { snackbarHostState.showSnackbar("โหลดข้อมูลไม่สำเร็จ: ${it.message}") }
            isLoading = false
        }
    }

    fun checkUpdates(silent: Boolean) {
        if (isCheckingUpdate) return
        scope.launch {
            isCheckingUpdate = true
            AppUpdater.checkForUpdate()
                .onSuccess { info ->
                    if (info != null) {
                        availableUpdate = info
                        showUpdateDialog = true
                    } else if (!silent) {
                        snackbarHostState.showSnackbar("คุณใช้เวอร์ชันล่าสุดแล้ว (v${BuildConfig.VERSION_NAME})")
                    }
                }
                .onFailure { err ->
                    if (!silent) {
                        snackbarHostState.showSnackbar("ตรวจสอบอัปเดตไม่สำเร็จ: ${err.message}")
                    }
                }
            isCheckingUpdate = false
        }
    }

    LaunchedEffect(Unit) {
        refreshData()
        checkUpdates(silent = true)
    }

    if (showUpdateDialog && availableUpdate != null) {
        AppUpdateDialog(
            info = availableUpdate!!,
            onDismiss = { showUpdateDialog = false },
            onError = { msg -> scope.launch { snackbarHostState.showSnackbar(msg) } }
        )
    }

    Scaffold(
        containerColor = MaterialTheme.colorScheme.background,
        snackbarHost = { SnackbarHost(snackbarHostState) },
        topBar = {
            TopAppBar(
                colors = TopAppBarDefaults.topAppBarColors(
                    containerColor = MaterialTheme.colorScheme.surface,
                    titleContentColor = MaterialTheme.colorScheme.onSurface
                ),
                title = {
                    Column {
                        Text("SlipTracker", fontWeight = FontWeight.Bold)
                        val subtitle = buildString {
                            append("ผู้ส่ง: ${settings.senderName}")
                            if (settings.workspaceName.isNotBlank()) append(" • ${settings.workspaceName}")
                        }
                        Text(
                            subtitle,
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                },
                actions = {
                    if (availableUpdate != null) {
                        IconButton(onClick = { showUpdateDialog = true }) {
                            Icon(
                                Icons.Default.SystemUpdate,
                                contentDescription = "มีอัปเดตใหม่",
                                tint = MaterialTheme.colorScheme.primary
                            )
                        }
                    }
                    if (selectedTab in 0..2) {
                        IconButton(onClick = { refreshData() }, enabled = !isLoading) {
                            Icon(Icons.Default.Refresh, contentDescription = "รีเฟรช")
                        }
                    }
                }
            )
        },
        bottomBar = {
            NavigationBar(containerColor = MaterialTheme.colorScheme.surface) {
                NavigationBarItem(
                    selected = selectedTab == 0,
                    onClick = { selectedTab = 0 },
                    icon = { Icon(Icons.Default.List, contentDescription = null) },
                    label = { Text("รายการ", maxLines = 1) }
                )
                NavigationBarItem(
                    selected = selectedTab == 1,
                    onClick = { selectedTab = 1 },
                    icon = { Icon(Icons.Default.Dashboard, contentDescription = null) },
                    label = { Text("ภาพรวม", maxLines = 1) }
                )
                NavigationBarItem(
                    selected = selectedTab == 2,
                    onClick = { selectedTab = 2 },
                    icon = { Icon(Icons.Default.Restaurant, contentDescription = null) },
                    label = { Text("อาหาร", maxLines = 1) }
                )
                NavigationBarItem(
                    selected = selectedTab == 3,
                    onClick = { selectedTab = 3 },
                    icon = { Icon(Icons.Default.AddCircleOutline, contentDescription = null) },
                    label = { Text("เพิ่ม", maxLines = 1) }
                )
                NavigationBarItem(
                    selected = selectedTab == 4,
                    onClick = { selectedTab = 4 },
                    icon = { Icon(Icons.Default.Settings, contentDescription = null) },
                    label = { Text("ตั้งค่า", maxLines = 1) }
                )
            }
        }
    ) { padding ->
        Box(modifier = Modifier.padding(padding).fillMaxSize()) {
            val handleUpdateItem: (ExpenseItem) -> Unit = { updated ->
                scope.launch {
                    api.updateExpense(updated)
                        .onSuccess {
                            expenses = expenses.map { if (it.row == updated.row) updated else it }
                            snackbarHostState.showSnackbar("บันทึกการแก้ไขเรียบร้อยแล้ว")
                        }
                        .onFailure { snackbarHostState.showSnackbar("แก้ไขไม่สำเร็จ: ${it.message}") }
                }
            }
            val handleDeleteItem: (ExpenseItem) -> Unit = { item ->
                scope.launch {
                    api.deleteExpense(item.row)
                        .onSuccess {
                            snackbarHostState.showSnackbar("ลบรายการแล้ว")
                            refreshData()
                        }
                        .onFailure { snackbarHostState.showSnackbar("ลบไม่สำเร็จ: ${it.message}") }
                }
            }

            when (selectedTab) {
                0 -> TransactionsTab(
                    expenses = expenses,
                    isLoading = isLoading,
                    selectedSender = selectedSender,
                    onSelectSender = { selectedSender = it },
                    onUpdateItem = handleUpdateItem,
                    onDeleteItem = handleDeleteItem
                )

                1 -> SummaryDashboardTab(
                    expenses = expenses,
                    monthlyBudget = budgetState,
                    isLoading = isLoading,
                    selectedSender = selectedSender,
                    onSelectSender = { selectedSender = it }
                )

                2 -> WeeklyFoodTab(
                    expenses = expenses,
                    settings = settings,
                    isLoading = isLoading,
                    selectedSender = selectedSender,
                    onSelectSender = { selectedSender = it },
                    onUpdateItem = handleUpdateItem,
                    onDeleteItem = handleDeleteItem,
                    onBudgetSaved = { msg -> scope.launch { snackbarHostState.showSnackbar(msg) } }
                )

                3 -> AddExpenseTab(
                    api = api,
                    settings = settings,
                    pendingSlipUri = pendingSlipUri,
                    onClearSlipUri = { pendingSlipUri = null },
                    onSetSlipUri = { pendingSlipUri = it },
                    onSuccess = { msg ->
                        scope.launch {
                            snackbarHostState.showSnackbar(msg)
                            refreshData()
                            selectedTab = 0
                        }
                    },
                    onError = { msg ->
                        scope.launch { snackbarHostState.showSnackbar(msg) }
                    }
                )

                4 -> SettingsTab(
                    settings = settings,
                    api = api,
                    availableUpdate = availableUpdate,
                    isCheckingUpdate = isCheckingUpdate,
                    onCheckUpdate = { checkUpdates(silent = false) },
                    onOpenUpdateDialog = { showUpdateDialog = true },
                    onSaved = { msg ->
                        budgetState = settings.monthlyBudget
                        scope.launch {
                            snackbarHostState.showSnackbar(msg)
                            refreshData()
                        }
                    },
                    onError = { msg ->
                        scope.launch { snackbarHostState.showSnackbar(msg) }
                    }
                )
            }
        }
    }
}

@Composable
fun TransactionsTab(
    expenses: List<ExpenseItem>,
    isLoading: Boolean,
    selectedSender: String,
    onSelectSender: (String) -> Unit,
    onUpdateItem: (ExpenseItem) -> Unit,
    onDeleteItem: (ExpenseItem) -> Unit
) {
    var detailItem by remember { mutableStateOf<ExpenseItem?>(null) }
    var editingItem by remember { mutableStateOf<ExpenseItem?>(null) }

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

    val senders = remember(expenses) {
        listOf("ทั้งหมด") + expenses.map { it.sender }.distinct()
    }
    val filtered = remember(expenses, selectedSender) {
        if (selectedSender == "ทั้งหมด") expenses else expenses.filter { it.sender == selectedSender }
    }
    val formatter = remember {
        NumberFormat.getNumberInstance(Locale("th", "TH")).apply {
            minimumFractionDigits = 2
            maximumFractionDigits = 2
        }
    }

    Column(modifier = Modifier.fillMaxSize()) {
        if (isLoading) {
            LinearProgressIndicator(modifier = Modifier.fillMaxWidth())
        }

        LazyColumn(
            modifier = Modifier.fillMaxSize(),
            contentPadding = PaddingValues(16.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            item {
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

            if (filtered.isEmpty() && !isLoading) {
                item {
                    Box(
                        modifier = Modifier.fillMaxWidth().padding(32.dp),
                        contentAlignment = Alignment.Center
                    ) {
                        Text("ยังไม่มีรายการค่าใช้จ่าย", color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                }
            } else {
                items(filtered, key = { "${it.row}-${it.date}-${it.time}-${it.recipient}" }) { item ->
                    ExpenseRowCard(
                        item = item,
                        formattedAmount = formatter.format(item.amount),
                        onClick = { detailItem = item }
                    )
                }
            }
        }
    }
}

@Composable
fun ExpenseRowCard(
    item: ExpenseItem,
    formattedAmount: String,
    onClick: () -> Unit
) {
    Card(
        onClick = onClick,
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(16.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface)
    ) {
        Row(
            modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 14.dp),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Column(modifier = Modifier.weight(1f).padding(end = 12.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Text(
                    item.recipient.ifBlank { "-" },
                    fontWeight = FontWeight.SemiBold,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                Row(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Surface(
                        shape = RoundedCornerShape(6.dp),
                        color = MaterialTheme.colorScheme.secondaryContainer
                    ) {
                        Text(
                            item.sender,
                            modifier = Modifier.padding(horizontal = 8.dp, vertical = 2.dp),
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSecondaryContainer,
                            fontWeight = FontWeight.Medium
                        )
                    }
                    Text(
                        "${item.date} ${item.time}".trim(),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }

            Text(
                "฿$formattedAmount",
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.Bold,
                color = MaterialTheme.colorScheme.primary
            )
        }
    }
}

@Composable
fun ExpenseDetailDialog(
    item: ExpenseItem,
    onDismiss: () -> Unit,
    onEdit: () -> Unit,
    onDelete: () -> Unit
) {
    val formatter = remember {
        NumberFormat.getNumberInstance(Locale("th", "TH")).apply {
            minimumFractionDigits = 2
            maximumFractionDigits = 2
        }
    }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = {
            Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Text(
                    item.recipient.ifBlank { "-" },
                    fontWeight = FontWeight.Bold,
                    style = MaterialTheme.typography.titleLarge
                )
                Text(
                    "฿${formatter.format(item.amount)}",
                    style = MaterialTheme.typography.headlineSmall,
                    fontWeight = FontWeight.Bold,
                    color = MaterialTheme.colorScheme.primary
                )
            }
        },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                HorizontalDivider()
                DetailRow("ผู้ส่ง", item.sender)
                DetailRow("วันที่ / เวลา", "${item.date} ${item.time}".trim())
                DetailRow("ธนาคาร", item.bank.ifBlank { "-" })
                DetailRow("หมวดหมู่", item.category.ifBlank { "อื่นๆ" })
                DetailRow("หมายเหตุ", item.note.ifBlank { "-" })
            }
        },
        confirmButton = {
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                TextButton(
                    onClick = onDelete,
                    colors = ButtonDefaults.textButtonColors(contentColor = MaterialTheme.colorScheme.error)
                ) {
                    Icon(Icons.Default.DeleteOutline, contentDescription = null, modifier = Modifier.size(18.dp))
                    Spacer(Modifier.width(4.dp))
                    Text("ลบ")
                }
                Button(onClick = onEdit) {
                    Icon(Icons.Default.Edit, contentDescription = null, modifier = Modifier.size(18.dp))
                    Spacer(Modifier.width(4.dp))
                    Text("แก้ไข")
                }
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text("ปิด")
            }
        }
    )
}

@Composable
private fun DetailRow(label: String, value: String) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween
    ) {
        Text(label, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        Text(value, style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.Medium)
    }
}

@Composable
fun SummaryDashboardTab(
    expenses: List<ExpenseItem>,
    monthlyBudget: Double,
    isLoading: Boolean,
    selectedSender: String,
    onSelectSender: (String) -> Unit
) {
    val senders = remember(expenses) {
        listOf("ทั้งหมด") + expenses.map { it.sender }.distinct()
    }
    val filtered = remember(expenses, selectedSender) {
        if (selectedSender == "ทั้งหมด") expenses else expenses.filter { it.sender == selectedSender }
    }
    val totalAmount = remember(filtered) { filtered.sumOf { it.amount } }
    val allTotalAmount = remember(expenses) { expenses.sumOf { it.amount } }

    // Compare across ALL senders so switching filter keeps comparison visible
    val senderTotals = remember(expenses) {
        expenses.groupBy { it.sender }
            .mapValues { (_, list) -> list.sumOf { it.amount } }
            .entries.sortedByDescending { it.value }
    }
    val categoryTotals = remember(filtered) {
        filtered.groupBy { it.category }
            .mapValues { (_, list) -> list.sumOf { it.amount } }
            .entries.sortedByDescending { it.value }
    }
    val currentMonth = remember(expenses) {
        expenses.firstOrNull()?.date?.take(7)
            ?: SimpleDateFormat("yyyy-MM", Locale.US).format(Date())
    }
    val currentMonthSpent = remember(filtered, currentMonth) {
        filtered.filter { it.date.startsWith(currentMonth) }.sumOf { it.amount }
    }
    val formatter = remember {
        NumberFormat.getNumberInstance(Locale("th", "TH")).apply {
            minimumFractionDigits = 2
            maximumFractionDigits = 2
        }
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
            item {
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

            item {
                Card(
                    modifier = Modifier.fillMaxWidth(),
                    shape = RoundedCornerShape(18.dp),
                    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.primaryContainer)
                ) {
                    Column(modifier = Modifier.padding(18.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        Text(
                            "ยอดใช้จ่ายรวม ($selectedSender)",
                            style = MaterialTheme.typography.labelMedium,
                            color = Honey
                        )
                        Text(
                            "฿${formatter.format(totalAmount)}",
                            style = MaterialTheme.typography.headlineMedium,
                            fontWeight = FontWeight.Bold,
                            color = MaterialTheme.colorScheme.onPrimaryContainer
                        )
                        val avg = if (filtered.isNotEmpty()) totalAmount / filtered.size else 0.0
                        Text(
                            "${filtered.size} รายการ • เฉลี่ย ฿${formatter.format(avg)} / รายการ",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onPrimaryContainer.copy(alpha = 0.85f)
                        )
                    }
                }
            }

            if (monthlyBudget > 0.0) {
                item {
                    val ratio = (currentMonthSpent / monthlyBudget).toFloat().coerceIn(0f, 1f)
                    val pct = ((currentMonthSpent / monthlyBudget) * 100).toInt()
                    val remain = monthlyBudget - currentMonthSpent
                    val barColor = when {
                        pct >= 100 -> MaterialTheme.colorScheme.error
                        pct >= 80 -> Color(0xFFC07D2D)
                        else -> MaterialTheme.colorScheme.primary
                    }
                    Card(
                        modifier = Modifier.fillMaxWidth(),
                        shape = RoundedCornerShape(16.dp),
                        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface)
                    ) {
                        Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween
                            ) {
                                Text("งบประมาณเดือน $currentMonth", fontWeight = FontWeight.Bold)
                                Text("$pct%", fontWeight = FontWeight.Bold, color = barColor)
                            }
                            LinearProgressIndicator(
                                progress = { ratio },
                                modifier = Modifier.fillMaxWidth().height(9.dp).clip(RoundedCornerShape(99.dp)),
                                color = barColor
                            )
                            Text(
                                if (remain >= 0) "ใช้ไป ฿${formatter.format(currentMonthSpent)} • คงเหลือ ฿${formatter.format(remain)}"
                                else "เกินงบแล้ว ฿${formatter.format(-remain)} (งบ ฿${formatter.format(monthlyBudget)})",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }
                }
            }

            if (senderTotals.isNotEmpty()) {
                item {
                    Card(
                        modifier = Modifier.fillMaxWidth(),
                        shape = RoundedCornerShape(16.dp),
                        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface)
                    ) {
                        Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                            Text("สรุปตามผู้ส่ง (เทียบทุกคน)", fontWeight = FontWeight.Bold, style = MaterialTheme.typography.titleMedium)
                            senderTotals.forEach { (sender, amt) ->
                                val ratio = if (allTotalAmount > 0) (amt / allTotalAmount).toFloat() else 0f
                                Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                                    Row(
                                        modifier = Modifier.fillMaxWidth(),
                                        horizontalArrangement = Arrangement.SpaceBetween
                                    ) {
                                        Text(sender, fontWeight = if (selectedSender == sender) FontWeight.Bold else FontWeight.Medium)
                                        Text("฿${formatter.format(amt)} (${(ratio * 100).toInt()}%)", fontWeight = FontWeight.SemiBold)
                                    }
                                    LinearProgressIndicator(
                                        progress = { ratio },
                                        modifier = Modifier.fillMaxWidth().height(8.dp).clip(RoundedCornerShape(99.dp))
                                    )
                                }
                            }
                        }
                    }
                }
            }

            if (categoryTotals.isNotEmpty()) {
                item {
                    Card(
                        modifier = Modifier.fillMaxWidth(),
                        shape = RoundedCornerShape(16.dp),
                        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface)
                    ) {
                        Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                            Text("สรุปตามหมวดหมู่", fontWeight = FontWeight.Bold, style = MaterialTheme.typography.titleMedium)
                            categoryTotals.forEach { (cat, amt) ->
                                val ratio = if (totalAmount > 0) (amt / totalAmount).toFloat() else 0f
                                Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                                    Row(
                                        modifier = Modifier.fillMaxWidth(),
                                        horizontalArrangement = Arrangement.SpaceBetween
                                    ) {
                                        Text(cat, fontWeight = FontWeight.Medium)
                                        Text("฿${formatter.format(amt)} (${(ratio * 100).toInt()}%)", fontWeight = FontWeight.SemiBold)
                                    }
                                    LinearProgressIndicator(
                                        progress = { ratio },
                                        modifier = Modifier.fillMaxWidth().height(8.dp).clip(RoundedCornerShape(99.dp))
                                    )
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
fun EditExpenseDialog(
    item: ExpenseItem,
    onDismiss: () -> Unit,
    onSave: (ExpenseItem) -> Unit
) {
    var date by remember { mutableStateOf(item.date) }
    var time by remember { mutableStateOf(item.time) }
    var sender by remember { mutableStateOf(item.sender) }
    var bank by remember { mutableStateOf(item.bank) }
    var recipient by remember { mutableStateOf(item.recipient) }
    var amountText by remember { mutableStateOf(item.amount.toString()) }
    var category by remember { mutableStateOf(item.category) }
    var note by remember { mutableStateOf(item.note) }
    var catExpanded by remember { mutableStateOf(false) }

    val parsedAmount = amountText.toDoubleOrNull()
    val isValid = recipient.isNotBlank() && date.matches(Regex("\\d{4}-\\d{2}-\\d{2}")) && parsedAmount != null && parsedAmount > 0.0

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("แก้ไขรายการ", fontWeight = FontWeight.Bold) },
        text = {
            Column(
                modifier = Modifier.verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedTextField(
                        value = date,
                        onValueChange = { date = it },
                        label = { Text("วันที่ (YYYY-MM-DD)") },
                        modifier = Modifier.weight(1f),
                        singleLine = true
                    )
                    OutlinedTextField(
                        value = time,
                        onValueChange = { time = it },
                        label = { Text("เวลา") },
                        modifier = Modifier.weight(0.7f),
                        singleLine = true
                    )
                }
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedTextField(
                        value = sender,
                        onValueChange = { sender = it },
                        label = { Text("ผู้ส่ง") },
                        modifier = Modifier.weight(1f),
                        singleLine = true
                    )
                    OutlinedTextField(
                        value = bank,
                        onValueChange = { bank = it },
                        label = { Text("ธนาคาร") },
                        modifier = Modifier.weight(1f),
                        singleLine = true
                    )
                }
                OutlinedTextField(
                    value = recipient,
                    onValueChange = { recipient = it },
                    label = { Text("ผู้รับ / ร้านค้า") },
                    modifier = Modifier.fillMaxWidth(),
                    singleLine = true
                )
                OutlinedTextField(
                    value = amountText,
                    onValueChange = { amountText = it },
                    label = { Text("ยอดเงิน (บาท)") },
                    modifier = Modifier.fillMaxWidth(),
                    singleLine = true
                )
                Box {
                    OutlinedButton(
                        onClick = { catExpanded = true },
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Text("หมวดหมู่: $category")
                    }
                    DropdownMenu(expanded = catExpanded, onDismissRequest = { catExpanded = false }) {
                        EXPENSE_CATEGORIES.forEach { cat ->
                            DropdownMenuItem(
                                text = { Text(cat) },
                                onClick = {
                                    category = cat
                                    catExpanded = false
                                }
                            )
                        }
                    }
                }
                OutlinedTextField(
                    value = note,
                    onValueChange = { note = it },
                    label = { Text("หมายเหตุ") },
                    modifier = Modifier.fillMaxWidth(),
                    singleLine = true
                )
            }
        },
        confirmButton = {
            Button(
                enabled = isValid,
                onClick = {
                    onSave(
                        item.copy(
                            date = date.trim(),
                            time = time.trim(),
                            sender = sender.trim(),
                            bank = bank.trim(),
                            recipient = recipient.trim(),
                            amount = parsedAmount ?: item.amount,
                            category = category,
                            note = note.trim()
                        )
                    )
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

@Composable
fun AddExpenseTab(
    api: SlipApiClient,
    settings: SettingsStore,
    pendingSlipUri: Uri?,
    onClearSlipUri: () -> Unit,
    onSetSlipUri: (Uri) -> Unit,
    onSuccess: (String) -> Unit,
    onError: (String) -> Unit
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var quickText by remember { mutableStateOf("") }
    var slipNote by remember { mutableStateOf("") }
    var isSubmitting by remember { mutableStateOf(false) }

    val todayDate = remember { SimpleDateFormat("yyyy-MM-dd", Locale.US).format(Date()) }
    val nowTime = remember { SimpleDateFormat("HH:mm", Locale.US).format(Date()) }
    var manualRecipient by remember { mutableStateOf("") }
    var manualAmount by remember { mutableStateOf("") }
    var manualBank by remember { mutableStateOf("") }
    var manualCategory by remember { mutableStateOf(EXPENSE_CATEGORIES.first()) }
    var manualNote by remember { mutableStateOf("") }
    var catMenuExpanded by remember { mutableStateOf(false) }

    val imagePicker = rememberLauncherForActivityResult(ActivityResultContracts.GetContent()) { uri ->
        if (uri != null) onSetSlipUri(uri)
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        // Card 1: Slip OCR
        Card(
            modifier = Modifier.fillMaxWidth(),
            shape = RoundedCornerShape(16.dp),
            colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface)
        ) {
            Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Text("ส่งรูปสลิปธนาคาร (AI OCR)", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
                Text(
                    "เลือกรูปสลิปจากเครื่อง หรือกด Share จากแอปธนาคารมาที่ SlipTracker ได้เลย",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )

                OutlinedButton(
                    onClick = { imagePicker.launch("image/*") },
                    modifier = Modifier.fillMaxWidth(),
                    enabled = !isSubmitting
                ) {
                    Icon(Icons.Default.Image, contentDescription = null)
                    Spacer(Modifier.width(8.dp))
                    Text(if (pendingSlipUri == null) "เลือกรูปสลิปจากเครื่อง" else "เปลี่ยนรูปสลิป (เลือกแล้ว ✓)")
                }

                if (pendingSlipUri != null) {
                    OutlinedTextField(
                        value = slipNote,
                        onValueChange = { slipNote = it },
                        label = { Text("หมายเหตุเพิ่มเติม (ไม่บังคับ)") },
                        modifier = Modifier.fillMaxWidth(),
                        singleLine = true
                    )

                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
                        OutlinedButton(
                            onClick = onClearSlipUri,
                            enabled = !isSubmitting,
                            modifier = Modifier.weight(1f)
                        ) {
                            Text("ยกเลิก")
                        }
                        Button(
                            onClick = {
                                scope.launch {
                                    isSubmitting = true
                                    val result = runCatching {
                                        val bytes = context.contentResolver.openInputStream(pendingSlipUri)?.use { it.readBytes() }
                                            ?: error("อ่านไฟล์รูปไม่สำเร็จ")
                                        val mime = context.contentResolver.getType(pendingSlipUri) ?: "image/jpeg"
                                        val b64 = Base64.encodeToString(bytes, Base64.NO_WRAP)
                                        api.uploadSlipImage(b64, mime, slipNote.trim()).getOrThrow()
                                    }
                                    result
                                        .onSuccess {
                                            slipNote = ""
                                            onClearSlipUri()
                                            onSuccess(it)
                                        }
                                        .onFailure { onError("ส่งสลิปไม่สำเร็จ: ${it.message}") }
                                    isSubmitting = false
                                }
                            },
                            enabled = !isSubmitting,
                            modifier = Modifier.weight(2f)
                        ) {
                            Text(if (isSubmitting) "กำลังอ่านสลิป..." else "อ่านสลิป & บันทึก")
                        }
                    }
                }
            }
        }

        // Card 2: Quick AI Text
        Card(
            modifier = Modifier.fillMaxWidth(),
            shape = RoundedCornerShape(16.dp),
            colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface)
        ) {
            Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Text("บันทึกด่วนด้วยข้อความ (AI)", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
                OutlinedTextField(
                    value = quickText,
                    onValueChange = { quickText = it },
                    label = { Text("เช่น ค่าข้าว 50 หรือ เติมน้ำมัน 900 KBank") },
                    modifier = Modifier.fillMaxWidth(),
                    singleLine = true
                )
                Button(
                    onClick = {
                        if (quickText.isBlank()) return@Button
                        scope.launch {
                            isSubmitting = true
                            api.sendQuickExpense(quickText.trim())
                                .onSuccess {
                                    quickText = ""
                                    onSuccess(it)
                                }
                                .onFailure { onError("บันทึกไม่สำเร็จ: ${it.message}") }
                            isSubmitting = false
                        }
                    },
                    enabled = !isSubmitting && quickText.isNotBlank(),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Icon(Icons.Default.Send, contentDescription = null)
                    Spacer(Modifier.width(8.dp))
                    Text("ส่งให้ AI แยกข้อมูลและบันทึก")
                }
            }
        }

        // Card 3: Manual Entry
        Card(
            modifier = Modifier.fillMaxWidth(),
            shape = RoundedCornerShape(16.dp),
            colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface)
        ) {
            Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Text("กรอกรายการเอง (Manual)", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
                OutlinedTextField(
                    value = manualRecipient,
                    onValueChange = { manualRecipient = it },
                    label = { Text("ร้านค้า / รายการ *") },
                    modifier = Modifier.fillMaxWidth(),
                    singleLine = true
                )
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedTextField(
                        value = manualAmount,
                        onValueChange = { manualAmount = it },
                        label = { Text("ยอดเงิน (บาท) *") },
                        modifier = Modifier.weight(1f),
                        singleLine = true
                    )
                    OutlinedTextField(
                        value = manualBank,
                        onValueChange = { manualBank = it },
                        label = { Text("ธนาคาร/เงินสด") },
                        modifier = Modifier.weight(1f),
                        singleLine = true
                    )
                }
                Box {
                    OutlinedButton(
                        onClick = { catMenuExpanded = true },
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Text("หมวดหมู่: $manualCategory")
                    }
                    DropdownMenu(expanded = catMenuExpanded, onDismissRequest = { catMenuExpanded = false }) {
                        EXPENSE_CATEGORIES.forEach { cat ->
                            DropdownMenuItem(
                                text = { Text(cat) },
                                onClick = {
                                    manualCategory = cat
                                    catMenuExpanded = false
                                }
                            )
                        }
                    }
                }
                OutlinedTextField(
                    value = manualNote,
                    onValueChange = { manualNote = it },
                    label = { Text("หมายเหตุ") },
                    modifier = Modifier.fillMaxWidth(),
                    singleLine = true
                )
                val parsedManualAmt = manualAmount.toDoubleOrNull()
                Button(
                    onClick = {
                        if (parsedManualAmt == null || parsedManualAmt <= 0.0 || manualRecipient.isBlank()) return@Button
                        scope.launch {
                            isSubmitting = true
                            val item = ExpenseItem(
                                date = todayDate,
                                time = nowTime,
                                bank = manualBank.ifBlank { "เงินสด / ไม่ระบุ" },
                                recipient = manualRecipient.trim(),
                                amount = parsedManualAmt,
                                category = manualCategory,
                                note = manualNote.trim(),
                                sender = settings.senderName
                            )
                            api.createManualExpense(item)
                                .onSuccess {
                                    manualRecipient = ""
                                    manualAmount = ""
                                    manualBank = ""
                                    manualNote = ""
                                    onSuccess(it)
                                }
                                .onFailure { onError("บันทึกไม่สำเร็จ: ${it.message}") }
                            isSubmitting = false
                        }
                    },
                    enabled = !isSubmitting && manualRecipient.isNotBlank() && parsedManualAmt != null && parsedManualAmt > 0.0,
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Text("บันทึกรายการเอง")
                }
            }
        }
    }
}

@Composable
fun SettingsTab(
    settings: SettingsStore,
    api: SlipApiClient,
    availableUpdate: ReleaseUpdateInfo?,
    isCheckingUpdate: Boolean,
    onCheckUpdate: () -> Unit,
    onOpenUpdateDialog: () -> Unit,
    onSaved: (String) -> Unit,
    onError: (String) -> Unit
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var gasUrl by remember { mutableStateOf(settings.gasUrl) }
    var dashboardKey by remember { mutableStateOf(settings.dashboardKey) }
    var senderName by remember { mutableStateOf(settings.senderName) }
    var budgetInput by remember { mutableStateOf(if (settings.monthlyBudget > 0) settings.monthlyBudget.toInt().toString() else "") }
    var autoNotify by remember { mutableStateOf(settings.autoNotifyEnabled) }

    var isLoggedIn by remember { mutableStateOf(settings.authToken.isNotBlank()) }
    var isRegisterMode by remember { mutableStateOf(false) }
    var authEmail by remember { mutableStateOf("") }
    var authPassword by remember { mutableStateOf("") }
    var authInvite by remember { mutableStateOf("") }
    var isAuthBusy by remember { mutableStateOf(false) }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        // Server & Key Settings
        Card(
            modifier = Modifier.fillMaxWidth(),
            shape = RoundedCornerShape(16.dp),
            colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface)
        ) {
            Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Text("ตั้งค่าการเชื่อมต่อ & งบประมาณ", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)

                OutlinedTextField(
                    value = gasUrl,
                    onValueChange = { gasUrl = it },
                    label = { Text("Cloudflare Worker หรือ Apps Script URL") },
                    modifier = Modifier.fillMaxWidth(),
                    singleLine = true
                )
                OutlinedTextField(
                    value = dashboardKey,
                    onValueChange = { dashboardKey = it },
                    label = { Text("DASHBOARD_KEY (กรณีใช้รหัสลับ)") },
                    visualTransformation = PasswordVisualTransformation(),
                    modifier = Modifier.fillMaxWidth(),
                    singleLine = true
                )
                OutlinedTextField(
                    value = senderName,
                    onValueChange = { senderName = it },
                    label = { Text("ชื่อผู้ส่ง (เช่น ปาล์ม หรือ แฟน)") },
                    modifier = Modifier.fillMaxWidth(),
                    singleLine = true
                )
                OutlinedTextField(
                    value = budgetInput,
                    onValueChange = { budgetInput = it },
                    label = { Text("งบประมาณรายเดือน (บาท, ใส่ 0 เพื่อปิด)") },
                    modifier = Modifier.fillMaxWidth(),
                    singleLine = true
                )

                Button(
                    onClick = {
                        settings.gasUrl = gasUrl
                        settings.dashboardKey = dashboardKey
                        settings.senderName = senderName.ifBlank { "ปาล์ม" }
                        settings.autoNotifyEnabled = autoNotify
                        val budgetVal = budgetInput.toDoubleOrNull() ?: 0.0
                        scope.launch {
                            api.updateBudget(budgetVal)
                                .onSuccess { onSaved("บันทึกการตั้งค่าเรียบร้อยแล้ว") }
                                .onFailure { onSaved("บันทึกในเครื่องแล้ว (ซิงก์งบไม่สำเร็จ: ${it.message})") }
                        }
                    },
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Text("บันทึกการตั้งค่า")
                }
            }
        }

        // Cloud Multi-User Account Card
        Card(
            modifier = Modifier.fillMaxWidth(),
            shape = RoundedCornerShape(16.dp),
            colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface)
        ) {
            Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Text("บัญชี Cloud Workspace (Multi-User)", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)

                if (isLoggedIn) {
                    Text("Workspace: ${settings.workspaceName.ifBlank { "เชื่อมต่อแล้ว" }}", fontWeight = FontWeight.SemiBold)
                    if (settings.inviteCode.isNotBlank()) {
                        Text(
                            "รหัสเชิญสมาชิก: ${settings.inviteCode}",
                            color = MaterialTheme.colorScheme.primary,
                            fontWeight = FontWeight.Bold
                        )
                    }
                    OutlinedButton(
                        onClick = {
                            scope.launch {
                                api.logoutCloud()
                                isLoggedIn = false
                                onSaved("ออกจากระบบบัญชี Cloud แล้ว")
                            }
                        },
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Text("ออกจากระบบบัญชี Cloud")
                    }
                } else {
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        FilterChip(selected = !isRegisterMode, onClick = { isRegisterMode = false }, label = { Text("เข้าสู่ระบบ") })
                        FilterChip(selected = isRegisterMode, onClick = { isRegisterMode = true }, label = { Text("สมัครสมาชิก") })
                    }
                    OutlinedTextField(
                        value = authEmail,
                        onValueChange = { authEmail = it },
                        label = { Text("อีเมล") },
                        modifier = Modifier.fillMaxWidth(),
                        singleLine = true
                    )
                    OutlinedTextField(
                        value = authPassword,
                        onValueChange = { authPassword = it },
                        label = { Text("รหัสผ่าน") },
                        visualTransformation = PasswordVisualTransformation(),
                        modifier = Modifier.fillMaxWidth(),
                        singleLine = true
                    )
                    if (isRegisterMode) {
                        OutlinedTextField(
                            value = authInvite,
                            onValueChange = { authInvite = it },
                            label = { Text("รหัสเชิญ Workspace (เว้นว่างถ้าสร้างใหม่)") },
                            modifier = Modifier.fillMaxWidth(),
                            singleLine = true
                        )
                    }
                    Button(
                        enabled = !isAuthBusy && authEmail.isNotBlank() && authPassword.length >= 6,
                        onClick = {
                            settings.gasUrl = gasUrl
                            scope.launch {
                                isAuthBusy = true
                                val res = if (isRegisterMode) {
                                    api.registerCloud(authEmail, authPassword, senderName.ifBlank { "ปาล์ม" }, authInvite)
                                } else {
                                    api.loginCloud(authEmail, authPassword)
                                }
                                res
                                    .onSuccess { msg ->
                                        isLoggedIn = true
                                        senderName = settings.senderName
                                        budgetInput = if (settings.monthlyBudget > 0) settings.monthlyBudget.toInt().toString() else ""
                                        authPassword = ""
                                        onSaved(msg)
                                    }
                                    .onFailure { onError("เข้าสู่ระบบไม่สำเร็จ: ${it.message}") }
                                isAuthBusy = false
                            }
                        },
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Text(if (isAuthBusy) "กำลังเชื่อมต่อ..." else if (isRegisterMode) "สมัครและเชื่อมต่อ" else "เข้าสู่ระบบ Cloud")
                    }
                }
            }
        }

        // Bank Notification Listener
        Card(
            modifier = Modifier.fillMaxWidth(),
            shape = RoundedCornerShape(16.dp),
            colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface)
        ) {
            Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text("ดักอ่านแจ้งเตือนธนาคารอัตโนมัติ", fontWeight = FontWeight.SemiBold)
                        Text(
                            "อ่าน Notification เงินออกของ KBank, SCB, KTB, BBL, TrueMoney",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                    Switch(
                        checked = autoNotify,
                        onCheckedChange = {
                            autoNotify = it
                            settings.autoNotifyEnabled = it
                        }
                    )
                }

                OutlinedButton(
                    onClick = {
                        context.startActivity(Intent(Settings.ACTION_NOTIFICATION_LISTENER_SETTINGS))
                    },
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Text("เปิดสิทธิ์ Notification Access ในเครื่อง")
                }
            }
        }

        // In-App Auto-Update Card
        Card(
            modifier = Modifier.fillMaxWidth(),
            shape = RoundedCornerShape(16.dp),
            colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface)
        ) {
            Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            "อัปเดตแอป (In-App Update)",
                            style = MaterialTheme.typography.titleMedium,
                            fontWeight = FontWeight.Bold
                        )
                        Text(
                            "เวอร์ชันปัจจุบัน: v${BuildConfig.VERSION_NAME} (Build ${BuildConfig.VERSION_CODE})",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                    Icon(
                        Icons.Default.SystemUpdate,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.primary
                    )
                }

                if (availableUpdate != null) {
                    Surface(
                        color = MaterialTheme.colorScheme.secondaryContainer,
                        shape = RoundedCornerShape(10.dp),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Text(
                            "พบเวอร์ชันใหม่ v${availableUpdate.versionName} พร้อมติดตั้งทับแอปเดิมได้เลย",
                            modifier = Modifier.padding(10.dp),
                            style = MaterialTheme.typography.bodySmall,
                            fontWeight = FontWeight.SemiBold,
                            color = MaterialTheme.colorScheme.onSecondaryContainer
                        )
                    }
                    Button(
                        onClick = onOpenUpdateDialog,
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Text("อัปเดตเป็น v${availableUpdate.versionName}")
                    }
                }

                OutlinedButton(
                    enabled = !isCheckingUpdate,
                    onClick = onCheckUpdate,
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Text(if (isCheckingUpdate) "กำลังตรวจสอบเวอร์ชันล่าสุด..." else "ตรวจสอบอัปเดตตอนนี้")
                }
            }
        }
    }
}

@Composable
fun AppUpdateDialog(
    info: ReleaseUpdateInfo,
    onDismiss: () -> Unit,
    onError: (String) -> Unit
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var isDownloading by remember { mutableStateOf(false) }
    var downloadProgress by remember { mutableIntStateOf(0) }
    var downloadedApk by remember { mutableStateOf<File?>(null) }
    var needsInstallPermission by remember { mutableStateOf(false) }

    fun proceedInstall(apkFile: File) {
        if (AppUpdater.canInstallPackages(context)) {
            needsInstallPermission = false
            AppUpdater.launchInstaller(context, apkFile)
        } else {
            needsInstallPermission = true
        }
    }

    val sizeText = if (info.apkSizeBytes > 0) {
        String.format(Locale.US, " (%.1f MB)", info.apkSizeBytes / (1024.0 * 1024.0))
    } else {
        ""
    }

    AlertDialog(
        onDismissRequest = { if (!isDownloading) onDismiss() },
        icon = { Icon(Icons.Default.SystemUpdate, contentDescription = null) },
        title = { Text("มีอัปเดตใหม่ v${info.versionName}", fontWeight = FontWeight.Bold) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Text(
                    "เวอร์ชันปัจจุบัน v${BuildConfig.VERSION_NAME} → v${info.versionName}$sizeText",
                    style = MaterialTheme.typography.bodyMedium,
                    fontWeight = FontWeight.SemiBold,
                    color = MaterialTheme.colorScheme.primary
                )

                Surface(
                    color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.55f),
                    shape = RoundedCornerShape(10.dp),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Text(
                        info.releaseNotes,
                        modifier = Modifier.padding(10.dp),
                        style = MaterialTheme.typography.bodySmall,
                        maxLines = 8,
                        overflow = TextOverflow.Ellipsis
                    )
                }

                if (isDownloading) {
                    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        LinearProgressIndicator(
                            progress = { (downloadProgress / 100f).coerceIn(0f, 1f) },
                            modifier = Modifier.fillMaxWidth()
                        )
                        Text(
                            "กำลังดาวน์โหลดไฟล์อัปเดต... $downloadProgress%",
                            style = MaterialTheme.typography.labelMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                } else if (needsInstallPermission && downloadedApk != null) {
                    Surface(
                        color = MaterialTheme.colorScheme.secondaryContainer,
                        shape = RoundedCornerShape(10.dp),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Text(
                            "ดาวน์โหลดเสร็จแล้ว! กรุณากด 'เปิดสิทธิ์ติดตั้งแอป' เพื่อให้ SlipTracker อัปเดตทับแอปเดิมได้ (ตั้งค่าแค่ครั้งแรกครั้งเดียว) แล้วกดย้อนกลับมาแตะ 'ติดตั้งเลย'",
                            modifier = Modifier.padding(10.dp),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSecondaryContainer
                        )
                    }
                }
            }
        },
        confirmButton = {
            when {
                isDownloading -> {
                    Button(onClick = {}, enabled = false) {
                        Text("กำลังโหลด...")
                    }
                }
                needsInstallPermission && downloadedApk != null -> {
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        OutlinedButton(onClick = { AppUpdater.openUnknownSourcesSettings(context) }) {
                            Text("เปิดสิทธิ์ติดตั้งแอป")
                        }
                        Button(onClick = { proceedInstall(downloadedApk!!) }) {
                            Text("ติดตั้งเลย")
                        }
                    }
                }
                downloadedApk != null -> {
                    Button(onClick = { proceedInstall(downloadedApk!!) }) {
                        Text("ติดตั้งเลย")
                    }
                }
                else -> {
                    Button(
                        onClick = {
                            scope.launch {
                                isDownloading = true
                                downloadProgress = 0
                                AppUpdater.downloadApk(context, info) { pct ->
                                    downloadProgress = pct
                                }.onSuccess { apkFile ->
                                    downloadedApk = apkFile
                                    isDownloading = false
                                    proceedInstall(apkFile)
                                }.onFailure { err ->
                                    isDownloading = false
                                    onError("ดาวน์โหลดอัปเดตไม่สำเร็จ: ${err.message}")
                                }
                            }
                        }
                    ) {
                        Text("อัปเดตเลย")
                    }
                }
            }
        },
        dismissButton = {
            if (!isDownloading) {
                TextButton(onClick = onDismiss) {
                    Text("ไว้ทีหลัง")
                }
            }
        }
    )
}

