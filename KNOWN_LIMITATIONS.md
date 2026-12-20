# Known limitations and next engineering tasks

- This source has not been built or tested on a physical device in this environment.
- Android screen capture uses MediaProjection and an ImageReader. OEM-specific behavior, rotation changes, cutouts, and memory pressure need device testing.
- The floating overlay currently provides a compact AI bubble and an expanded panel. BUY/SELL are status labels, not clickable trading actions.
- Screen frames are sent every ~12 seconds to a local FastAPI server. The full screen is captured; there is no automatic private-content redaction. Stop before opening sensitive screens.
- The service currently uses a fixed localhost backend URL. Start the Termux backend first.
- Android notification permission is declared, but the starter does not yet request POST_NOTIFICATIONS at runtime on Android 13+. The foreground service notification still depends on OS behavior; add a runtime permission onboarding step before release.
- Add explicit foreground-service start/stop UX testing, rotation handling, screen-size handling, and robust capture restart handling before release.
- For production, use a backend proxy for Gemini rather than embedding API keys in the APK. This project keeps the key in Termux.
- Verify ExpertOption's current contractual and regional rules before using any screen analysis or overlay with its app. This project intentionally avoids automation, login, private endpoints, and trade execution.
