require('dotenv').config();

const http = require('http');
const express = require('express');
const { WebSocketServer } = require('ws');

const PORT = Number(process.env.PORT || 3000);
const GROQ_API_KEY = (process.env.GROQ_API_KEY || '').trim();
const GEMINI_API_KEY = (process.env.GEMINI_API_KEY || '').trim();
const TWILIO_ACCOUNT_SID = (process.env.TWILIO_ACCOUNT_SID || '').trim();
const TWILIO_AUTH_TOKEN = (process.env.TWILIO_AUTH_TOKEN || '').trim();
const TWILIO_PHONE_NUMBER = (process.env.TWILIO_PHONE_NUMBER || '').trim();

const hasTwilio = Boolean(TWILIO_ACCOUNT_SID && TWILIO_AUTH_TOKEN && TWILIO_PHONE_NUMBER);

const app = express();
app.use(express.json({ limit: '15mb' }));
app.use(express.urlencoded({ extended: false }));

// Synced settings from Two Android app
let bossSettings = {
  boss_name: 'Abhishek',
  intro_line: 'Hello, main Two bol raha hoon, aapka AI call assistant.',
  language: 'Hinglish',
  auto_answer_mode: 'BUSY_MODE',
  owner_busy_active: true,
  owner_busy_status: 'Abhishek abhi busy hain, main unka message note kar leta hoon.',
  allow_list: [],
  block_list: [],
  special_numbers: [],
  ignore_unknown_calls: false,
  auto_cut_spam: true
};

const pendingOutboundSessions = new Map();
const simulatorSessions = new Map();
const appSockets = new Set();

function broadcastToApps(payload) {
  const msg = JSON.stringify(payload);
  for (const ws of appSockets) {
    if (ws.readyState === 1) {
      ws.send(msg);
    }
  }
}

function getBaseUrl(req) {
  const envUrl = (process.env.PUBLIC_BASE_URL || '').trim().replace(/\/+$/, '');
  if (envUrl) return envUrl;
  const proto = req.headers['x-forwarded-proto'] || req.protocol || 'http';
  const host = req.headers['x-forwarded-host'] || req.get('host') || `localhost:${PORT}`;
  return `${proto}://${host}`;
}

function toWsUrl(httpUrl) {
  return httpUrl.replace(/^https:\/\//i, 'wss://').replace(/^http:\/\//i, 'ws://');
}

// ============================================================================
// Pure JS G.711 mu-law <-> PCM16 + Resampler (Zero ffmpeg dependency!)
// ============================================================================
const MULAW_BIAS = 0x84;
const MULAW_CLIP = 32635;

function mulawByteToPcm16(uVal) {
  let u = (~uVal) & 0xff;
  const sign = u & 0x80;
  const exponent = (u >> 4) & 0x07;
  const mantissa = u & 0x0f;
  let sample = ((mantissa << 3) + MULAW_BIAS) << exponent;
  sample -= MULAW_BIAS;
  return sign ? -sample : sample;
}

function pcm16ToMulawByte(sample) {
  let s = sample;
  let sign = 0;
  if (s < 0) {
    sign = 0x80;
    s = -s;
  }
  if (s > MULAW_CLIP) s = MULAW_CLIP;
  s += MULAW_BIAS;

  let exponent = 7;
  for (let expMask = 0x4000; (s & expMask) === 0 && exponent > 0; exponent--, expMask >>= 1) {}
  const mantissa = (s >> (exponent + 3)) & 0x0f;
  return (~(sign | (exponent << 4) | mantissa)) & 0xff;
}

function decodeMulawBufferToPcm8k(mulawBuf) {
  const out = new Int16Array(mulawBuf.length);
  for (let i = 0; i < mulawBuf.length; i++) {
    out[i] = mulawByteToPcm16(mulawBuf[i]);
  }
  return out;
}

function upsample8kTo16k(pcm8k) {
  const out = new Int16Array(pcm8k.length * 2);
  for (let i = 0; i < pcm8k.length; i++) {
    const a = pcm8k[i];
    const b = i + 1 < pcm8k.length ? pcm8k[i + 1] : a;
    out[i * 2] = a;
    out[i * 2 + 1] = Math.round((a + b) / 2);
  }
  return out;
}

function downsamplePcmBufferTo8kMulaw(pcmBuffer, inputRate = 24000) {
  const sampleCount = Math.floor(pcmBuffer.length / 2);
  const ratio = Math.max(1, Math.round(inputRate / 8000));
  const outLen = Math.floor(sampleCount / ratio);
  const mulawOut = Buffer.alloc(outLen);
  for (let i = 0; i < outLen; i++) {
    const srcIdx = i * ratio;
    const sample = pcmBuffer.readInt16LE(srcIdx * 2);
    mulawOut[i] = pcm16ToMulawByte(sample);
  }
  return mulawOut;
}

function buildWavFromInt16(int16Arr, sampleRate = 16000) {
  const dataBytes = int16Arr.length * 2;
  const buf = Buffer.alloc(44 + dataBytes);
  buf.write('RIFF', 0);
  buf.writeUInt32LE(36 + dataBytes, 4);
  buf.write('WAVE', 8);
  buf.write('fmt ', 12);
  buf.writeUInt32LE(16, 16);
  buf.writeUInt16LE(1, 20);
  buf.writeUInt16LE(1, 22);
  buf.writeUInt32LE(sampleRate, 24);
  buf.writeUInt32LE(sampleRate * 2, 28);
  buf.writeUInt16LE(2, 32);
  buf.writeUInt16LE(16, 34);
  buf.write('data', 36);
  buf.writeUInt32LE(dataBytes, 40);
  for (let i = 0; i < int16Arr.length; i++) {
    buf.writeInt16LE(int16Arr[i], 44 + i * 2);
  }
  return buf;
}

function computeRms(int16Arr) {
  if (!int16Arr.length) return 0;
  let sumSq = 0;
  for (let i = 0; i < int16Arr.length; i++) {
    const norm = int16Arr[i] / 32768;
    sumSq += norm * norm;
  }
  return Math.sqrt(sumSq / int16Arr.length);
}

// ============================================================================
// AI STT + Conversation Brain + Gemini Raw-PCM TTS
// ============================================================================
async function transcribeWavBuffer(wavBuffer, language = 'Hinglish') {
  if (GROQ_API_KEY) {
    try {
      const form = new FormData();
      form.append('model', 'whisper-large-v3');
      form.append('prompt', `Phone call in ${language}. Caller speaking Hindi, Hinglish or English.`);
      form.append('response_format', 'json');
      form.append('file', new Blob([wavBuffer], { type: 'audio/wav' }), 'caller.wav');

      const resp = await fetch('https://api.groq.com/openai/v1/audio/transcriptions', {
        method: 'POST',
        headers: { Authorization: `Bearer ${GROQ_API_KEY}` },
        body: form
      });
      if (resp.ok) {
        const data = await resp.json();
        const text = (data.text || '').trim();
        if (text && text.length > 1) return text;
      }
    } catch (err) {
      console.warn('Groq Whisper error:', err.message);
    }
  }

  if (GEMINI_API_KEY) {
    try {
      const resp = await fetch(
        'https://generativelanguage.googleapis.com/v1beta/models/gemini-2.5-flash:generateContent',
        {
          method: 'POST',
          headers: {
            'Content-Type': 'application/json',
            'x-goog-api-key': GEMINI_API_KEY
          },
          body: JSON.stringify({
            contents: [{
              parts: [
                { text: 'Transcribe the caller speech in Hindi/Hinglish/English cleanly. Output ONLY the spoken words or empty string if silent.' },
                { inlineData: { mimeType: 'audio/wav', data: wavBuffer.toString('base64') } }
              ]
            }]
          })
        }
      );
      if (resp.ok) {
        const data = await resp.json();
        const text = data?.candidates?.[0]?.content?.parts?.map((p) => p.text || '').join('').trim();
        if (text && text.length > 1) return text;
      }
    } catch (err) {
      console.warn('Gemini STT error:', err.message);
    }
  }
  return '';
}

function cleanMissionText(raw) {
  return String(raw || '')
    .replace(/^(poocho|puchho|pucho|poochho|pooch\s*lo|puch\s*lo|ask|batao|bata\s*do|bolo|bol\s*do|tell)\s+(ki|ke|that)?\s*/i, '')
    .trim();
}

function buildOpeningGreeting(session) {
  const boss = session.bossName || bossSettings.boss_name || 'Abhishek';
  if (session.direction === 'OUT' && session.mission) {
    const clean = cleanMissionText(session.mission);
    const namePart = session.contactName ? `${session.contactName} ji` : 'ji';
    return `Hello ${namePart}, main Two bol raha hoon, ${boss} ka AI assistant. ${boss} ne puchwaya hai ki ${clean}?`;
  }
  if (bossSettings.owner_busy_active && bossSettings.owner_busy_status) {
    return `Hello, main Two bol raha hoon, ${boss} ka AI assistant. ${bossSettings.owner_busy_status}. Batayein main unke liye kya message note karoon?`;
  }
  return `Hello, main Two bol raha hoon, ${boss} ka AI assistant. Kaun bol rahe hain aur kis kaam se call kiya hai?`;
}

async function generateNextReply(session, callerSpeech) {
  const boss = session.bossName || bossSettings.boss_name || 'Abhishek';
  const lang = session.language || bossSettings.language || 'Hinglish';
  const transcriptSoFar = session.turns.map((t) => `${t.speaker}: ${t.text}`).join('\n');

  const systemPrompt = `You are Two, the real-time AI phone call assistant for ${boss}.
Language: ${lang} (natural warm conversational Indian Hinglish).
Call Direction: ${session.direction === 'OUT' ? 'OUTBOUND CALL' : 'INCOMING SCREENING'}.
${session.mission ? `Mission Goal: ${session.mission}` : `Owner Status: ${bossSettings.owner_busy_status}`}

Rules:
- Reply in 1-2 short natural spoken sentences (under 30 words).
- Never hang up when caller only says Hello/Kaun bol raha hai. Repeat the mission clearly if needed.
- On outbound mission calls, set should_hang_up=true and mission_complete=true ONLY when the caller gives a clear final answer.
- Return STRICT JSON ONLY:
{"reply_text":"...","should_hang_up":false,"mission_complete":false,"urgency":"NORMAL","caller_intent":"Inquiry","extracted_outcome":"","is_spam":false}`;

  const userPrompt = `Conversation so far:\n${transcriptSoFar || '(start)'}\nCaller just said: "${callerSpeech}"\nTurn ${session.turns.length}/10. Output JSON:`;

  let raw = '';
  if (GROQ_API_KEY) {
    try {
      const resp = await fetch('https://api.groq.com/openai/v1/chat/completions', {
        method: 'POST',
        headers: {
          'Content-Type': 'application/json',
          Authorization: `Bearer ${GROQ_API_KEY}`
        },
        body: JSON.stringify({
          model: 'llama-3.3-70b-versatile',
          temperature: 0.3,
          max_tokens: 240,
          messages: [
            { role: 'system', content: systemPrompt },
            { role: 'user', content: userPrompt }
          ]
        })
      });
      if (resp.ok) {
        const data = await resp.json();
        raw = data?.choices?.[0]?.message?.content || '';
      }
    } catch (err) {
      console.warn('Groq brain error:', err.message);
    }
  } else if (GEMINI_API_KEY) {
    try {
      const resp = await fetch(
        'https://generativelanguage.googleapis.com/v1beta/models/gemini-2.5-flash:generateContent',
        {
          method: 'POST',
          headers: {
            'Content-Type': 'application/json',
            'x-goog-api-key': GEMINI_API_KEY
          },
          body: JSON.stringify({
            contents: [{ parts: [{ text: `${systemPrompt}\n\n${userPrompt}` }] }]
          })
        }
      );
      if (resp.ok) {
        const data = await resp.json();
        raw = data?.candidates?.[0]?.content?.parts?.map((p) => p.text || '').join('') || '';
      }
    } catch (err) {
      console.warn('Gemini brain error:', err.message);
    }
  }

  try {
    const start = raw.indexOf('{');
    const end = raw.lastIndexOf('}');
    if (start >= 0 && end > start) {
      const parsed = JSON.parse(raw.slice(start, end + 1));
      if (parsed.reply_text) {
        return {
          replyText: String(parsed.reply_text).trim(),
          shouldHangUp: Boolean(parsed.should_hang_up),
          missionComplete: Boolean(parsed.mission_complete),
          urgency: parsed.urgency === 'URGENT' ? 'URGENT' : 'NORMAL',
          callerIntent: String(parsed.caller_intent || 'Conversation'),
          extractedOutcome: String(parsed.extracted_outcome || '').trim(),
          isSpam: Boolean(parsed.is_spam)
        };
      }
    }
  } catch (_) {}

  // Reliable fallback if keys are missing or response isn't JSON
  const clean = cleanMissionText(session.mission);
  if (/^(hello|helo|kaun|kon|haan|han)\b/i.test(callerSpeech.trim()) && session.mission) {
    return {
      replyText: `Main Two bol raha hoon, ${boss} ka assistant. Unhone puchwaya hai ki ${clean}?`,
      shouldHangUp: false,
      missionComplete: false,
      urgency: 'NORMAL',
      callerIntent: 'Clarification',
      extractedOutcome: '',
      isSpam: false
    };
  }
  return {
    replyText: `Theek hai ji, maine note kar liya hai. Main ${boss} ko bata dunga. Dhanyavaad!`,
    shouldHangUp: true,
    missionComplete: true,
    urgency: /urgent|emergency|hospital/i.test(callerSpeech) ? 'URGENT' : 'NORMAL',
    callerIntent: 'Answered',
    extractedOutcome: callerSpeech,
    isSpam: /loan|credit card|lottery/i.test(callerSpeech)
  };
}

// Uses Gemini TTS to generate raw 24kHz PCM16 audio directly over REST (zero ffmpeg!)
async function synthesizeTtsMulaw8k(text) {
  if (!GEMINI_API_KEY) return null;
  try {
    const resp = await fetch(
      'https://generativelanguage.googleapis.com/v1beta/models/gemini-2.5-flash-preview-tts:generateContent',
      {
        method: 'POST',
        headers: {
          'Content-Type': 'application/json',
          'x-goog-api-key': GEMINI_API_KEY
        },
        body: JSON.stringify({
          contents: [{ parts: [{ text }] }],
          generationConfig: {
            responseModalities: ['AUDIO'],
            speechConfig: {
              voiceConfig: {
                prebuiltVoiceConfig: { voiceName: 'Aoede' }
              }
            }
          }
        })
      }
    );
    if (!resp.ok) {
      console.warn('Gemini TTS HTTP', resp.status, await resp.text());
      return null;
    }
    const data = await resp.json();
    const inlineData = data?.candidates?.[0]?.content?.parts?.[0]?.inlineData;
    if (!inlineData?.data) return null;
    const pcmBuf = Buffer.from(inlineData.data, 'base64');
    const rateMatch = /rate=(\d+)/.exec(inlineData.mimeType || '');
    const sampleRate = rateMatch ? Number(rateMatch[1]) : 24000;
    return downsamplePcmBufferTo8kMulaw(pcmBuf, sampleRate);
  } catch (err) {
    console.warn('Gemini TTS error:', err.message);
    return null;
  }
}

async function sendAudioToTwilioStream(ws, streamSid, mulawBuf) {
  if (!ws || ws.readyState !== 1 || !streamSid || !mulawBuf?.length) return;
  const CHUNK_BYTES = 160; // 20ms at 8kHz mu-law
  for (let offset = 0; offset < mulawBuf.length; offset += CHUNK_BYTES) {
    if (ws.readyState !== 1) break;
    const slice = mulawBuf.subarray(offset, Math.min(offset + CHUNK_BYTES, mulawBuf.length));
    ws.send(JSON.stringify({
      event: 'media',
      streamSid,
      media: { payload: slice.toString('base64') }
    }));
  }
}

async function hangupTwilioCall(callSid) {
  if (!hasTwilio || !callSid) return;
  try {
    const auth = Buffer.from(`${TWILIO_ACCOUNT_SID}:${TWILIO_AUTH_TOKEN}`).toString('base64');
    await fetch(`https://api.twilio.com/2010-04-01/Accounts/${TWILIO_ACCOUNT_SID}/Calls/${callSid}.json`, {
      method: 'POST',
      headers: {
        Authorization: `Basic ${auth}`,
        'Content-Type': 'application/x-www-form-urlencoded'
      },
      body: new URLSearchParams({ Status: 'completed' }).toString()
    });
  } catch (err) {
    console.warn('Twilio hangup error:', err.message);
  }
}

async function initiateTwilioOutboundCall(req, outbound) {
  if (!hasTwilio) {
    return {
      ok: false,
      message: 'Twilio credentials missing on Bridge Server. Use Browser Simulator at GET / or configure TWILIO_ACCOUNT_SID / TWILIO_AUTH_TOKEN / TWILIO_PHONE_NUMBER in .env.'
    };
  }
  const baseUrl = getBaseUrl(req);
  const twimlUrl = `${baseUrl}/twiml/outbound?sessionId=${encodeURIComponent(outbound.session_id)}`;
  const auth = Buffer.from(`${TWILIO_ACCOUNT_SID}:${TWILIO_AUTH_TOKEN}`).toString('base64');
  const form = new URLSearchParams({
    To: outbound.target_number,
    From: TWILIO_PHONE_NUMBER,
    Url: twimlUrl,
    Method: 'POST'
  });
  const resp = await fetch(`https://api.twilio.com/2010-04-01/Accounts/${TWILIO_ACCOUNT_SID}/Calls.json`, {
    method: 'POST',
    headers: {
      Authorization: `Basic ${auth}`,
      'Content-Type': 'application/x-www-form-urlencoded'
    },
    body: form.toString()
  });
  const data = await resp.json();
  if (!resp.ok) {
    return { ok: false, message: data?.message || `Twilio error HTTP ${resp.status}` };
  }
  return { ok: true, callSid: data.sid, message: `Twilio bridge dialing ${outbound.contact_name || outbound.target_number}` };
}

// ============================================================================
// HTTP Routes (Health, Sync, Outbound, TwiML, Browser Simulator)
// ============================================================================
app.get('/health', (_req, res) => {
  res.json({
    ok: true,
    status: 'online',
    groq: Boolean(GROQ_API_KEY),
    gemini: Boolean(GEMINI_API_KEY),
    twilio: hasTwilio,
    connectedApps: appSockets.size
  });
});

app.post('/sync-settings', (req, res) => {
  bossSettings = { ...bossSettings, ...(req.body || {}) };
  res.json({ ok: true });
});

app.post('/mark-spam', (req, res) => {
  const num = req.body?.number;
  if (num && req.body?.is_spam) {
    bossSettings.block_list = Array.from(new Set([...(bossSettings.block_list || []), num]));
  }
  res.json({ ok: true });
});

app.post('/outbound', async (req, res) => {
  const payload = req.body || {};
  const sessionId = payload.session_id || `out_${Date.now()}`;
  pendingOutboundSessions.set(sessionId, {
    sessionId,
    direction: 'OUT',
    number: payload.target_number || '',
    contactName: payload.contact_name || '',
    mission: payload.mission || '',
    bossName: payload.boss_name || bossSettings.boss_name,
    introLine: payload.intro_line || bossSettings.intro_line,
    language: payload.language || bossSettings.language,
    createdAt: Date.now()
  });
  const result = await initiateTwilioOutboundCall(req, { ...payload, session_id: sessionId });
  if (!result.ok) {
    return res.status(400).json({ accepted: false, session_id: sessionId, error: result.message });
  }
  return res.json({ accepted: true, session_id: sessionId, callSid: result.callSid, message: result.message });
});

function buildStreamTwiml(req, params) {
  const wsBase = toWsUrl(getBaseUrl(req));
  const paramTags = Object.entries(params)
    .filter(([, v]) => v !== undefined && v !== null && String(v).trim() !== '')
    .map(([k, v]) => `      <Parameter name="${k}" value="${String(v).replace(/"/g, '&quot;')}" />`)
    .join('\n');
  return `<?xml version="1.0" encoding="UTF-8"?>
<Response>
  <Connect>
    <Stream url="${wsBase}/media-stream">
${paramTags}
    </Stream>
  </Connect>
</Response>`;
}

app.post('/twiml/outbound', (req, res) => {
  const sessionId = String(req.query.sessionId || '');
  const session = pendingOutboundSessions.get(sessionId);
  const xml = buildStreamTwiml(req, {
    sessionId,
    direction: 'OUT',
    number: session?.number || req.body?.To || '',
    contactName: session?.contactName || '',
    mission: session?.mission || '',
    bossName: session?.bossName || bossSettings.boss_name,
    language: session?.language || bossSettings.language
  });
  res.type('text/xml').send(xml);
});

app.post('/incoming-voice', (req, res) => {
  const sessionId = `in_${Date.now()}`;
  const from = req.body?.From || req.query?.From || 'Unknown Caller';
  const xml = buildStreamTwiml(req, {
    sessionId,
    direction: 'IN',
    number: from,
    bossName: bossSettings.boss_name,
    language: bossSettings.language
  });
  res.type('text/xml').send(xml);
});

// Interactive Free Web Call Simulator (test Two's live voice brain in any browser!)
app.post('/api/sim-start', (req, res) => {
  const { contactName = 'Sanu', mission = 'Aaj shaam ko aa rahe ho ya nahi?', direction = 'OUT' } = req.body || {};
  const sessionId = `sim_${Date.now()}`;
  const session = {
    sessionId,
    direction,
    number: '+910000000000',
    contactName,
    mission: direction === 'OUT' ? mission : '',
    bossName: bossSettings.boss_name,
    language: bossSettings.language,
    startedAt: Date.now(),
    turns: []
  };
  const greeting = buildOpeningGreeting(session);
  session.turns.push({ ts: Date.now(), speaker: 'TWO', text: greeting, mood: 'greeting' });
  simulatorSessions.set(sessionId, session);
  broadcastToApps({ type: 'live_transcript', speaker: 'TWO', text: greeting, intent_tag: 'SIM_BRIDGE' });
  res.json({ sessionId, replyText: greeting });
});

app.post('/api/sim-turn', async (req, res) => {
  const { sessionId, callerText } = req.body || {};
  const session = simulatorSessions.get(sessionId);
  if (!session) return res.status(404).json({ error: 'Session not found' });

  const cleanSpeech = String(callerText || '').trim();
  if (!cleanSpeech) return res.status(400).json({ error: 'Empty callerText' });

  session.turns.push({ ts: Date.now(), speaker: 'CALLER', text: cleanSpeech, mood: 'neutral' });
  broadcastToApps({ type: 'live_transcript', speaker: 'CALLER', text: cleanSpeech, intent_tag: 'SIM_CALLER' });

  const decision = await generateNextReply(session, cleanSpeech);
  session.turns.push({ ts: Date.now(), speaker: 'TWO', text: decision.replyText, mood: decision.callerIntent });
  broadcastToApps({ type: 'live_transcript', speaker: 'TWO', text: decision.replyText, intent_tag: decision.callerIntent });

  if (decision.shouldHangUp) {
    broadcastToApps({
      type: 'call_result',
      session_id: session.sessionId,
      direction: session.direction,
      number: session.number,
      contact_name: session.contactName,
      started_at: session.startedAt,
      ended_at: Date.now(),
      handled_by: 'TWO_AI',
      urgency: decision.urgency,
      summary: decision.extractedOutcome || decision.replyText,
      turns: session.turns,
      notes: decision.extractedOutcome ? [{ text: decision.extractedOutcome, type: 'MESSAGE', is_read: false }] : [],
      spam_flag: decision.isSpam
    });
  }
  res.json(decision);
});

app.get('/', (_req, res) => {
  res.type('html').send(`<!doctype html>
<html>
<head>
  <meta charset="utf-8" />
  <meta name="viewport" content="width=device-width,initial-scale=1" />
  <title>Two AI Voice Bridge Tester</title>
  <style>
    body { font-family: system-ui, sans-serif; background:#0b1020; color:#f4f7ff; margin:0; padding:20px; }
    .card { max-width:620px; margin:0 auto; background:#141b33; border:1px solid #28355e; border-radius:16px; padding:20px; }
    input, button, select { width:100%; padding:10px 12px; margin-top:8px; border-radius:10px; border:1px solid #2e3b68; background:#0d1326; color:#fff; box-sizing:border-box; }
    button { background:#5b7cfa; border:none; font-weight:700; cursor:pointer; }
    .log { margin-top:14px; background:#0a0f1d; border-radius:10px; padding:12px; min-height:140px; max-height:280px; overflow:auto; font-size:14px; }
    .two { color:#8da7ff; margin-bottom:8px; }
    .caller { color:#7ce8a6; margin-bottom:8px; }
  </style>
</head>
<body>
  <div class="card">
    <h2>Two Voice Bridge • Live Tester</h2>
    <p style="opacity:.8;font-size:13px">Test Two's AI Call Brain & Voice (Zero phone AEC!) and stream live transcript to your connected Two Android app.</p>
    <select id="dir"><option value="OUT">Outbound Mission Call</option><option value="IN">Incoming Screening</option></select>
    <input id="name" placeholder="Contact name (e.g. Sanu)" value="Sanu" />
    <input id="mission" placeholder="Mission (e.g. Aaj shaam ko aa rahe ho ya nahi?)" value="Aaj shaam ko aa rahe ho ya nahi?" />
    <button onclick="startCall()">Start AI Test Call</button>
    <div id="log" class="log"></div>
    <div style="display:flex;gap:8px;margin-top:8px">
      <input id="reply" placeholder="Type or speak caller reply..." style="margin-top:0" />
      <button onclick="sendTurn()" style="width:120px;margin-top:0">Send</button>
    </div>
  </div>
  <script>
    let sid = null;
    function append(cls, who, txt) {
      const d = document.createElement('div'); d.className = cls; d.textContent = who + ': ' + txt;
      const log = document.getElementById('log'); log.appendChild(d); log.scrollTop = log.scrollHeight;
    }
    function speak(txt) {
      if ('speechSynthesis' in window) { speechSynthesis.cancel(); const u = new SpeechSynthesisUtterance(txt); u.lang = 'hi-IN'; speechSynthesis.speak(u); }
    }
    async function startCall() {
      document.getElementById('log').innerHTML = '';
      const r = await fetch('/api/sim-start', {
        method:'POST', headers:{'Content-Type':'application/json'},
        body: JSON.stringify({ direction: dir.value, contactName: document.getElementById('name').value, mission: mission.value })
      });
      const j = await r.json(); sid = j.sessionId;
      append('two', 'Two AI', j.replyText); speak(j.replyText);
    }
    async function sendTurn() {
      const inp = document.getElementById('reply'); if (!sid || !inp.value.trim()) return;
      const txt = inp.value.trim(); inp.value = ''; append('caller', 'Caller', txt);
      const r = await fetch('/api/sim-turn', {
        method:'POST', headers:{'Content-Type':'application/json'},
        body: JSON.stringify({ sessionId: sid, callerText: txt })
      });
      const j = await r.json();
      append('two', 'Two AI', j.replyText + (j.shouldHangUp ? ' [Call Ended]' : ''));
      speak(j.replyText);
    }
  </script>
</body>
</html>`);
});

// ============================================================================
// WebSocket Servers: /ws (Android App) and /media-stream (Twilio PSTN Audio)
// ============================================================================
const server = http.createServer(app);
const appWss = new WebSocketServer({ noServer: true });
const mediaWss = new WebSocketServer({ noServer: true });

server.on('upgrade', (request, socket, head) => {
  const pathname = new URL(request.url || '/', 'http://localhost').pathname;
  if (pathname === '/media-stream') {
    mediaWss.handleUpgrade(request, socket, head, (ws) => mediaWss.emit('connection', ws, request));
  } else if (pathname === '/ws' || pathname === '/') {
    appWss.handleUpgrade(request, socket, head, (ws) => appWss.emit('connection', ws, request));
  } else {
    socket.destroy();
  }
});

appWss.on('connection', (ws) => {
  appSockets.add(ws);
  ws.on('message', async (raw) => {
    let msg;
    try { msg = JSON.parse(raw.toString()); } catch { return; }
    if (msg.type === 'sync_settings') {
      bossSettings = { ...bossSettings, ...msg };
    } else if (msg.type === 'mark_spam' && msg.number && msg.is_spam) {
      bossSettings.block_list = Array.from(new Set([...(bossSettings.block_list || []), msg.number]));
    } else if (msg.type === 'start_outbound') {
      const sessionId = msg.session_id || `out_${Date.now()}`;
      pendingOutboundSessions.set(sessionId, {
        sessionId,
        direction: 'OUT',
        number: msg.target_number || '',
        contactName: msg.contact_name || '',
        mission: msg.mission || '',
        bossName: msg.boss_name || bossSettings.boss_name,
        introLine: msg.intro_line || bossSettings.intro_line,
        language: msg.language || bossSettings.language,
        createdAt: Date.now()
      });
      await initiateTwilioOutboundCall({ headers: { host: `localhost:${PORT}` }, protocol: 'http', get: () => `localhost:${PORT}` }, msg);
    }
  });
  ws.on('close', () => appSockets.delete(ws));
});

mediaWss.on('connection', (ws) => {
  let session = {
    sessionId: `call_${Date.now()}`,
    callSid: '',
    streamSid: '',
    direction: 'IN',
    number: '',
    contactName: '',
    mission: '',
    bossName: bossSettings.boss_name,
    language: bossSettings.language,
    startedAt: Date.now(),
    turns: []
  };

  let speechChunks = [];
  let isSpeaking = false;
  let silenceFrames = 0;
  let aiBusy = false;
  let hasFinished = false;

  async function finalizeCall() {
    if (hasFinished) return;
    hasFinished = true;
    const lastCaller = [...session.turns].reverse().find((t) => t.speaker === 'CALLER');
    const summary = session.finalOutcome || (lastCaller ? `${session.contactName || session.number}: ${lastCaller.text}` : 'Call handled by Two Bridge');
    broadcastToApps({
      type: 'call_result',
      session_id: session.sessionId,
      direction: session.direction,
      number: session.number,
      contact_name: session.contactName,
      started_at: session.startedAt,
      ended_at: Date.now(),
      handled_by: 'TWO_AI',
      urgency: session.urgency || 'NORMAL',
      summary,
      turns: session.turns,
      notes: lastCaller ? [{ text: session.finalOutcome || lastCaller.text, type: 'MESSAGE', is_read: false }] : [],
      spam_flag: Boolean(session.spamFlag)
    });
  }

  async function speakAndStream(text, hangupAfter = false) {
    aiBusy = true;
    session.turns.push({ ts: Date.now(), speaker: 'TWO', text, mood: 'ai' });
    broadcastToApps({ type: 'live_transcript', speaker: 'TWO', text, intent_tag: 'BRIDGE_HD' });

    const mulawBuf = await synthesizeTtsMulaw8k(text);
    if (mulawBuf && session.streamSid) {
      await sendAudioToTwilioStream(ws, session.streamSid, mulawBuf);
    }
    aiBusy = false;
    if (hangupAfter) {
      setTimeout(() => hangupTwilioCall(session.callSid), 1500);
    }
  }

  ws.on('message', async (raw) => {
    let evt;
    try { evt = JSON.parse(raw.toString()); } catch { return; }

    if (evt.event === 'start') {
      const p = evt.start?.customParameters || {};
      session.streamSid = evt.start?.streamSid || '';
      session.callSid = evt.start?.callSid || '';
      session.sessionId = p.sessionId || session.sessionId;
      session.direction = p.direction || 'IN';
      session.number = p.number || '';
      session.contactName = p.contactName || '';
      session.mission = p.mission || '';
      session.bossName = p.bossName || bossSettings.boss_name;
      session.language = p.language || bossSettings.language;

      const opening = buildOpeningGreeting(session);
      await speakAndStream(opening, false);
    } else if (evt.event === 'media' && evt.media?.payload && !aiBusy) {
      const mulawBuf = Buffer.from(evt.media.payload, 'base64');
      const pcm8k = decodeMulawBufferToPcm8k(mulawBuf);
      const rms = computeRms(pcm8k);

      if (rms > 0.015) {
        isSpeaking = true;
        silenceFrames = 0;
        speechChunks.push(pcm8k);
      } else if (isSpeaking) {
        speechChunks.push(pcm8k);
        silenceFrames++;
        if (silenceFrames >= 38) { // ~760ms trailing silence
          const totalLen = speechChunks.reduce((acc, a) => acc + a.length, 0);
          const merged8k = new Int16Array(totalLen);
          let off = 0;
          for (const chunk of speechChunks) { merged8k.set(chunk, off); off += chunk.length; }
          speechChunks = [];
          isSpeaking = false;
          silenceFrames = 0;

          if (totalLen >= 2400) {
            aiBusy = true;
            const wav16k = buildWavFromInt16(upsample8kTo16k(merged8k), 16000);
            const callerText = await transcribeWavBuffer(wav16k, session.language);
            if (callerText) {
              session.turns.push({ ts: Date.now(), speaker: 'CALLER', text: callerText, mood: 'neutral' });
              broadcastToApps({ type: 'live_transcript', speaker: 'CALLER', text: callerText, intent_tag: 'BRIDGE_HD' });

              const decision = await generateNextReply(session, callerText);
              session.urgency = decision.urgency;
              if (decision.extractedOutcome) session.finalOutcome = decision.extractedOutcome;
              if (decision.isSpam) session.spamFlag = true;

              await speakAndStream(decision.replyText, decision.shouldHangUp);
              return;
            }
            aiBusy = false;
          }
        }
      }
    } else if (evt.event === 'stop') {
      await finalizeCall();
    }
  });

  ws.on('close', finalizeCall);
});

server.listen(PORT, () => {
  console.log(`Two Voice Bridge running on http://localhost:${PORT}`);
  console.log(`  Groq STT/LLM: ${GROQ_API_KEY ? 'READY' : 'MISSING'}`);
  console.log(`  Gemini TTS:   ${GEMINI_API_KEY ? 'READY' : 'MISSING'}`);
  console.log(`  Twilio PSTN:  ${hasTwilio ? 'READY' : 'NOT CONFIGURED (Web Simulator Ready)'}`);
});
