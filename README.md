# MYRA — AI Companion (Android)

MYRA is a modern Android AI assistant built with **Kotlin**, **Jetpack Compose**, **Material 3**, **Hilt**, **Firebase Authentication**, **Cloud Firestore**, **Firebase AI Logic (Gemini 3.1 Flash-Lite + Gemini Live API)**, and **Android Keystore** encryption.

## Key Capabilities

- **Futuristic Opening Animation**: Glowing MYRA emblem, rotating orbital rings, cosmic particles, and smooth transition.
- **Google Sign-In & Session Management**: Jetpack Credential Manager (`GetSignInWithGoogleOption` / silent `GetGoogleIdOption`) integrated with Firebase Authentication and user-isolated Firestore profiles.
- **8-Step Personalized Onboarding**: Name/profile calibration, language selection, AI personality presets, MYRA voice signature, Gemini AI test, microphone & optional notification permissions, and confirmation summary.
- **Low-Latency Text Chat (Default Home Screen)**:
  - Default low-latency model **`gemini-3.1-flash-lite`** alongside `gemini-3.8-flash`, `gemini-3.5-flash-lite`, `gemini-4-argon`, or custom model IDs.
  - Streaming responses, Markdown + copyable syntax-highlighted code blocks, copy message, regenerate, stop generation, rename/delete conversations, and zero-permission Android Photo Picker image attachments.
- **Real-Time Gemini Live Voice Orb**:
  - Bidirectional 16 kHz PCM microphone capture (with Acoustic Echo Canceler, Noise Suppressor, and AGC) and 24 kHz PCM audio playback via `Firebase.ai.liveModel(...)`.
  - Independent Live model configuration (`gemini-3.1-flash-live-preview`), voice presets (`Aoede`, `Zephyr`, `Puck`, `Fenrir`, `Charon`, `Kore`, `Sulafat`, `Orus`), VAD sensitivity, barge-in interruption support, mute/unmute, live transcriptions, and custom 7-state animated **MYRA Voice Orb** (`Idle`, `Connecting`, `Listening`, `Thinking`, `Speaking`, `Interrupted`, `Error`).
- **Centralized Settings & API Key Vault**:
  - Independent Text and Voice model configuration, temperature & max output token controls, live connection diagnostics, and 11 dedicated settings screens.
  - Optional BYOK API keys encrypted on-device with **Android Keystore AES-256-GCM** (`KeystoreCryptoManager`), masked in UI, and never logged or hardcoded.

## Architecture

- **UI Layer**: Jetpack Compose + Material 3 (`presentation/`, `authentication/`, `onboarding/`, `chat/`, `voice/`, `history/`, `settings/`, `navigation/`)
- **State Management**: `@HiltViewModel` + `StateFlow` + `collectAsStateWithLifecycle`
- **Data & Cloud Layer**:
  - `FirestoreRepository`: Real-time listeners and CRUD for `users/{uid}`, `users/{uid}/conversations/{cid}`, and `messages/{mid}` using the provisioned Firestore database (`R.string.firestore_database_id`).
  - `SettingsRepository`: Jetpack DataStore Preferences paired with `KeystoreCryptoManager`.
  - `GeminiTextService` & `GeminiLiveService`: Firebase AI Logic + App Check primary routing, plus optional BYOK OkHttp SSE text path.

## Firebase Setup & Requirements

1. **Firebase Project & `google-services.json`**:
   - Ensure `app/google-services.json` and `app/src/main/res/values/firebase_applet_config.xml` match your Firebase project and package ID (`com.aistudio.myra.qvxkmp`).
2. **Authentication**:
   - Google Sign-In is enabled out of the box.
   - To additionally enable Email/Password sign-in in your own Firebase deployment, enable the Email/Password provider inside **Firebase Console -> Authentication -> Sign-in method**.
3. **App Check**:
   - `AppCheckInitializer.kt` configures Play Integrity for release builds and `DebugAppCheckProviderFactory` for debug builds before Compose/ViewModels initialize.
   - For local debug builds without AI Studio auto-injected tokens, add your debug token in Firebase Console -> App Check.
4. **Firestore Security Rules (`firestore.rules`)**:
   - Rules restrict every read/write to `request.auth != null && request.auth.uid == userId` and validate immutable schema fields.
   - Deploy rules via Firebase CLI or the project's deployment pipeline.

## Building in Android Studio

- **Minimum SDK**: Android 8.0 (API 26)
- **Target / Compile SDK**: API 36
- Open the project in Android Studio Ladybug+ / Narwhal+ (AGP 9.x compatible, Hilt `2.59.1`), sync Gradle, and run the `app` configuration.
