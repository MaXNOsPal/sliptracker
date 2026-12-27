const CATEGORIES = [
  "อาหารและเครื่องดื่ม",
  "เดินทาง",
  "ช้อปปิ้ง",
  "บิลและสาธารณูปโภค",
  "โอนให้บุคคล",
  "สุขภาพ",
  "อื่นๆ"
];

class HttpError extends Error {
  constructor(message, status = 400) {
    super(message);
    this.status = status;
  }
}

function getCorsHeaders(request, env) {
  const configured = (env.ALLOWED_ORIGIN || "*").trim();
  const reqOrigin = request.headers.get("Origin") || "";
  let allowOrigin = "*";

  if (configured !== "*") {
    const allowed = configured.split(",").map(s => s.trim()).filter(Boolean);
    allowOrigin = allowed.includes(reqOrigin) ? reqOrigin : (allowed[0] || "*");
  }

  return {
    "Access-Control-Allow-Origin": allowOrigin,
    "Access-Control-Allow-Methods": "GET, POST, PUT, DELETE, OPTIONS",
    "Access-Control-Allow-Headers": "Content-Type, Authorization, X-Dashboard-Key",
    "Vary": "Origin"
  };
}

function jsonResponse(request, env, data, status = 200) {
  return new Response(JSON.stringify(data), {
    status,
    headers: {
      "Content-Type": "application/json; charset=utf-8",
      ...getCorsHeaders(request, env)
    }
  });
}

function getBangkokDateTime() {
  const now = new Date();
  const fmt = new Intl.DateTimeFormat("en-CA", {
    timeZone: "Asia/Bangkok",
    year: "numeric",
    month: "2-digit",
    day: "2-digit",
    hour: "2-digit",
    minute: "2-digit",
    hour12: false
  });
  const parts = Object.fromEntries(fmt.formatToParts(now).map(p => [p.type, p.value]));
  const dateStr = `${parts.year}-${parts.month}-${parts.day}`;
  const timeStr = `${parts.hour === "24" ? "00" : parts.hour}:${parts.minute}`;
  return { dateStr, timeStr };
}

function normalizeTime(val) {
  const s = String(val || "").trim();
  const m = s.match(/^(\d{1,2}):(\d{2})/);
  return m ? `${m[1].padStart(2, "0")}:${m[2]}` : s;
}

function makeDedupKey(date, time, amount, recipient) {
  const d = String(date || "").trim();
  const t = normalizeTime(time);
  const a = (Number(amount) || 0).toFixed(2);
  const r = String(recipient || "").trim().toLowerCase().replace(/\s+/g, "");
  return `${d}|${t}|${a}|${r}`;
}

function bytesToHex(bytes) {
  return Array.from(bytes).map(b => b.toString(16).padStart(2, "0")).join("");
}

function hexToBytes(hex) {
  const out = new Uint8Array(hex.length / 2);
  for (let i = 0; i < out.length; i++) {
    out[i] = parseInt(hex.slice(i * 2, i * 2 + 2), 16);
  }
  return out;
}

function timingSafeEqualStr(a, b) {
  const enc = new TextEncoder();
  const ba = enc.encode(String(a || ""));
  const bb = enc.encode(String(b || ""));
  if (ba.length !== bb.length) return false;
  let diff = 0;
  for (let i = 0; i < ba.length; i++) diff |= ba[i] ^ bb[i];
  return diff === 0;
}

async function hashPassword(password) {
  const salt = crypto.getRandomValues(new Uint8Array(16));
  const keyMaterial = await crypto.subtle.importKey(
    "raw",
    new TextEncoder().encode(password),
    "PBKDF2",
    false,
    ["deriveBits"]
  );
  const bits = await crypto.subtle.deriveBits(
    { name: "PBKDF2", salt, iterations: 100000, hash: "SHA-256" },
    keyMaterial,
    256
  );
  return `pbkdf2$${bytesToHex(salt)}$${bytesToHex(new Uint8Array(bits))}`;
}

async function verifyPassword(password, storedHash) {
  if (!storedHash) return { valid: false, needsRehash: false };

  if (storedHash.startsWith("pbkdf2$")) {
    const parts = storedHash.split("$");
    if (parts.length !== 3) return { valid: false, needsRehash: false };
    const salt = hexToBytes(parts[1]);
    const expectedHex = parts[2];
    const keyMaterial = await crypto.subtle.importKey(
      "raw",
      new TextEncoder().encode(password),
      "PBKDF2",
      false,
      ["deriveBits"]
    );
    const bits = await crypto.subtle.deriveBits(
      { name: "PBKDF2", salt, iterations: 100000, hash: "SHA-256" },
      keyMaterial,
      256
    );
    const actualHex = bytesToHex(new Uint8Array(bits));
    return { valid: timingSafeEqualStr(actualHex, expectedHex), needsRehash: false };
  }

  // Legacy SHA-256 fallback (auto-migrated to PBKDF2 on successful login)
  const legacyData = new TextEncoder().encode(`sliptracker-salt-v1:${password}`);
  const digest = await crypto.subtle.digest("SHA-256", legacyData);
  const legacyHex = bytesToHex(new Uint8Array(digest));
  return { valid: timingSafeEqualStr(legacyHex, storedHash), needsRehash: true };
}

function randomCode(len = 6) {
  const chars = "ABCDEFGHJKLMNPQRSTUVWXYZ23456789";
  let out = "";
  const bytes = crypto.getRandomValues(new Uint8Array(len));
  for (let i = 0; i < len; i++) out += chars[bytes[i] % chars.length];
  return out;
}

function arrayBufferToBase64(buf) {
  const bytes = new Uint8Array(buf);
  const chunkSize = 0x8000;
  const parts = [];
  for (let i = 0; i < bytes.length; i += chunkSize) {
    parts.push(String.fromCharCode(...bytes.subarray(i, i + chunkSize)));
  }
  return btoa(parts.join(""));
}

function validateExpenseFields(d) {
  const date = String(d.date || "").trim();
  const time = normalizeTime(d.time || "");
  const recipient = String(d.recipient || "").trim();
  const amount = Number(d.amount);

  if (!/^\d{4}-\d{2}-\d{2}$/.test(date)) {
    throw new HttpError("รูปแบบวันที่ไม่ถูกต้อง (ต้องเป็น YYYY-MM-DD)", 400);
  }
  if (!recipient) {
    throw new HttpError("กรุณาระบุชื่อผู้รับหรือร้านค้า", 400);
  }
  if (!Number.isFinite(amount) || amount <= 0) {
    throw new HttpError("ยอดเงินต้องเป็นตัวเลขที่มากกว่า 0", 400);
  }

  return {
    date,
    time: time || "00:00",
    bank: String(d.bank || "").trim(),
    recipient,
    amount,
    category: String(d.category || "อื่นๆ").trim() || "อื่นๆ",
    note: String(d.note || "").trim(),
    sender: String(d.sender || "").trim()
  };
}

async function ensureDefaultWorkspace(env, workspaceId) {
  const existing = await env.DB.prepare("SELECT id, name, invite_code, monthly_budget FROM workspaces WHERE id = ?")
    .bind(workspaceId).first();
  if (existing) return existing;

  const inviteCode = randomCode(6);
  await env.DB.prepare("INSERT OR IGNORE INTO workspaces (id, name, invite_code, monthly_budget) VALUES (?, ?, ?, 0)")
    .bind(workspaceId, "บัญชีครอบครัว", inviteCode).run();
  return await env.DB.prepare("SELECT id, name, invite_code, monthly_budget FROM workspaces WHERE id = ?")
    .bind(workspaceId).first();
}

async function authenticateRequest(request, env, bodyObj = null) {
  // 1. Bearer Token (Multi-User Auth)
  const authHeader = request.headers.get("Authorization") || "";
  if (authHeader.startsWith("Bearer ")) {
    const token = authHeader.slice(7).trim();
    if (!token) throw new HttpError("ไม่พบ Token สำหรับยืนยันตัวตน", 401);

    const session = await env.DB.prepare(
      `SELECT s.user_id, s.workspace_id, u.name, u.email, w.name AS workspace_name, w.invite_code, COALESCE(w.monthly_budget, 0) AS monthly_budget
       FROM sessions s
       JOIN users u ON s.user_id = u.id
       LEFT JOIN workspaces w ON s.workspace_id = w.id
       WHERE s.token = ? AND s.expires_at > datetime('now')`
    ).bind(token).first();

    if (!session) throw new HttpError("Session หมดอายุหรือไม่ถูกต้อง กรุณาเข้าสู่ระบบใหม่", 401);
    return {
      mode: "bearer",
      token,
      userId: session.user_id,
      workspaceId: session.workspace_id,
      senderName: session.name,
      email: session.email,
      workspaceName: session.workspace_name || "Workspace",
      inviteCode: session.invite_code || "",
      monthlyBudget: Number(session.monthly_budget) || 0
    };
  }

  // 2. Dashboard Key (or explicit private couple/family direct mode when DASHBOARD_KEY is not set)
  const configuredKey = (env.DASHBOARD_KEY || "").trim();
  const allowDirectFamily = String(env.ALLOW_DIRECT_FAMILY_ACCESS || "").toLowerCase() === "true";

  if (!configuredKey) {
    if (allowDirectFamily) {
      const workspaceId = env.DEFAULT_WORKSPACE_ID || "default-family";
      const ws = await ensureDefaultWorkspace(env, workspaceId);
      return {
        mode: "direct",
        token: null,
        userId: null,
        workspaceId,
        senderName: (bodyObj && bodyObj.sender) || "",
        email: "",
        workspaceName: (ws && ws.name) || "บัญชีครอบครัว (ปาล์ม & แฟน)",
        inviteCode: (ws && ws.invite_code) || "",
        monthlyBudget: Number(ws && ws.monthly_budget) || 0
      };
    }
    throw new HttpError("เซิร์ฟเวอร์ยังไม่ได้ตั้งค่า DASHBOARD_KEY หรือกรุณาเข้าสู่ระบบด้วยบัญชีผู้ใช้", 401);
  }

  const url = new URL(request.url);
  const key = (
    request.headers.get("X-Dashboard-Key") ||
    (bodyObj && bodyObj.key) ||
    url.searchParams.get("key") ||
    ""
  ).trim();

  if (key && timingSafeEqualStr(key, configuredKey)) {
    const workspaceId = env.DEFAULT_WORKSPACE_ID || "default-family";
    const ws = await ensureDefaultWorkspace(env, workspaceId);
    return {
      mode: "key",
      token: null,
      userId: null,
      workspaceId,
      senderName: (bodyObj && bodyObj.sender) || "",
      email: "",
      workspaceName: (ws && ws.name) || "บัญชีครอบครัว",
      inviteCode: (ws && ws.invite_code) || "",
      monthlyBudget: Number(ws && ws.monthly_budget) || 0
    };
  }

  throw new HttpError("รหัสลับหรือ Token ไม่ถูกต้อง", 401);
}

async function extractExpenseWithGemini(env, input) {
  if (!env.GEMINI_API_KEY) {
    throw new HttpError("ยังไม่ได้ตั้งค่า GEMINI_API_KEY บนเซิร์ฟเวอร์", 500);
  }

  const { dateStr, timeStr } = getBangkokDateTime();
  const extraContext = input.type === "text"
    ? `ข้อความจากผู้ใช้: "${input.text}"`
    : `คำอธิบายเพิ่มเติมจากผู้ใช้: "${input.caption || ""}"`;

  const prompt = `คุณคือผู้ช่วยบันทึกรายจ่ายของประเทศไทย
วันและเวลาปัจจุบันในไทยคือ: ${dateStr} เวลา ${timeStr}
จงวิเคราะห์ข้อมูลที่ได้รับ (อาจเป็นรูปสลิป/ใบเสร็จ, เสียงพูดภาษาไทย, หรือข้อความสั้นๆ เช่น "ค่าข้าว 50") แล้วตอบกลับเป็น JSON ตามโครงสร้างต่อไปนี้เท่านั้น:
{
  "is_expense": true หรือ false (true หากเป็นสลิป/ใบเสร็จ หรือเป็นการแจ้งรายจ่ายที่มีจำนวนเงิน, false หากเป็นรูปอื่นหรือข้อความพูดคุยทั่วไป),
  "date": "YYYY-MM-DD" (แปลง พ.ศ. เป็น ค.ศ. เสมอ; หากไม่ได้ระบุวันที่ ให้ใช้วันที่ปัจจุบันคือ ${dateStr}),
  "time": "HH:mm" (เวลา 24 ชม.; หากไม่ได้ระบุเวลา ให้ใช้เวลาปัจจุบันคือ ${timeStr}),
  "bank": "ชื่อธนาคาร/ช่องทาง เช่น KBank, SCB, TrueMoney หรือ 'เงินสด / ไม่ระบุ' หากไม่ได้ระบุ",
  "recipient": "ชื่อผู้รับเงิน ชื่อร้านค้า หรือชื่อรายการสั้นๆ",
  "amount": ตัวเลขทศนิยม (ห้ามใส่ลูกน้ำหรือคำว่าบาท),
  "category": "เลือก 1 หมวดหมู่ที่เหมาะสมที่สุดจาก: อาหารและเครื่องดื่ม, เดินทาง, ช้อปปิ้ง, บิลและสาธารณูปโภค, โอนให้บุคคล, สุขภาพ, อื่นๆ",
  "note": "รายละเอียดเพิ่มเติมหรือข้อความที่ถอดได้"
}
${extraContext}`;

  const parts = [{ text: prompt }];
  if (input.base64) {
    let mimeType = input.mimeType;
    if (!mimeType || mimeType === "application/octet-stream") {
      mimeType = input.type === "audio" ? "audio/ogg" : "image/jpeg";
    }
    parts.push({
      inline_data: { mime_type: mimeType, data: input.base64 }
    });
  }

  const payload = {
    contents: [{ parts }],
    generationConfig: {
      responseMimeType: "application/json",
      temperature: 0.1
    }
  };

  const models = [...new Set([
    env.GEMINI_MODEL || "gemini-3.8-flash",
    "gemini-3.8-flash",
    "gemini-helium",
    "gemini-3.6-flash",
    "gemini-3.5-flash-lite",
    "gemini-3.1-flash-lite"
  ].filter(Boolean))];

  let lastError = "";

  for (const model of models) {
    const res = await fetch(
      `https://generativelanguage.googleapis.com/v1beta/models/${encodeURIComponent(model)}:generateContent?key=${encodeURIComponent(env.GEMINI_API_KEY)}`,
      {
        method: "POST",
        headers: { "Content-Type": "application/json" },
        body: JSON.stringify(payload)
      }
    );
    const json = await res.json();
    if (!json.error && json.candidates && json.candidates[0]?.content?.parts?.[0]?.text) {
      const rawText = json.candidates[0].content.parts[0].text
        .replace(/^```json\s*/i, "")
        .replace(/^```\s*/i, "")
        .replace(/\s*```$/i, "")
        .trim();
      return JSON.parse(rawText);
    }
    lastError = json.error ? json.error.message : "ไม่ได้รับคำตอบจากโมเดล";
  }

  throw new HttpError(`AI อ่านข้อมูลไม่สำเร็จ: ${lastError}`, 502);
}

async function insertExpense(env, workspaceId, userId, slipData, senderName) {
  const { dateStr, timeStr } = getBangkokDateTime();
  const date = /^\d{4}-\d{2}-\d{2}$/.test(String(slipData.date || "").trim())
    ? String(slipData.date).trim()
    : dateStr;
  const time = normalizeTime(slipData.time || "") || timeStr;
  const amount = Number(slipData.amount) || 0;
  const recipient = String(slipData.recipient || "").trim() || "รายการไม่ระบุชื่อ";
  const dedupKey = makeDedupKey(date, time, amount, recipient);

  try {
    const res = await env.DB.prepare(
      `INSERT INTO expenses (workspace_id, user_id, date, time, bank, recipient, amount, category, note, sender, dedup_key)
       VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?)`
    ).bind(
      workspaceId,
      userId,
      date,
      time,
      String(slipData.bank || "").trim(),
      recipient,
      amount,
      String(slipData.category || "อื่นๆ").trim() || "อื่นๆ",
      String(slipData.note || "").trim(),
      String(senderName || "").trim(),
      dedupKey
    ).run();

    return { duplicate: false, id: res.meta.last_row_id };
  } catch (err) {
    if (String(err.message).includes("UNIQUE")) {
      return { duplicate: true };
    }
    throw err;
  }
}

async function updateExpenseRecord(env, workspaceId, id, rawFields) {
  const d = validateExpenseFields(rawFields);
  const dedupKey = makeDedupKey(d.date, d.time, d.amount, d.recipient);
  try {
    const res = await env.DB.prepare(
      `UPDATE expenses
       SET date = ?, time = ?, bank = ?, recipient = ?, amount = ?, category = ?, note = ?, sender = ?, dedup_key = ?
       WHERE id = ? AND workspace_id = ?`
    ).bind(
      d.date, d.time, d.bank, d.recipient, d.amount, d.category, d.note, d.sender, dedupKey,
      id, workspaceId
    ).run();

    if (res.meta && res.meta.changes === 0) {
      throw new HttpError("ไม่พบรายการที่ต้องการแก้ไข", 404);
    }
  } catch (err) {
    if (err instanceof HttpError) throw err;
    if (String(err.message).includes("UNIQUE")) {
      throw new HttpError("มีรายการซ้ำ (วันที่ เวลา ยอดเงิน และร้านค้าเดียวกัน) อยู่ในระบบแล้ว", 409);
    }
    throw err;
  }
}

async function handleAuth(request, env, path) {
  // Opportunistic expired session cleanup
  await env.DB.prepare("DELETE FROM sessions WHERE expires_at <= datetime('now')").run().catch(() => {});

  if (path === "/auth/register" && request.method === "POST") {
    const body = await request.json();
    const email = String(body.email || "").trim().toLowerCase();
    const password = String(body.password || "");
    const name = String(body.name || "").trim();
    const inviteCodeInput = String(body.invite_code || "").trim().toUpperCase();

    if (!email || !email.includes("@")) {
      return jsonResponse(request, env, { error: "กรุณากรอกอีเมลให้ถูกต้อง" }, 400);
    }
    if (password.length < 6) {
      return jsonResponse(request, env, { error: "รหัสผ่านต้องมีอย่างน้อย 6 ตัวอักษร" }, 400);
    }
    if (!name) {
      return jsonResponse(request, env, { error: "กรุณากรอกชื่อที่แสดง" }, 400);
    }

    // Check duplicate email BEFORE creating any workspace (prevents orphan rows)
    const existingUser = await env.DB.prepare("SELECT id FROM users WHERE email = ?").bind(email).first();
    if (existingUser) {
      return jsonResponse(request, env, { error: "อีเมลนี้ถูกใช้งานแล้ว" }, 409);
    }

    let workspaceId;
    let workspaceName;
    let inviteCodeOut;
    let monthlyBudget = 0;

    if (inviteCodeInput) {
      const ws = await env.DB.prepare(
        "SELECT id, name, invite_code, COALESCE(monthly_budget, 0) AS monthly_budget FROM workspaces WHERE invite_code = ?"
      ).bind(inviteCodeInput).first();
      if (!ws) return jsonResponse(request, env, { error: "ไม่พบ Workspace จากรหัสเชิญนี้" }, 404);
      workspaceId = ws.id;
      workspaceName = ws.name;
      inviteCodeOut = ws.invite_code;
      monthlyBudget = Number(ws.monthly_budget) || 0;
    } else {
      workspaceId = crypto.randomUUID();
      workspaceName = `บัญชีของ ${name}`;
      inviteCodeOut = randomCode(6);
      await env.DB.prepare("INSERT INTO workspaces (id, name, invite_code, monthly_budget) VALUES (?, ?, ?, 0)")
        .bind(workspaceId, workspaceName, inviteCodeOut).run();
    }

    const userId = crypto.randomUUID();
    const passwordHash = await hashPassword(password);

    await env.DB.prepare("INSERT INTO users (id, email, name, password_hash) VALUES (?, ?, ?, ?)")
      .bind(userId, email, name, passwordHash).run();

    await env.DB.prepare("INSERT INTO workspace_members (workspace_id, user_id, display_name, role) VALUES (?, ?, ?, ?)")
      .bind(workspaceId, userId, name, inviteCodeInput ? "member" : "owner").run();

    const token = crypto.randomUUID() + "-" + randomCode(16);
    await env.DB.prepare("INSERT INTO sessions (token, user_id, workspace_id, expires_at) VALUES (?, ?, ?, datetime('now', '+30 days'))")
      .bind(token, userId, workspaceId).run();

    return jsonResponse(request, env, {
      token,
      user: { id: userId, email, name },
      workspace: { id: workspaceId, name: workspaceName, invite_code: inviteCodeOut, monthly_budget: monthlyBudget }
    }, 201);
  }

  if (path === "/auth/login" && request.method === "POST") {
    const body = await request.json();
    const email = String(body.email || "").trim().toLowerCase();
    const password = String(body.password || "");

    const user = await env.DB.prepare("SELECT id, email, name, password_hash FROM users WHERE email = ?")
      .bind(email).first();

    if (!user) return jsonResponse(request, env, { error: "อีเมลหรือรหัสผ่านไม่ถูกต้อง" }, 401);

    const check = await verifyPassword(password, user.password_hash);
    if (!check.valid) return jsonResponse(request, env, { error: "อีเมลหรือรหัสผ่านไม่ถูกต้อง" }, 401);

    if (check.needsRehash) {
      const upgradedHash = await hashPassword(password);
      await env.DB.prepare("UPDATE users SET password_hash = ? WHERE id = ?").bind(upgradedHash, user.id).run();
    }

    const member = await env.DB.prepare(
      `SELECT wm.workspace_id, w.name AS workspace_name, w.invite_code, COALESCE(w.monthly_budget, 0) AS monthly_budget
       FROM workspace_members wm
       JOIN workspaces w ON wm.workspace_id = w.id
       WHERE wm.user_id = ?`
    ).bind(user.id).first();

    if (!member) return jsonResponse(request, env, { error: "ไม่พบ Workspace ของบัญชีนี้" }, 404);

    const token = crypto.randomUUID() + "-" + randomCode(16);
    await env.DB.prepare("INSERT INTO sessions (token, user_id, workspace_id, expires_at) VALUES (?, ?, ?, datetime('now', '+30 days'))")
      .bind(token, user.id, member.workspace_id).run();

    return jsonResponse(request, env, {
      token,
      user: { id: user.id, email: user.email, name: user.name },
      workspace: {
        id: member.workspace_id,
        name: member.workspace_name,
        invite_code: member.invite_code,
        monthly_budget: Number(member.monthly_budget) || 0
      }
    });
  }

  if (path === "/auth/logout" && request.method === "POST") {
    const authHeader = request.headers.get("Authorization") || "";
    if (authHeader.startsWith("Bearer ")) {
      const token = authHeader.slice(7).trim();
      if (token) {
        await env.DB.prepare("DELETE FROM sessions WHERE token = ?").bind(token).run();
      }
    }
    return jsonResponse(request, env, { ok: true });
  }

  if (path === "/auth/me" && request.method === "GET") {
    const auth = await authenticateRequest(request, env);
    return jsonResponse(request, env, {
      user: { id: auth.userId, name: auth.senderName, email: auth.email },
      workspace: {
        id: auth.workspaceId,
        name: auth.workspaceName,
        invite_code: auth.inviteCode,
        monthly_budget: auth.monthlyBudget
      }
    });
  }

  return jsonResponse(request, env, { error: "Not Found" }, 404);
}

async function handleTelegramWebhook(contents, env) {
  try {
    const allowedMap = JSON.parse(env.ALLOWED_TELEGRAM_USERS || "{}");
    const hasAllowList = Object.keys(allowedMap).length > 0;
    const workspaceId = env.DEFAULT_WORKSPACE_ID || "default-family";

    if (contents.callback_query) {
      const cb = contents.callback_query;
      const cbSenderId = String(cb.from?.id || "");
      if (hasAllowList && !allowedMap[cbSenderId]) {
        await fetch(`https://api.telegram.org/bot${env.TELEGRAM_TOKEN}/answerCallbackQuery`, {
          method: "POST",
          headers: { "Content-Type": "application/json" },
          body: JSON.stringify({ callback_query_id: cb.id, text: "⛔ คุณไม่มีสิทธิ์แก้ไขรายการนี้", show_alert: true })
        });
        return;
      }

      const parts = String(cb.data || "").split("|");
      if (parts[0] === "cat" && parts.length === 3) {
        const expenseId = Number(parts[1]);
        const selectedCat = CATEGORIES[Number(parts[2])] || "อื่นๆ";
        await env.DB.prepare("UPDATE expenses SET category = ? WHERE id = ? AND workspace_id = ?")
          .bind(selectedCat, expenseId, workspaceId).run();

        await fetch(`https://api.telegram.org/bot${env.TELEGRAM_TOKEN}/answerCallbackQuery`, {
          method: "POST",
          headers: { "Content-Type": "application/json" },
          body: JSON.stringify({ callback_query_id: cb.id, text: `เปลี่ยนเป็นหมวด "${selectedCat}" แล้ว` })
        });
      }
      return;
    }

    const message = contents.message;
    if (!message) return;

    const chatId = String(message.chat.id);
    const senderId = String(message.from.id);
    const senderName = allowedMap[senderId];

    if (hasAllowList && !senderName) {
      await sendTelegram(env, chatId, `⛔ คุณไม่มีสิทธิ์ใช้งานบอทนี้ (User ID: ${senderId})`);
      return;
    }

    let inputPayload = null;
    if (message.photo && message.photo.length > 0) {
      const { base64, mimeType } = await downloadTelegramFile(env, message.photo[message.photo.length - 1].file_id, "image/jpeg");
      inputPayload = { type: "image", base64, mimeType, caption: message.caption || "" };
    } else if (message.document && message.document.mime_type && message.document.mime_type.startsWith("image/")) {
      const { base64, mimeType } = await downloadTelegramFile(env, message.document.file_id, message.document.mime_type);
      inputPayload = { type: "image", base64, mimeType, caption: message.caption || "" };
    } else if (message.voice) {
      const { base64, mimeType } = await downloadTelegramFile(env, message.voice.file_id, message.voice.mime_type || "audio/ogg");
      inputPayload = { type: "audio", base64, mimeType, caption: message.caption || "" };
    } else if (message.text && !message.text.startsWith("/")) {
      inputPayload = { type: "text", text: message.text.trim() };
    }

    if (!inputPayload) {
      await sendTelegram(env, chatId, "📸 ส่งรูปสลิป 🎙️ ส่งเสียง หรือ ✍️ พิมพ์รายจ่าย (เช่น 'ค่าข้าว 50') เข้ามาได้เลยครับ");
      return;
    }

    const slipData = await extractExpenseWithGemini(env, inputPayload);
    if (!slipData.is_expense) {
      await sendTelegram(env, chatId, "⚠️ ไม่พบข้อมูลรายจ่าย ลองส่งสลิปหรือพิมพ์เช่น 'ค่าข้าว 50' นะครับ");
      return;
    }

    const saved = await insertExpense(env, workspaceId, null, slipData, senderName || "Telegram");
    if (saved.duplicate) {
      await sendTelegram(env, chatId, `⚠️ รายการนี้เคยบันทึกไปแล้วครับ (${slipData.date} ${slipData.time} • ${slipData.amount} บาท)`);
      return;
    }

    const keyboard = [];
    for (let i = 0; i < CATEGORIES.length; i += 2) {
      const row = [{ text: CATEGORIES[i], callback_data: `cat|${saved.id}|${i}` }];
      if (CATEGORIES[i + 1]) row.push({ text: CATEGORIES[i + 1], callback_data: `cat|${saved.id}|${i + 1}` });
      keyboard.push(row);
    }

    const text = [
      "📝 บันทึกเบื้องต้นแล้ว (เลือกหมวดหมู่ด้านล่างได้เลย)",
      `👤 ผู้ส่ง: ${senderName || "Telegram"}`,
      `📅 วันที่: ${slipData.date} (${slipData.time})`,
      `🏦 ธนาคาร: ${slipData.bank}`,
      `🏪 รายการ/ผู้รับ: ${slipData.recipient}`,
      `💰 ยอดเงิน: ${Number(slipData.amount).toLocaleString()} บาท`,
      `🏷️ หมวดหมู่เบื้องต้น: ${slipData.category}`
    ].join("\n");

    await fetch(`https://api.telegram.org/bot${env.TELEGRAM_TOKEN}/sendMessage`, {
      method: "POST",
      headers: { "Content-Type": "application/json" },
      body: JSON.stringify({ chat_id: chatId, text, reply_markup: { inline_keyboard: keyboard } })
    });
  } catch (err) {
    console.error("Telegram Webhook Error:", err);
  }
}

async function downloadTelegramFile(env, fileId, fallbackMime) {
  const infoRes = await fetch(`https://api.telegram.org/bot${env.TELEGRAM_TOKEN}/getFile?file_id=${encodeURIComponent(fileId)}`);
  const info = await infoRes.json();
  if (!info.ok || !info.result?.file_path) {
    throw new Error("ดาวน์โหลดข้อมูลไฟล์จาก Telegram ไม่สำเร็จ");
  }
  const fileRes = await fetch(`https://api.telegram.org/file/bot${env.TELEGRAM_TOKEN}/${info.result.file_path}`);
  const buf = await fileRes.arrayBuffer();
  return { base64: arrayBufferToBase64(buf), mimeType: fallbackMime };
}

async function sendTelegram(env, chatId, text) {
  await fetch(`https://api.telegram.org/bot${env.TELEGRAM_TOKEN}/sendMessage`, {
    method: "POST",
    headers: { "Content-Type": "application/json" },
    body: JSON.stringify({ chat_id: chatId, text })
  });
}

export default {
  async fetch(request, env, ctx) {
    if (request.method === "OPTIONS") {
      return new Response(null, { status: 204, headers: getCorsHeaders(request, env) });
    }

    const url = new URL(request.url);
    const path = url.pathname;

    try {
      // Health Check
      if (path === "/health" && request.method === "GET") {
        return jsonResponse(request, env, { ok: true, service: "sliptracker-api" });
      }

      // Telegram Webhook Endpoint (verified by X-Telegram-Bot-Api-Secret-Token if configured)
      if (path === "/telegram" && request.method === "POST") {
        if (env.TELEGRAM_WEBHOOK_SECRET) {
          const incomingSecret = request.headers.get("X-Telegram-Bot-Api-Secret-Token") || "";
          if (!timingSafeEqualStr(incomingSecret, env.TELEGRAM_WEBHOOK_SECRET)) {
            return new Response("Unauthorized", { status: 401 });
          }
        }
        const contents = await request.json();
        ctx.waitUntil(handleTelegramWebhook(contents, env));
        return new Response("OK", { status: 200 });
      }

      // Auth Endpoints
      if (path.startsWith("/auth/")) {
        return await handleAuth(request, env, path);
      }

      // Workspace Settings (Monthly Budget)
      if (path === "/workspace/budget" && request.method === "PUT") {
        const body = await request.json();
        const auth = await authenticateRequest(request, env, body);
        const budget = Math.max(0, Number(body.monthly_budget) || 0);
        await ensureDefaultWorkspace(env, auth.workspaceId);
        await env.DB.prepare("UPDATE workspaces SET monthly_budget = ? WHERE id = ?")
          .bind(budget, auth.workspaceId).run();
        return jsonResponse(request, env, { ok: true, monthly_budget: budget });
      }

      // GET / or GET /expenses -> ดึงรายการทั้งหมดของ Workspace + ข้อมูล Workspace
      if ((path === "/" || path === "/expenses") && request.method === "GET") {
        const auth = await authenticateRequest(request, env);
        const { results } = await env.DB.prepare(
          "SELECT id AS row, date, time, bank, recipient, amount, category, note, sender FROM expenses WHERE workspace_id = ? ORDER BY date DESC, time DESC, id DESC"
        ).bind(auth.workspaceId).all();

        return jsonResponse(request, env, {
          data: results,
          workspace: {
            id: auth.workspaceId,
            name: auth.workspaceName,
            invite_code: auth.inviteCode,
            monthly_budget: auth.monthlyBudget
          }
        });
      }

      // POST / หรือ /expenses/* -> รองรับทั้ง REST ใหม่ และ action รูปแบบเดิมของเว็บ/Android
      if (request.method === "POST") {
        const body = await request.json();
        const auth = await authenticateRequest(request, env, body);
        const action = body.action || (
          path === "/expenses/quick" ? "app_quick_expense"
            : path === "/expenses/slip" ? "app_upload_slip"
              : path === "/expenses" ? "create_expense"
                : ""
        );

        if (action === "create_expense" || action === "app_manual_expense") {
          const raw = body.data || body;
          const validated = validateExpenseFields(raw);
          const sender = validated.sender || body.sender || auth.senderName || "ไม่ระบุผู้ส่ง";
          const saved = await insertExpense(env, auth.workspaceId, auth.userId, validated, sender);
          if (saved.duplicate) throw new HttpError("รายการนี้เคยบันทึกไปแล้ว", 409);
          return jsonResponse(request, env, {
            ok: true,
            id: saved.id,
            message: `บันทึก "${validated.recipient}" ${validated.amount.toLocaleString()} บาท แล้ว`
          }, 201);
        }

        if (action === "app_quick_expense") {
          const text = String(body.text || "").trim();
          if (!text) throw new HttpError("กรุณากรอกข้อความรายจ่าย", 400);
          const slipData = await extractExpenseWithGemini(env, { type: "text", text });
          if (!slipData.is_expense) throw new HttpError("ไม่พบข้อมูลรายจ่ายในข้อความ", 400);
          const saved = await insertExpense(env, auth.workspaceId, auth.userId, slipData, body.sender || auth.senderName);
          if (saved.duplicate) throw new HttpError("รายการนี้เคยบันทึกไปแล้ว", 409);
          return jsonResponse(request, env, {
            ok: true,
            id: saved.id,
            item: slipData,
            message: `บันทึก "${slipData.recipient}" ${Number(slipData.amount).toLocaleString()} บาท แล้ว`
          }, 201);
        }

        if (action === "app_upload_slip") {
          if (!body.imageBase64) throw new HttpError("ไม่พบข้อมูลรูปภาพสลิป", 400);
          const slipData = await extractExpenseWithGemini(env, {
            type: "image",
            base64: body.imageBase64,
            mimeType: body.mimeType || "image/jpeg",
            caption: body.caption || ""
          });
          if (!slipData.is_expense) throw new HttpError("รูปนี้ไม่น่าใช่สลิปโอนเงินหรือใบเสร็จ", 400);
          const saved = await insertExpense(env, auth.workspaceId, auth.userId, slipData, body.sender || auth.senderName);
          if (saved.duplicate) throw new HttpError("สลิปนี้เคยบันทึกไปแล้ว", 409);
          return jsonResponse(request, env, {
            ok: true,
            id: saved.id,
            item: slipData,
            message: `อ่านสลิป "${slipData.recipient}" ${Number(slipData.amount).toLocaleString()} บาท แล้ว`
          }, 201);
        }

        if (action === "update_expense") {
          await updateExpenseRecord(env, auth.workspaceId, Number(body.row), body.data || {});
          return jsonResponse(request, env, { ok: true });
        }

        if (action === "delete_expense") {
          await env.DB.prepare("DELETE FROM expenses WHERE id = ? AND workspace_id = ?")
            .bind(Number(body.row), auth.workspaceId).run();
          return jsonResponse(request, env, { ok: true });
        }

        if (action === "set_budget") {
          const budget = Math.max(0, Number(body.monthly_budget) || 0);
          await ensureDefaultWorkspace(env, auth.workspaceId);
          await env.DB.prepare("UPDATE workspaces SET monthly_budget = ? WHERE id = ?")
            .bind(budget, auth.workspaceId).run();
          return jsonResponse(request, env, { ok: true, monthly_budget: budget });
        }

        return jsonResponse(request, env, { error: "ไม่รู้จักคำสั่งที่ส่งมา" }, 400);
      }

      // REST PUT /expenses/:id & DELETE /expenses/:id
      const match = path.match(/^\/expenses\/(\d+)$/);
      if (match && request.method === "PUT") {
        const auth = await authenticateRequest(request, env);
        const d = await request.json();
        await updateExpenseRecord(env, auth.workspaceId, Number(match[1]), d);
        return jsonResponse(request, env, { ok: true });
      }

      if (match && request.method === "DELETE") {
        const auth = await authenticateRequest(request, env);
        await env.DB.prepare("DELETE FROM expenses WHERE id = ? AND workspace_id = ?")
          .bind(Number(match[1]), auth.workspaceId).run();
        return jsonResponse(request, env, { ok: true });
      }

      return jsonResponse(request, env, { error: "Not Found" }, 404);
    } catch (err) {
      const status = err instanceof HttpError ? err.status : 500;
      return jsonResponse(request, env, { error: err.message || "Internal Server Error" }, status);
    }
  }
};
