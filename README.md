# Two AI: Voice-First Personal Assistant

Two AI is a voice-first, internet-connected personal assistant built for Android using Kotlin, Jetpack Compose, Material 3, and a modern dual-engine AI architecture.

## Design Philosophy: "A Pearl of Light in the Night"
- **Theme:** Deep indigo night background (`#06050E`), warm marigold accent (`#FFB547`), lotus pink (`#FF6FAE`), and lagoon teal (`#3FE0D0`).
- **Typography:** Instrument Serif display paired with Manrope body typography bundled locally in `res/font/`.
- **Living 3D Orb:** 7 interactive styles (Pearl, Archer, Energy, Minimal, Glass, Aurora, Plasma) reactive to voice amplitude, state, and tilt.

## AI Engine Architecture
Two AI connects independently to two API backends:
1. **Groq Key (`key_groq`):** Powers typed chat, multi-turn reasoning, and tool calling loops (`llama-3.3-70b-versatile`, `qwen/qwen3.8-27b`).
2. **Gemini Key (`key_gemini`):** Powers real-time voice mode (Gemini Live WebSocket / REST pipeline), web grounding with Google Search, image analysis, and Website Forge (`gemini-3.8-flash`).

### API Key Security
- Keys are typed by the user in Settings -> AI Engines.
- Keys are encrypted with **AES-GCM** using the hardware-backed **Android Keystore** (`KeyVault`).
- Keys are never logged or exported.

## Safe Stubs & Flavors
- **Direct Mode:** Enables full accessibility gestures, WhatsApp automated sending, and social media posting.
- **Play Mode:** Safely delegates actions to standard Android system dialers and composers with zero accessibility dependencies.

## Website Forge
Say *"Two, ek cafe ki website banao"* in voice or typed chat. Two launches an immersive 3D build scene with live progress across 6 monotonic stages, then delivers a fully animated, responsive website with interactive Three.js hero elements.

## Testing & Verification
Run unit tests with:
```bash
gradle testDebugUnitTest
```
Access the **Connection Doctor** in-app from Settings -> Connection Doctor to run live probes against network, Groq, Gemini, and audio components.

## Direct APK Distribution & Download Page
- **Landing Page:** `docs/index.html` (ready for GitHub Pages from `main` -> `/docs`, auto-detects the repo's latest GitHub Release `.apk`).
- **Auto-Build Workflow:** `.github/workflows/release-apk.yml` builds and publishes `two-ai.apk` to GitHub Releases on `v*` tags or manual trigger.
- **Setup Guide:** See `docs/GITHUB_RELEASE_SETUP.md` for step-by-step instructions.

