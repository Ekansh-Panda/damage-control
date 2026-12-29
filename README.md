# FeriHands

Native Android accessibility & Shizuku automation agent with a 60fps Liquid Glass HUD, multi-provider LLM brain, Keystore-encrypted API vault, voice control, and strict safety gates.

## Direct Install from GitHub

1. Open the **[Latest Release](https://github.com/Ekansh-Panda/damage-control/releases/latest)** on your Android phone (Android 8.0+).
2. Under **Assets**, download **`FeriHands-debug.apk`** and install it. Do not download GitHub's **Source code (zip)**; that is not the app.
   - If Play Protect prompts, tap **More details → Install anyway**.
   - On Android 13+, open **Settings → Apps → FeriHands → ⋮ → Allow restricted settings** so Accessibility can be enabled.
3. Open **FeriHands → SYSTEM → BRIDGE** and grant permissions:
   - **Accessibility Service** (required for eyes & hands)
   - **Notifications** (Android 13+, for foreground kill controls)
   - **Display over other apps** (optional floating bubble)
   - **Battery Optimization Exemption** (prevents background kills)
   - **Shizuku** (optional high-privilege shell bridge via Wireless Debugging; strict argv allowlist, never runs `sh -c`)
4. Open **FeriHands → SYSTEM → MIND**:
   - Choose a provider preset (Gemini, OpenAI, Anthropic, DeepSeek, OpenRouter, Zhipu, Bailian, SiliconFlow, Moonshot, Local/Ollama, or Custom).
   - Paste your API key and tap **SAVE KEY** (automatically encrypted with Android Keystore AES-256-GCM and switches out of Demo Brain mode).
   - Tap **TEST** to verify live connectivity and latency.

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
