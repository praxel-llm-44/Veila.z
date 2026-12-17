# Veila

A real-time, AI-powered screen filter. Content the user (or their parents) chose not to see is blurred the moment it appears, with a short explanation. Everything else stays untouched.

## Architecture: four layers

| Layer | What | Where | Latency |
|---|---|---|---|
| 1. Network filter | Blocks known bad domains and ad servers (DNS / local VPN) | Phone | ~0, before display |
| 2. On-device AI | Detects clear-cut content and blurs it immediately | Phone, offline | ~0.1 s |
| 3. Fast recognition server | Decides borderline cases while they are already blurred ("blur first, check later") | GPU server close to users | ~0.2 s |
| 4. The brain (LLM) | Turns free-text rules into a policy, reviews mistakes, writes reports | Cloud, never in the blocking path | background |

Exposure in the blocking path is zero: whenever layer 2 is unsure, it blurs first and only un-blurs if layer 3 says the content is fine.

### Platforms

- **Android** (first): Accessibility service + MediaProjection capture + overlay window with blur, on-device classifier, local VPN for DNS filtering.
- **iPhone**: Apple does not allow drawing over other apps, so iOS uses a Safari Web Extension (blur inside web pages), an in-app browser, the Screen Time API (app blocking with a custom shield, removal protection) and a content filter / DNS for ads.

## Repository layout

```
web/      Next.js app (deployed on Vercel): landing page, rules builder, blur demo, API
android/  The Android app: accessibility service, on-device image model, blur overlays
design/   Logo explorations and the chosen logo
```

### Web API

- `POST /api/policy/compile` `{ "rules": "free text" }` → `{ "policy": Policy }`
  Layer 4: Claude turns free-language rules (Hebrew or English) into a strict policy. See `web/lib/policy.ts` for the schema, which is the contract the phone app enforces.
- `GET /api/health` → service status and whether the AI key is configured.

### Running locally

```bash
cd web
npm install
ANTHROPIC_API_KEY=... npm run dev
```

### Android app

```bash
cd android
./gradlew assembleDebug   # needs the Android SDK (ANDROID_HOME)
# APK: android/app/build/outputs/apk/debug/app-debug.apk
```

- `VeilaAccessibilityService` reads the screen tree (text, URL bar, foreground app), takes a screenshot (Android 11+), runs the image model on every visible image and draws veils.
- `NsfwClassifier` runs `assets/nsfw.tflite` (MobileNetV2, 5 classes, converted from the MIT-licensed nsfwjs model) fully offline.
- `VeilOverlay` draws the blur + Veila card as accessibility overlay windows.
- Rules are compiled by the web API (`/api/policy/compile`) and stored on the phone; a parent PIN protects them.

### Deploying

The `web/` folder deploys to Vercel as-is. Set the environment variable `ANTHROPIC_API_KEY` in the Vercel project settings.

## Roadmap

1. ✅ Policy contract, rules compiler (layer 4), rules builder and blur demo
2. ✅ Android app: overlay blur, text/app/site blocking, screenshot pipeline
3. ✅ On-device image classifier (layer 2) and per-image hash cache
4. Fast recognition server (layer 3) and shared hash cache
5. Device pairing, parent dashboard, reports, tamper protection
6. iOS: Safari extension, in-app browser, Screen Time integration
