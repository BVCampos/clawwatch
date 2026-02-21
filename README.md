# ClawWatch

A voice assistant client for Wear OS that connects to an OpenClaw gateway server. Speak to your watch, get AI-powered responses read back to you.

## Features

- **Voice-first interaction** -- tap the mic, speak your question, hear the response
- **Streaming responses** -- text appears in real time as the AI generates it, with sentence-by-sentence text-to-speech playback
- **Automatic reconnection** -- exponential backoff reconnects to the gateway if the connection drops
- **Multi-language TTS** -- automatic language detection for English and Portuguese responses
- **Mute toggle** -- silence voice output while still seeing text responses
- **Minimal UI** -- designed for round watch faces with animated connection indicator, mic button, and thinking dots

## Screenshots

<!-- Add screenshots of the watch face in each UI phase -->
| Idle | Listening | Thinking | Speaking |
|------|-----------|----------|----------|
| | | | |

## Requirements

- Android Studio Ladybug (2024.2) or newer
- JDK 17
- Wear OS device or emulator running API 30+ (Wear OS 3+)
- An OpenClaw gateway server to connect to

## Building

1. Clone the repository:
   ```
   git clone https://github.com/BVCampos/clawwatch.git
   cd clawwatch
   ```

2. Open the project in Android Studio, or build from the command line:
   ```
   ./gradlew assembleDebug
   ```

3. Install on a connected Wear OS device:
   ```
   ./gradlew installDebug
   ```

## Configuration

On first launch, open **Settings** (top-right chip) to configure:

- **Gateway URL** -- the address of your OpenClaw gateway server (e.g., `192.168.1.100:18789`)
- **Auth Token** -- your gateway authentication token

## Project Structure

```
app/src/main/java/com/clawwatch/
├── MainActivity.kt              # Single activity entry point
├── ClawWatchApp.kt              # Application class
├── data/
│   ├── OpenClawProtocol.kt      # Wire protocol data classes
│   ├── OpenClawClient.kt        # WebSocket client with auto-reconnect
│   └── SettingsStore.kt         # DataStore-backed preferences
├── viewmodel/
│   └── MainViewModel.kt         # Central ViewModel (voice + network)
├── voice/
│   ├── VoiceInput.kt            # SpeechRecognizer wrapper
│   └── VoiceOutput.kt           # TextToSpeech with streaming support
└── ui/
    ├── MainScreen.kt            # Primary watch face composable
    ├── SettingsScreen.kt        # Gateway URL and token configuration
    ├── navigation/NavGraph.kt   # Wear OS swipe-dismissable navigation
    ├── theme/Theme.kt           # Purple/teal dark theme
    └── components/
        ├── AnimatedMicButton.kt     # Mic button with pulse animation
        ├── AnimatedConnectionDot.kt # Connection status indicator
        └── ThinkingIndicator.kt     # Pulsing dots animation
```

## How It Works

1. The app connects to an OpenClaw gateway server over WebSocket
2. A challenge-response handshake authenticates the client
3. When the user taps the mic, Android's SpeechRecognizer transcribes speech on-device
4. The transcribed text is sent to the gateway as a `chat.send` RPC
5. The gateway streams back response chunks as they are generated
6. Response text is displayed on screen and spoken aloud via Android TTS, sentence by sentence

## Contributing

Contributions are welcome. Please open an issue to discuss proposed changes before submitting a pull request.

1. Fork the repository
2. Create a feature branch (`git checkout -b feature/my-change`)
3. Make your changes and ensure the project builds
4. Submit a pull request

## License

Licensed under the Apache License 2.0. See [LICENSE](LICENSE) for details.
