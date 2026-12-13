# Two AI — Free Self-Hosted HD Cloud Voice Bridge

## Why do you need this Bridge?
On Android, non-system apps are blocked from writing directly into the cellular voice TX uplink, and the phone's hardware modem Echo Canceller (AEC) cancels out speakerphone audio before it reaches the caller.

Running this lightweight Node.js bridge gives Two **100% crystal-clear HD two-way voice audio** on real phone calls — **zero ffmpeg needed** and **100% compatible with Two's existing Bridge client**.

---

## 5-Minute Free Setup

### 1. Deploy Free (Render.com / PC / Termux)
1. Copy `.env.example` to `.env` inside `bridge-server/`:
   ```bash
   cp .env.example .env
   ```
2. Add your free API keys:
   - `GROQ_API_KEY` (free at console.groq.com — Whisper STT + Llama 3.3 brain)
   - `GEMINI_API_KEY` (free at aistudio.google.com — natural Hindi/Hinglish/English TTS voice)
   - For real SIM forwarding / outbound calls: add a free Twilio trial number (`TWILIO_ACCOUNT_SID`, `TWILIO_AUTH_TOKEN`, `TWILIO_PHONE_NUMBER`).
3. Start the server:
   ```bash
   npm install
   npm start
   ```
   Or push `bridge-server/` to Render.com as a free Web Service (`Build: npm install`, `Start: npm start`).

### 2. Connect Twilio Webhook (for real cellular calls)
In Twilio Console -> Phone Numbers -> Active Numbers -> Voice Webhook:
- **A call comes in**: `https://YOUR-BRIDGE-URL/incoming-voice` (`HTTP POST`)

### 3. Connect Two Android App
1. Open **Two -> Call Assistant -> Rules**.
2. Paste your Bridge URL (e.g. `https://two-bridge.onrender.com`) into **Self-Hosted Cloud Voice Bridge URL** and tap **Test Bridge**.
3. Open **Setup & Fwd**, enter your Twilio/Bridge virtual number in **Bridge Virtual Number**, and tap **Activate (USSD)** (`**61*...#`).
4. Done! When you miss/reject a call OR ask Two *"Sanu ko call karo aur poocho..."*, Two handles the entire call in crisp HD audio and streams the live transcript directly to your phone!

### Bonus: Free Browser Call Simulator
Open `https://YOUR-BRIDGE-URL/` (or `http://localhost:3000/`) in any browser to test Two's voice & mission logic instantly without spending a single minute of call credit.
