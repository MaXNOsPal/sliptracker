package com.sliptracker.app.data

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONObject
import java.net.URLEncoder
import java.util.concurrent.TimeUnit

class SlipApiClient(private val settings: SettingsStore) {
    private val client = OkHttpClient.Builder()
        .followRedirects(true)
        .followSslRedirects(true)
        .connectTimeout(30, TimeUnit.SECONDS)
        .readTimeout(60, TimeUnit.SECONDS)
        .build()

    private val plainTextMedia = "text/plain; charset=utf-8".toMediaType()
    private val jsonMedia = "application/json; charset=utf-8".toMediaType()

    private fun isAppsScript(url: String): Boolean =
        url.contains("script.google.com", ignoreCase = true) ||
            url.contains("googleusercontent.com", ignoreCase = true)

    private fun applyAuthHeaders(builder: Request.Builder, baseUrl: String): Request.Builder {
        val token = settings.authToken
        if (token.isNotBlank()) {
            builder.header("Authorization", "Bearer $token")
        } else if (!isAppsScript(baseUrl) && settings.dashboardKey.isNotBlank()) {
            builder.header("X-Dashboard-Key", settings.dashboardKey)
        }
        return builder
    }

    suspend fun fetchExpenses(): Result<List<ExpenseItem>> = withContext(Dispatchers.IO) {
        runCatching {
            val baseUrl = settings.gasUrl.trimEnd('/')
            require(baseUrl.isNotBlank()) { "กรุณาตั้งค่า URL ในหน้าตั้งค่า" }

            val targetUrl = if (isAppsScript(baseUrl)) {
                val sep = if (baseUrl.contains("?")) "&" else "?"
                val encodedKey = URLEncoder.encode(settings.dashboardKey, "UTF-8")
                "$baseUrl${sep}key=$encodedKey"
            } else {
                "$baseUrl/expenses"
            }

            val request = applyAuthHeaders(Request.Builder().url(targetUrl).get(), baseUrl).build()

            client.newCall(request).execute().use { response ->
                val body = response.body?.string().orEmpty()
                val json = runCatching { JSONObject(body) }.getOrNull()
                if (!response.isSuccessful) {
                    error(json?.optString("error")?.ifBlank { null } ?: "HTTP ${response.code}: $body")
                }
                if (json == null) error("รูปแบบข้อมูลจากเซิร์ฟเวอร์ไม่ถูกต้อง")
                if (json.has("error")) error(json.getString("error"))

                json.optJSONObject("workspace")?.let { ws ->
                    ws.optString("name", "").takeIf { it.isNotBlank() }?.let { settings.workspaceName = it }
                    ws.optString("invite_code", "").takeIf { it.isNotBlank() }?.let { settings.inviteCode = it }
                    if (ws.has("monthly_budget")) {
                        settings.monthlyBudget = ws.optDouble("monthly_budget", 0.0)
                    }
                }

                val arr = json.optJSONArray("data") ?: return@runCatching emptyList()
                buildList {
                    for (i in 0 until arr.length()) {
                        val o = arr.getJSONObject(i)
                        add(
                            ExpenseItem(
                                row = o.optInt("row", 0),
                                date = o.optString("date", ""),
                                time = o.optString("time", ""),
                                bank = o.optString("bank", ""),
                                recipient = o.optString("recipient", ""),
                                amount = o.optDouble("amount", 0.0),
                                category = o.optString("category", "อื่นๆ"),
                                note = o.optString("note", ""),
                                sender = o.optString("sender", "ไม่ระบุผู้ส่ง").ifBlank { "ไม่ระบุผู้ส่ง" }
                            )
                        )
                    }
                }.sortedByDescending { "${it.date} ${it.time}" }
            }
        }
    }

    suspend fun loginCloud(email: String, password: String): Result<String> = withContext(Dispatchers.IO) {
        runCatching {
            val baseUrl = settings.gasUrl.trimEnd('/')
            require(baseUrl.isNotBlank() && !isAppsScript(baseUrl)) { "กรุณาใส่ Cloudflare Worker API URL ก่อนเข้าสู่ระบบ" }
            val payload = JSONObject().apply {
                put("email", email.trim())
                put("password", password)
            }
            val request = Request.Builder()
                .url("$baseUrl/auth/login")
                .post(payload.toString().toRequestBody(jsonMedia))
                .build()
            handleAuthResponse(request)
        }
    }

    suspend fun registerCloud(
        email: String,
        password: String,
        name: String,
        inviteCode: String
    ): Result<String> = withContext(Dispatchers.IO) {
        runCatching {
            val baseUrl = settings.gasUrl.trimEnd('/')
            require(baseUrl.isNotBlank() && !isAppsScript(baseUrl)) { "กรุณาใส่ Cloudflare Worker API URL ก่อนสมัครสมาชิก" }
            val payload = JSONObject().apply {
                put("email", email.trim())
                put("password", password)
                put("name", name.trim())
                if (inviteCode.isNotBlank()) put("invite_code", inviteCode.trim().uppercase())
            }
            val request = Request.Builder()
                .url("$baseUrl/auth/register")
                .post(payload.toString().toRequestBody(jsonMedia))
                .build()
            handleAuthResponse(request)
        }
    }

    private fun handleAuthResponse(request: Request): String {
        client.newCall(request).execute().use { response ->
            val body = response.body?.string().orEmpty()
            val json = runCatching { JSONObject(body) }.getOrNull()
            if (!response.isSuccessful) {
                error(json?.optString("error")?.ifBlank { null } ?: "HTTP ${response.code}")
            }
            requireNotNull(json) { "รูปแบบข้อมูลไม่ถูกต้อง" }
            if (json.has("error")) error(json.getString("error"))

            settings.authToken = json.optString("token", "")
            json.optJSONObject("user")?.optString("name", "")?.takeIf { it.isNotBlank() }?.let {
                settings.senderName = it
            }
            json.optJSONObject("workspace")?.let { ws ->
                settings.workspaceName = ws.optString("name", "บัญชีครอบครัว")
                settings.inviteCode = ws.optString("invite_code", "")
                if (ws.has("monthly_budget")) settings.monthlyBudget = ws.optDouble("monthly_budget", 0.0)
            }
            return "เชื่อมต่อบัญชี ${settings.senderName} สำเร็จ"
        }
    }

    suspend fun logoutCloud(): Result<Unit> = withContext(Dispatchers.IO) {
        runCatching {
            val baseUrl = settings.gasUrl.trimEnd('/')
            if (baseUrl.isNotBlank() && !isAppsScript(baseUrl) && settings.authToken.isNotBlank()) {
                val request = applyAuthHeaders(
                    Request.Builder().url("$baseUrl/auth/logout").post("{}".toRequestBody(jsonMedia)),
                    baseUrl
                ).build()
                runCatching { client.newCall(request).execute().close() }
            }
            settings.clearSession()
        }
    }

    suspend fun updateBudget(amount: Double): Result<Unit> = withContext(Dispatchers.IO) {
        runCatching {
            val baseUrl = settings.gasUrl.trimEnd('/')
            settings.monthlyBudget = amount.coerceAtLeast(0.0)
            if (baseUrl.isNotBlank() && !isAppsScript(baseUrl)) {
                val payload = JSONObject().put("monthly_budget", settings.monthlyBudget)
                val request = applyAuthHeaders(
                    Request.Builder().url("$baseUrl/workspace/budget").put(payload.toString().toRequestBody(jsonMedia)),
                    baseUrl
                ).build()
                client.newCall(request).execute().use { response ->
                    if (!response.isSuccessful) {
                        val body = response.body?.string().orEmpty()
                        val err = runCatching { JSONObject(body).optString("error") }.getOrNull()
                        error(err?.ifBlank { null } ?: "HTTP ${response.code}")
                    }
                }
            }
        }
    }

    suspend fun createManualExpense(item: ExpenseItem): Result<String> {
        val baseUrl = settings.gasUrl.trimEnd('/')
        if (isAppsScript(baseUrl)) {
            return sendQuickExpense("${item.recipient} ${item.amount} บาท ${item.bank} ${item.note}".trim())
        }
        return postAction(
            JSONObject().apply {
                put("action", "create_expense")
                put("sender", item.sender.ifBlank { settings.senderName })
                put("data", JSONObject().apply {
                    put("date", item.date)
                    put("time", item.time)
                    put("bank", item.bank)
                    put("recipient", item.recipient)
                    put("amount", item.amount)
                    put("category", item.category)
                    put("note", item.note)
                    put("sender", item.sender.ifBlank { settings.senderName })
                })
            },
            path = "/expenses"
        ).map { it.optString("message", "บันทึกรายการเรียบร้อยแล้ว") }
    }

    suspend fun updateExpense(item: ExpenseItem): Result<Unit> = postAction(
        JSONObject().apply {
            put("action", "update_expense")
            put("row", item.row)
            put("data", JSONObject().apply {
                put("date", item.date)
                put("time", item.time)
                put("bank", item.bank)
                put("recipient", item.recipient)
                put("amount", item.amount)
                put("category", item.category)
                put("note", item.note)
                put("sender", item.sender)
            })
        }
    ).map { }

    suspend fun deleteExpense(row: Int): Result<Unit> = postAction(
        JSONObject().apply {
            put("action", "delete_expense")
            put("row", row)
        }
    ).map { }

    suspend fun sendQuickExpense(text: String): Result<String> = postAction(
        JSONObject().apply {
            put("action", "app_quick_expense")
            put("text", text)
            put("sender", settings.senderName)
        },
        path = "/expenses/quick"
    ).map { it.optString("message", "บันทึกรายการเรียบร้อยแล้ว") }

    suspend fun uploadSlipImage(base64: String, mimeType: String, note: String): Result<String> = postAction(
        JSONObject().apply {
            put("action", "app_upload_slip")
            put("imageBase64", base64)
            put("mimeType", mimeType)
            put("caption", note)
            put("sender", settings.senderName)
        },
        path = "/expenses/slip"
    ).map { it.optString("message", "อ่านสลิปและบันทึกเรียบร้อยแล้ว") }

    private suspend fun postAction(payload: JSONObject, path: String = ""): Result<JSONObject> = withContext(Dispatchers.IO) {
        runCatching {
            val baseUrl = settings.gasUrl.trimEnd('/')
            require(baseUrl.isNotBlank()) { "กรุณาตั้งค่า URL ในหน้าตั้งค่า" }
            val legacyGas = isAppsScript(baseUrl)
            if (legacyGas && settings.dashboardKey.isNotBlank()) {
                payload.put("key", settings.dashboardKey)
            }

            val url = if (legacyGas || path.isBlank()) baseUrl else "$baseUrl$path"
            val mediaType = if (legacyGas) plainTextMedia else jsonMedia
            val request = applyAuthHeaders(
                Request.Builder().url(url).post(payload.toString().toRequestBody(mediaType)),
                baseUrl
            ).build()

            client.newCall(request).execute().use { response ->
                val body = response.body?.string().orEmpty()
                val json = runCatching { JSONObject(body) }.getOrNull()
                if (!response.isSuccessful) {
                    error(json?.optString("error")?.ifBlank { null } ?: "HTTP ${response.code}: $body")
                }
                requireNotNull(json) { "รูปแบบข้อมูลไม่ถูกต้อง" }
                if (json.has("error")) error(json.getString("error"))
                json
            }
        }
    }
}
