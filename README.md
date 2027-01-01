# LingoHawk

An offline translator for travellers, for Android 11 and later. 59 languages, no account, no advertising, no server.

- Translates on the phone, also in flight mode, once a language is downloaded
- Voice input in 25 European languages (optional download)
- Reads translations aloud in 58 of the 59 languages
- Translates the result back, so you can check what it says

Translations are made by a machine and can be wrong. Don't rely on them for allergies or medical emergencies.

[Website](https://besoninja.github.io/LingoHawk/) · [Privacy policy](https://besoninja.github.io/LingoHawk/privacy.html) · [How it works](DESIGN.md)

## Build

You need JDK 21 and the Android SDK with `platforms;android-37.2` and `build-tools;37.0.0`.

```bash
export ANDROID_HOME=/path/to/android-sdk
./gradlew build                       # app, tests and lint
./gradlew :translator:assembleDebug   # translator/build/outputs/apk/debug
```

Every dependency is checked against `gradle/verification-metadata.xml`. After changing one, run `scripts/update-verification-metadata.sh` and review the difference.

After changing an English text, update the lists in `feature/translate/i18n` and run `scripts/i18n/build.py`.

## Found a mistake?

Open an issue, or write to orbitalsunrisesoftware@gmail.com. Corrections from native speakers are very welcome: the interface texts were written by AI, and nobody who speaks these languages has reviewed them all.

## Licence

GPL-3.0, with an additional permission for combining it with Google's libraries. See [LICENSE](LICENSE) and [LICENSE.EXCEPTION](LICENSE.EXCEPTION). Voices, models and libraries keep their own licences, listed in the app under "About LingoHawk".
