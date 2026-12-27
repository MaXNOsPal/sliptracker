# SlipTracker Cloud Backend (Cloudflare Workers + D1)

Backend สำหรับรองรับทั้ง **Web PWA**, **Android App**, และ **Telegram Bot** พร้อมระบบ **Multi-User (Workspace)**, งบประมาณรายเดือน, ความปลอดภัย PBKDF2 และกันสลิปซ้ำระดับฐานข้อมูล

## ขั้นตอนติดตั้งและ Deploy (ครั้งเดียว)

1. เข้าโฟลเดอร์ `backend/` แล้วล็อกอิน Cloudflare:
   ```bash
   npm install
   npx wrangler login
   ```
2. สร้างฐานข้อมูล **D1**:
   ```bash
   npx wrangler d1 create sliptracker-db
   ```
   นำ `database_id` ที่ได้ไปใส่ใน `wrangler.toml`
3. สร้างตารางในฐานข้อมูล:
   ```bash
   npx wrangler d1 execute sliptracker-db --remote --file=./schema.sql
   ```
   *(หากเคยสร้างตารางเวอร์ชันก่อนหน้าแล้ว ให้รันเพิ่มคอลัมน์งบประมาณ: `npx wrangler d1 execute sliptracker-db --remote --command "ALTER TABLE workspaces ADD COLUMN monthly_budget REAL DEFAULT 0;"`)*
4. ตั้งค่า Secrets (คีย์ลับจะไม่ถูกเก็บในโค้ด):
   ```bash
   npx wrangler secret put GEMINI_API_KEY
   npx wrangler secret put DASHBOARD_KEY
   npx wrangler secret put TELEGRAM_TOKEN
   npx wrangler secret put TELEGRAM_WEBHOOK_SECRET
   ```
   *(ถ้าต้องการล็อกสิทธิ์ Telegram ใส่ `ALLOWED_TELEGRAM_USERS` เช่น `{"7077675206":"ปาล์ม"}` ด้วย)*
5. ตั้งค่า `ALLOWED_ORIGIN` ใน `wrangler.toml` เป็นโดเมนหน้าเว็บของคุณ (เช่น `https://sliptracker.pages.dev`)
6. Deploy ขึ้น Cloud:
   ```bash
   npx wrangler deploy
   ```
7. หากใช้ Telegram Webhook ให้ตั้งค่าพร้อม `secret_token` ให้ตรงกับ `TELEGRAM_WEBHOOK_SECRET`:
   ```bash
   curl -X POST "https://api.telegram.org/bot<TELEGRAM_TOKEN>/setWebhook" \
     -H "Content-Type: application/json" \
     -d '{"url":"https://sliptracker-api.<subdomain>.workers.dev/telegram","secret_token":"<TELEGRAM_WEBHOOK_SECRET>"}'
   ```

## สรุป Endpoints
- `GET /health` — ตรวจสอบสถานะเซิร์ฟเวอร์
- `POST /auth/register`, `POST /auth/login`, `POST /auth/logout`, `GET /auth/me` — ระบบสมาชิก + Workspace
- `GET /expenses` (หรือ `GET /`) — ดึงรายการใช้จ่ายและข้อมูล Workspace
- `POST /expenses` (หรือ `action: "create_expense"`) — เพิ่มรายการแบบกรอกเอง
- `POST /expenses/quick` (หรือ `action: "app_quick_expense"`) — จดด่วนด้วยข้อความผ่าน Gemini AI
- `POST /expenses/slip` (หรือ `action: "app_upload_slip"`) — อัปโหลดรูปสลิปให้ Gemini AI อ่าน
- `PUT /expenses/:id`, `DELETE /expenses/:id` (และ action `update_expense` / `delete_expense`) — แก้ไข/ลบรายการ
- `PUT /workspace/budget` (หรือ `action: "set_budget"`) — ตั้งค่างบประมาณรายเดือน
- `POST /telegram` — รับ Webhook จาก Telegram Bot
