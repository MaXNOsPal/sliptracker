package com.sliptracker.app.service

import android.app.Notification
import android.service.notification.NotificationListenerService
import android.service.notification.StatusBarNotification
import com.sliptracker.app.data.SettingsStore
import com.sliptracker.app.data.SlipApiClient
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch

class BankNotificationListenerService : NotificationListenerService() {

    private val serviceScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val recentHashes = ArrayDeque<String>()

    private val bankPackages = mapOf(
        "com.kasikorn.retail.mbanking.wap" to "KBank",
        "com.scb.phone" to "SCB",
        "ktbcs.netbank" to "Krungthai",
        "com.bbl.mobilebanking" to "Bangkok Bank",
        "com.krungsri.kma" to "Krungsri",
        "com.ttbbank.oneapp" to "ttb",
        "th.co.truemoney.wallet" to "TrueMoney"
    )

    private val outgoingKeywords = listOf("โอนเงิน", "ชำระ", "จ่ายเงิน", "หักบัญชี", "ถอนเงิน", "ใช้จ่าย")
    private val incomingKeywords = listOf("เงินเข้า", "ได้รับเงิน", "รับโอน")

    override fun onNotificationPosted(sbn: StatusBarNotification?) {
        if (sbn == null) return
        val settings = SettingsStore(applicationContext)
        if (!settings.autoNotifyEnabled) return

        val bankName = bankPackages[sbn.packageName] ?: return
        val extras = sbn.notification.extras
        val title = extras.getCharSequence(Notification.EXTRA_TITLE)?.toString().orEmpty()
        val text = extras.getCharSequence(Notification.EXTRA_TEXT)?.toString().orEmpty()
        val combined = "$title $text".trim()
        if (combined.isBlank()) return

        // ข้ามแจ้งเตือนเงินเข้าหรือข้อความที่ไม่ใช่รายจ่าย
        if (incomingKeywords.any { combined.contains(it) }) return
        if (outgoingKeywords.none { combined.contains(it) }) return
        if (!combined.contains("บาท") && !Regex("""\d+(\.\d{1,2})?""").containsMatchIn(combined)) return

        val dedupKey = "$bankName|$combined|${sbn.postTime / 60_000}"
        synchronized(recentHashes) {
            if (recentHashes.contains(dedupKey)) return
            recentHashes.addLast(dedupKey)
            if (recentHashes.size > 50) recentHashes.removeFirst()
        }

        val api = SlipApiClient(settings)
        serviceScope.launch {
            api.sendQuickExpense("[$bankName Notification] $combined")
        }
    }

    override fun onDestroy() {
        super.onDestroy()
        serviceScope.cancel()
    }
}
