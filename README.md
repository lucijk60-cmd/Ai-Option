# TradeMind AI — Full Android + Termux source project

A signal-only Android assistant with:
- Native Android app (Kotlin): permission flow, draggable floating bubble, expanded BUY/SELL/WAIT panel, visible foreground capture service.
- Termux Python backend: Gemini vision analysis of user-authorized screen frames, conservative WAIT fallback, local JSON signal journal.
- No ExpertOption login, no hidden/private API, no button clicking, no trade execution, no accessibility automation.

## Important platform and trading limitations
1. This is source code, not a signed APK. Build it with Android Studio or Gradle on a computer with Android SDK.
2. The Android app requires the user to explicitly grant overlay permission and Android screen-capture consent. Android shows its own screen-sharing indicator/notification.
3. Screen capture can capture sensitive information. Only start it while the chart is visible. Stop it before opening account, payment, password, or personal-information screens.
4. The Python backend receives frames from the phone over loopback (`127.0.0.1`). Gemini receives the frame to analyze it. Do not use if you do not consent to that data transfer.
5. Gemini visual analysis is not a verified market feed. It can be delayed or wrong. A confidence score is not a win probability. OTC quotes and third-party feeds may differ.
6. This project does not establish that ExpertOption permits screen capture or third-party chart analysis. Review its current terms and obtain clarification from ExpertOption before using it with their platform.
7. It never opens/closes trades. BUY/SELL are analytical labels only; WAIT is the safe default.

## Part A — Termux backend
Install Termux from a trusted official source. In Termux:

```bash
pkg update && pkg upgrade -y
pkg install python -y
termux-setup-storage
mkdir -p ~/trademind
```

Copy the `termux_backend` folder into `~/trademind/termux_backend`, then:

```bash
cd ~/trademind/termux_backend
python -m venv .venv
source .venv/bin/activate
pip install -r requirements.txt
export GEMINI_API_KEY='YOUR_GEMINI_API_KEY'
export GEMINI_MODEL='gemini-2.5-flash'
python server.py
```

Keep this Termux session running. The API listens only on `127.0.0.1:8765`, not on your Wi-Fi or the public internet.
If the selected Gemini model is unavailable, choose a currently supported vision-capable model in Google AI Studio and set `GEMINI_MODEL`.

## Part B — Android app
Open the `android` folder in Android Studio. Use JDK 17 and install Android SDK 35. Sync Gradle and build the debug APK.

The app expects the Termux backend at `http://127.0.0.1:8765/analyze`.
On Android, `127.0.0.1` is the same phone. Do not change this to a public IP.

### Run sequence
1. Start the Termux backend and keep it running.
2. Install and open the Android app.
3. Enter the backend address (default is correct).
4. Grant “Display over other apps” when Android asks.
5. Tap Start Assistant and approve Android's screen-capture prompt.
6. Open the chart only after the capture session starts.
7. Tap the floating bubble to expand/collapse the panel.
8. Tap Stop in the app or notification to remove overlays and end capture.

The app starts in compact mode: one draggable bubble. Tapping it expands two separate circular BUY and SELL indicators plus WAIT/status text. They are indicators, not action buttons.

## Build debug APK
From `android/` on a computer with Android SDK:
```bash
./gradlew assembleDebug
```
On Windows:
```bat
gradlew.bat assembleDebug
```
APK output:
`android/app/build/outputs/apk/debug/app-debug.apk`

## Troubleshooting
- Backend offline: start `python server.py` in Termux and verify `http://127.0.0.1:8765/health` from the same phone.
- Gemini key error: set `GEMINI_API_KEY` in the same Termux session.
- Permission error: grant overlay permission in Android Settings; screen capture consent must be granted each session.
- No signal: this is intentional when image quality is low, chart labels are unclear, or Gemini is uncertain.
- Android may stop Termux in the background due to battery optimization. Allow Termux background activity if needed; do not disable Android security controls.

## Privacy and safety
- No account credentials are requested or stored.
- No screenshots are saved by default; only signal JSON records are written locally in `signals/`.
- Frames are sent to Gemini only after you start the capture session.
- Stop capture immediately before showing private content.
- No auto-trading, no click automation, no browser automation, no hidden API, no reverse engineering.
