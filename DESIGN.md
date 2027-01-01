# How LingoHawk works

LingoHawk started as part of a project called Unilingo, and the code still uses that name in its packages.

| Module | What it does |
|---|---|
| `translator` | The app: start-up, wiring, Android's speech engine, network and country |
| `feature/translate` | All screens, and the texts in 59 languages (`feature/translate/i18n`) |
| `core/domain`, `core/model` | Rules and types, plain Kotlin without Android |
| `core/translation`, `core/translation-mlkit` | Translation. Only the second may use ML Kit |
| `core/speech-sherpa` | Voice input and the app's own voices. Only this module may use sherpa-onnx |
| `core/data` | Settings. Nothing the user typed is stored |
| `core/designsystem` | Colours and shared parts of the screens |

## Translation
Google ML Kit translates on the phone. Android 11 or later is required, because older versions cannot stop ML Kit from writing the text to the system log. There is no cloud translation, not even as a fallback.

## Voice input
NVIDIA's Parakeet TDT 0.6B v3 runs through sherpa-onnx. It is an optional 671 MB download from Hugging Face at a fixed version, and every file is checked against a fixed SHA-256. Recordings stay in memory.

## Reading aloud
1. **Google's offline voices** come first, wherever there is one.
2. **The app's own voices:** Afrikaans, Irish, Maltese and Persian, downloaded on request and checked the same way.
3. **eSpeak NG,** a separate app, for Belarusian, Esperanto, Georgian, Haitian Creole and Macedonian. It is used only after the user agrees.
4. **Galician** is text only.

A voice that works online is used only when the user taps "Speak online" and has agreed that the text may leave the phone. Nothing falls back to one by itself.

eSpeak NG must not be built into the app. It is GPL-3.0 without an exception, and the app contains ML Kit, which is proprietary. The Afrikaans and Persian voices use word lists instead, made once on a computer (`scripts/voices`).

## Country suggestions
The country comes from the mobile network, which needs no permission. Approximate location is used once, only when the user asks for it and the network does not know the country.
