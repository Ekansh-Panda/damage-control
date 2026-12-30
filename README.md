# FeriHands

Native Android accessibility & Shizuku automation agent with a 60fps Liquid Glass HUD, multi-provider LLM brain, Keystore-encrypted API vault, voice control, and strict safety gates.

## Direct Install from GitHub

1. Open the **[Latest Release](https://github.com/Ekansh-Panda/damage-control/releases/latest)** on your Android phone (Android 8.0+).
2. Under **Assets**, download **`FeriHands-debug.apk`** and install it. Do not download GitHub's **Source code (zip)**; that is not the app.
   - If Play Protect prompts, tap **More details → Install anyway**.
   - On Android 13+, open **Settings → Apps → FeriHands → ⋮ → Allow restricted settings** so Accessibility can be enabled.
3. Open **FeriHands → SYSTEM → BRIDGE** and enable the services you need. Android requires you to approve restricted access in system settings; the app cannot grant these permissions silently:
   - **Accessibility Service** (required for eyes & hands)
   - **Display over other apps** (optional floating bubble)
   - **Battery Optimization Exemption** (prevents background kills)
   - **Shizuku** (optional shell bridge: install and start Shizuku using Wireless Debugging, grant FeriHands access in Shizuku, then enable the bridge; strict command allowlist, never runs `sh -c`)
   - **Notifications** (Android 13+, for the ongoing foreground-task controls)
4. Open **FeriHands → SYSTEM → MIND**:
   - Choose a provider preset (Gemini, OpenAI, Anthropic, DeepSeek, OpenRouter, Zhipu, Bailian, SiliconFlow, Moonshot, Local/Ollama, or Custom).
   - Paste your API key and tap **SAVE KEY** (automatically encrypted with Android Keystore AES-256-GCM).
   - Tap **TEST** to verify live connectivity and latency.

Live Accessibility, AI, and voice are the default. Demo device, scripted brain, and demo voice are opt-in; a missing service, API key, microphone permission, or Shizuku connection is reported as unavailable rather than simulated as success. Shizuku and special Android settings permissions must be granted by the device owner and may be restricted by Android version or OEM.

## Build Locally

```bash
# Generate a debug keystore if missing (it is gitignored)
keytool -genkeypair -keystore debug.keystore -storepass android \
  -alias androiddebugkey -keypass android -keyalg RSA -keysize 2048 \
  -validity 10000 -dname "CN=Android Debug,O=Android,C=US"

chmod +x gradlew
./gradlew :app:testDebugUnitTest :app:assembleDebug --no-daemon
```

APK output: `app/build/outputs/apk/debug/app-debug.apk`

## License

MIT — see [LICENSE](LICENSE).
