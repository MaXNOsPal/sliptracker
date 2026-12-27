# SlipTracker (Full-Stack Bank Slip Expense Tracker)

ระบบบันทึกรายจ่ายจากสลิปธนาคารด้วย **Gemini AI**, **Cloudflare Workers + D1 SQL**, **Web PWA**, **Android App** และ **Telegram Bot** ในโทนสีอบอุ่น (`#6F5849`, `#A78B71`, `#E5BF89`, `#F6EBCE`)

## โครงสร้างโปรเจค
- **`backend/`** — Cloudflare Workers API + D1 SQL Database (PBKDF2 Auth, Multi-User Workspace, Monthly Budget, Gemini OCR, Telegram Webhook)
- **`dashboard/`** — Web PWA Dashboard (Vanilla CSS, Light/Dark Mode, เพิ่มรายจ่าย 3 โหมด, กราฟรายวัน & หมวดหมู่, Mobile Card View, Export CSV)
- **`android-app/`** — แอป Android (Kotlin + Jetpack Compose + Material 3) รองรับ Share สลิป, ดักอ่านแจ้งเตือนธนาคาร, Cloud Workspace และงบประมาณรายเดือน

## การ Deploy บน Cloudflare (`dash.cloudflare.com`)

### 1. Deploy Backend (Cloudflare Workers + D1 SQL)
1. สร้างฐานข้อมูล D1 ชื่อ `sliptracker-db` และนำ `database_id` ไปใส่ใน `backend/wrangler.toml`
2. รันสคริปต์สร้างตาราง `backend/schema.sql` ลงใน D1 (`npm run db:init`)
3. ตั้งค่า Secrets ใน Cloudflare Worker (`GEMINI_API_KEY`, `DASHBOARD_KEY`, `TELEGRAM_TOKEN`, `TELEGRAM_WEBHOOK_SECRET`, `ALLOWED_TELEGRAM_USERS`)
4. เชื่อมต่อ Git Repo นี้กับ Cloudflare Workers (Root directory: `backend`, Deploy command: `npx wrangler deploy`)

### 2. Deploy Frontend (Cloudflare Pages)
1. ใน Cloudflare Dashboard → **Workers & Pages → Create → Pages → Connect to Git**
2. เลือก Repo `MaXNOsPal/sliptracker`
3. ตั้งค่า Build:
   - **Framework preset:** None
   - **Build command:** *(เว้นว่าง)*
   - **Build output directory:** `dashboard`
4. กด **Save and Deploy** แล้วนำ URL ของ Worker ไปเชื่อมต่อในหน้าเว็บได้เลย!
