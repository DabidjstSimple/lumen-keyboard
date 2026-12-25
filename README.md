# Lumen Keyboard

A fluid, local-first Android keyboard with an iOS-clean keycap mode, real iPhone key sounds, swipe typing, per-app layouts, and a Theme Studio that makes every detail yours.

**Package:** `com.lumen.keyboard` · **Version:** 1.6.0 · **Min Android:** 8.0 (API 26) · **Target:** Android 14 (API 34)

[![Lumen Keyboard desktop preview](preview/screenshots/showcase-desktop.png)](preview/screenshots/showcase-desktop.png)

> **Try the interactive preview:** open [`preview/index.html`](preview/index.html) in any modern browser. It is a single self-contained file with no network requests.
>
> **Install the APK:** [`dist/lumen-keyboard-v1.6.0-debug.apk`](dist/lumen-keyboard-v1.6.0-debug.apk) (4.0 MB, debug-signed).

---

## What makes it different

| Feature | What it does |
| --- | --- |
| **iOS Keycap Mode** | **iOS Light** and **iOS Dark** themes with white/grey keycaps, darker function keys, lowercase keycaps when Shift is off, a clean predictive bar with hairline dividers, a blank spacebar and a keycap magnifier popup. |
| **Quiet iOS feel** | A clean, static backdrop and restrained iOS-style press feedback — no sparks, shockwaves or bouncy entrances. |
| **Flow Pad** | Swipe across the spacebar to scrub the cursor character by character, with a floating offset pill. |
| **Swipe typing** | Slide across letter keys to type a whole word, resolved on-device against your learned words and a common-word list. Three ranked candidates appear in the strip, the word auto-spaces, whole-word backspace removes it, and a thin trail follows your finger. |
| **Fast two-finger typing** | Every finger is tracked by pointer ID. A second finger commits the first key immediately in press order, taps ignore jitter, gaps have no dead zones and edge taps prefer the likely next letter. An optional debug overlay shows touch points and registered keys. |
| **Corrections** | On-device auto-correction, spell-check suggestions, light grammar fixes (repeated word, lone "i", stray space before punctuation) and an optional offensive-word filter. |
| **Smart suggestions** | Word suggestions, next-word predictions, optional contact names (permission asked first), spell fixes and the last copied text — each toggleable. |
| **Shortcuts** | Double-space period, auto-space after punctuation, return to letters after apostrophe, long-press numbers & symbols, flick down for symbols with adjustable sensitivity. |
| **Custom keys & look** | Number row (also in password fields), emoji / language switch / comma / period key toggles, four key fonts, emoji size, themes, font size, key height, one-handed mode, vibration strength, sound volume, key pop-up and long-press delay (default 300 ms). |
| **Accent variants** | Long-press a letter to fan out its accented forms (é, ñ, ü …) and slide to pick one. |
| **Per-app layouts** | Quietly adapts to the field: @/.com on email, domain keys on URLs, brace keys for code, a big Send key in chat, and a minimal private layout for passwords — with a visible CHAT/MAIL/CODE/PRIVATE chip. |
| **iPhone key sounds** | Real iPhone keyboard recordings: a bright tick for letters, a deeper thock for space, and a softer click for function keys. |
| **Clip Vault** | Local clipboard history with pin, paste and delete, adjustable expiry (default 1 hour; pinned clips stay), copied images and screenshots, phone/address/link detection, and recent copied text in the suggestion bar. Password fields and sensitive clips are never saved; captures pause in Incognito. |
| **Phrase Deck** | Quick-reply shortcuts stored on-device and editable in Theme Studio (up to 8). |
| **Theme Studio** | Eight themes (including iOS Light & Dark), accent glow, key radius, key height, fonts, animation energy, one-handed layout, corrections, suggestions, shortcuts, key feedback, clipboard, contact suggestions and alternate app icon — every change applies instantly to a live keyboard preview, and every slider has a **Use default** button. |
| **Incognito mode** | Pauses learning, WPM tracking and clipboard capture, and hides the Clip Vault while active. |

### Customization at a glance

| Control | Options |
| --- | --- |
| Theme | iOS Light, iOS Dark, Aurora, Ember, Ocean, Matcha, Neon, Paper (light) |
| Accent glow | Theme default + 7 colors, blended into a two-tone gradient |
| Corner radius | 6–26 dp (clamped to half the key height). Picking an iOS theme snaps to 9 dp; leaving iOS restores 16 dp unless you changed it. |
| Key height | 44–56 dp |
| Animation | Off, Quick, iOS, Smooth (restrained iOS-style fade and press; no sparks or confetti) |
| One-handed | Center, Left, Right (toolbar button cycles through them) |
| Behavior toggles | Auto-correction, spell check, grammar check, offensive word filter, word / next-word / contact suggestions, emoji / language / comma / period keys, auto-space after punctuation, apostrophe return, long-press symbols, flick down symbols, double-space period, swipe typing, auto-capitalize, Incognito |
| Key press | Haptic toggle + vibration strength, key sounds + volume + style, key pop-ups, long-press delay, alternate app icon |
| Clipboard | History toggle, expiry slider (default 60 min), recent clips in suggestion bar, phone/address detection, recent screenshots; pin and delete in the vault |
| Sliders | Every slider has a **Use default** button |

### Typing behavior

- Three suggestion pills above the keys, driven by a fully on-device engine: ~700 common English words, 58 bigram hints, words you type yourself, contact names (optional) and the last clip. In iOS themes the strip renders as a clean bar with hairline dividers.
- Corrections run locally when you finish a word: confident single-edit auto-correction, spelling suggestions while typing, duplicate-word and lone-"i" grammar fixes, and optional offensive-word masking.
- In iOS themes, letter keycaps show lowercase when Shift is off and uppercase when Shift is active; Shift turns white while active; Return is flat iOS blue for action keys (Send/Go/Search) and grey for a plain newline.
- Shift auto-capitalizes sentences, single tap capitalizes one letter, double tap locks Shift.
- Double-tap space inserts a period and a space. Accepting a suggestion that commits a trailing space lets the very next space tap complete the period.
- Backspace repeats when held.
- Number/symbol layer, optional number row, and a panel bar with ABC / space / backspace for Emoji, Clip Vault and Phrase Deck.
- Enter key adapts to the editor action (Send, Go, Search, Next, Done) and falls back to a newline.

---

## Screenshots

| | |
| --- | --- |
| ![iOS keycap popup](preview/screenshots/showcase-ios-popup.png) **iOS Light · keycap magnifier popup** | ![iOS Dark](preview/screenshots/showcase-ios-dark.png) **iOS Dark** |
| ![Typing with suggestions](preview/screenshots/showcase-typing.png) **iOS suggestions & lowercase keycaps** | ![Clip Vault](preview/screenshots/showcase-clipboard.png) **Clip Vault** |
| ![Phrase Deck](preview/screenshots/showcase-phrase.png) **Phrase Deck** | ![Emoji panel](preview/screenshots/showcase-emoji.png) **Emoji panel** |
| ![Ocean theme, one-handed right](preview/screenshots/showcase-ocean-onehand.png) **Ocean theme · pink accent · one-handed** | ![Neon Theme Studio](preview/screenshots/showcase-neon-studio.png) **Neon theme · Theme Studio** |
| ![Cursor scrub](preview/screenshots/showcase-scrub.png) **Flow Pad cursor scrub** | ![Incognito](preview/screenshots/showcase-incognito.png) **Incognito mode** |
| ![Mobile layout](preview/screenshots/showcase-mobile-typing.png) **Mobile preview** | ![1366×768 laptop](preview/screenshots/laptop-1366x768.png) **1366×768 laptop layout** |

More in [`preview/screenshots/`](preview/screenshots/).

---

## Project structure

```text
lumen-keyboard/
├── app/src/main/
│   ├── AndroidManifest.xml
│   ├── java/com/lumen/keyboard/
│   │   ├── MainActivity.kt          Home screen: setup checklist, live test field
│   │   ├── SettingsActivity.kt      Theme Studio
│   │   ├── KeyboardService.kt       InputMethodService: typing, shift, suggestions, clipboard
│   │   ├── KeyboardView.kt          Canvas-drawn keyboard, panels, gestures and effects
│   │   ├── LumenWidgets.kt          Animated buttons, switches, sliders, theme picker, previews
│   │   ├── Layouts.kt               Key layouts, symbol layer, emoji grid
│   │   ├── Prefs.kt                 Themes, config and SharedPreferences storage
│   │   ├── SuggestionEngine.kt      On-device prefix + next-word suggestions
│   │   ├── ClipboardStore.kt        Local Clip Vault (text + image files)
│   │   ├── ClipDetector.kt          Local phone/address/link/email + sensitivity detection
│   │   ├── Corrections.kt           Auto-correction, spell + grammar helpers
│   │   ├── ContactSuggestions.kt    Optional on-device contact suggestions
│   │   ├── KeyAlternates.kt         Long-press / flick alternate symbols
│   │   ├── TouchMath.kt             Pure hit-testing and gesture rules (unit tested)
│   │   ├── AppIcon.kt               Build info + alternate launcher icon switch
│   │   └── UiUtils.kt               Drawing, color and animation helpers
│   └── res/                         Icons, theme, strings, IME metadata
├── preview/
│   ├── index.html                   Self-contained interactive browser preview
│   └── screenshots/                 Captured states and responsive layouts
├── dist/                            Prebuilt debug APK
├── gradle/wrapper/                  Gradle 8.7 wrapper
├── build.gradle.kts                 AGP 8.5.2, Kotlin 1.9.24
└── app/build.gradle.kts
```

The UI is built with native Android Views and a custom `View` canvas; the only dependencies are `androidx.core:core-ktx:1.13.1` and `androidx.appcompat:appcompat:1.7.0`. JVM unit tests (`./gradlew testDebugUnitTest`) cover hit-testing, gesture rules, corrections, clip detection, contact matching, key alternates and layout weights.

---

## Build from source

**Requirements:** JDK 17 or newer, Android SDK Platform 34, Android SDK Build-Tools 34.0.0. The Gradle wrapper downloads Gradle 8.7 on first run.

1. Point `local.properties` at your SDK (or set `ANDROID_HOME`):

   ```properties
   sdk.dir=/path/to/Android/sdk
   ```

2. Build the debug APK and run lint:

   ```bash
   ./gradlew assembleDebug lintDebug
   ```

3. The APK is written to `app/build/outputs/apk/debug/app-debug.apk`.

On this machine the build was verified with:

```bash
export ANDROID_HOME=/opt/android-sdk
export JAVA_HOME=$(dirname $(dirname $(readlink -f $(command -v java))))
./gradlew assembleDebug lintDebug --console=plain
# BUILD SUCCESSFUL
```

---

## Install and enable

```bash
adb install -r dist/lumen-keyboard-v1.6.0-debug.apk
```

1. Open **Lumen Keyboard** from the app drawer.
2. Tap **Enable keyboard** and turn on **Lumen Keyboard** in the system input method settings.
3. Come back and tap **Choose keyboard**, or use the keyboard switcher in any text field, and pick **Lumen Keyboard**.
4. Type in the **Try it** field on the home screen to confirm it is active.

The app includes shortcuts to the system input method settings and the keyboard picker, and its setup card updates to show whether Lumen is enabled and currently selected.

> The APK in `dist/` is **debug-signed** for direct installation and review. For a wider release, build a release variant signed with your own keystore.

---

## Interactive preview

- Open `preview/index.html` (also live at **https://dabidjstsimple.github.io/lumen-keyboard/preview/**).
- It is a **browser recreation** of the app for reviewing design and interactions before installing anything — it is not the APK running inside the browser.
- The preview opens in the new **iOS Light** theme. Switch between iOS Light, iOS Dark and the six Lumen themes in the Theme panel; each theme swap plays a soft accent wash.
- Type on the phone, hold keys for the keycap popup, drag across keys for the comet trail, drag the spacebar to scrub the cursor, open the Clip Vault / Phrase Deck / Emoji panels, send the mock chat message, and tune every control live.
- Layouts adapt from 390 px phones to wide desktops. On desktop, the phone scales down to keep the full keyboard above the fold on shorter screens such as 1366×768.
- No external fonts, scripts, images or network calls; all icons are inline SVG.

### Preview verification

- **119 automated Playwright checks** in Chromium pass with **0 console or page errors**, covering iOS keycap colors and lowercase labels, popup style, suggestion dividers, theme switching and radius snapping, animation hooks, typing, suggestions, shift, double-space, backspace repeat, spacebar scrubbing, panels, live controls, toggles, chat send/reply, reset, and responsive layouts at 1440×1000, 1366×768, 1280×800, 1024×900 and 390×844.
- Screenshots in `preview/screenshots/` were captured from those runs.

---

## Privacy

- **No `INTERNET` permission** is declared, so nothing can leave the device.
- `VIBRATE` powers adjustable haptic strength. `READ_CONTACTS` is optional: it is only requested when you switch contact suggestions on, names are read on-device, cached in memory, never saved or uploaded.
- Settings, phrase deck, learned words, clips and image clips (private app storage) are stored on the device only.
- No accounts, analytics, ads or cloud sync.
- Incognito mode stops learning new words, clears typing-speed tracking, pauses clipboard capture and shows a paused state instead of the Clip Vault.
- Clipboard capture uses Android's `ClipboardManager` listener while the keyboard service is active; clips flagged sensitive by the system (password fields), one-time codes and card numbers are skipped, and behavior can vary by Android version and OEM clipboard privacy rules.
- Copied images and screenshots are saved as private files inside the app and shared one at a time through a non-exported `FileProvider` when you paste them.

---

## Verification status and limitations

**Verified**

- `./gradlew assembleDebug lintDebug` → `BUILD SUCCESSFUL`.
- Lint: **0 errors**, 53 warnings — 29 `DrawAllocation` in `LumenWidgets.kt` companion views, 18 hardcoded-string (`SetTextI18n`) notices, 2 dependency-update notices, and 4 minor notices (obsolete mipmap qualifier, unused color, custom view constructor, `performClick` accessibility). The main `KeyboardView` canvas has no draw-allocation warnings.
- APK metadata via `aapt`: package `com.lumen.keyboard`, versionCode 11, versionName 1.6.0, minSdk 26, targetSdk 34, launcher aliases `MainLauncher` / `AltLauncher` targeting `MainActivity`, IME service `KeyboardService` with `BIND_INPUT_METHOD`.
- APK signature via `apksigner`: v2 scheme verified (debug keystore).
- Interactive preview: 119/119 automated checks, 0 errors.

**Not yet verified**

- The APK has **not been installed or run on a physical Android device or emulator**. Compilation, lint, manifest metadata and signing are verified, but on-device behavior (IME lifecycle, OEM clipboard rules, haptics, audio focus) still needs a real-device pass and is likely to surface small fixes.

**Known limitations**

- Debug-signed build only; no release keystore or Play Store packaging yet.
- Suggestions are English-only with a compact on-device dictionary (~700 words + 58 bigrams + your learned words). There is no cloud or LLM prediction.
- Flow Pad scrubs the cursor; it is not swipe-to-type gesture typing.
- Emoji panel is a fixed set of 40 emoji with no search or skin-tone variants.
- On short screens, the desktop preview scales the phone below 100%; the native app itself is unaffected.
- The iOS themes recreate the iPhone keyboard look with Android system sans-serif type and Lumen's own toolbar/panels; they are not a pixel copy and do not use Apple's SF font.

---

## Repository

Published at **https://github.com/DabidjstSimple/lumen-keyboard**.

- Source, preview and screenshots live in the repository.
- The debug APK is attached both in [`dist/`](dist/) and to the [v1.1.0 release](https://github.com/DabidjstSimple/lumen-keyboard/releases/tag/v1.1.0).
- Use GitHub's **Code → Download ZIP** for a source snapshot.
