# Google Health Logger

An Android app built with Jetpack Compose and Material 3 that analyzes meal photos, nutrition labels, and food notes using the Google Gemini API, then logs the resulting calories and macronutrients directly to Android **Health Connect**.

## Features

- **Photo & Text Nutrition Analysis:** Capture photos with your camera, attach multiple images from your gallery, and/or describe portions in text (e.g., `"Log 25g of this"`, `"3 cooked breasts"`, `"Ate 2/3 of bowl"`). Each query runs as a fresh, stateless Gemini request.
- **Free & Paid Gemini Tier Failover:** Supports separate API keys for the Free Tier (`gemini-4-helium`) and Paid Tier (`gemini-4-neon`). When **Try Free Tier API Key first** is checked, the app attempts the free tier and automatically falls back to the paid tier if the free tier fails or is busy.
- **Review, Edit & Automatic Portion Scaling:** Inspect and edit multi-item estimates (name, quantity, unit, calories, protein, carbs, fat, fiber). Changing a food item's quantity proportionally scales its macros.
- **Health Connect Integration:** Log entries to Health Connect, update previously logged entries in place, duplicate them as new entries, or delete logged records directly from the app.
- **Meal & Timestamp Controls:** Pick any date and time, use the **Now** or **End of day** (previous day at 11:59 PM) presets, and choose a meal type or rely on automatic meal detection:
  - `07:00–13:59`: Breakfast
  - `14:00–18:59`: Lunch
  - `19:00–23:59`: Dinner
  - Otherwise: Snack
- **Local Query History:** Retains up to 50 recent queries (notes, photos, parsed items, and Health Connect record links) on device.
- **Material You Dynamic Theme:** Adapts automatically to system light/dark mode and wallpaper colors.

---

## Obtaining a Gemini API Key

To analyze food entries, you need at least one API key from **Google AI Studio**.

### 1. Create a Free Tier API Key (No Credit Card Required)

1. Go to [Google AI Studio](https://aistudio.google.com/) (or directly to [aistudio.google.com/api-keys](https://aistudio.google.com/api-keys)) and sign in with your Google account.
2. Review and accept the Terms of Service if prompted.
3. Open **Get API key** (or **Dashboard → API keys** in the left sidebar) and click **Create API key**.
4. Choose an existing Google Cloud project or let Google AI Studio create a new default project for you.
5. Copy the generated API key.
6. Open **Google Health Logger** on your Android device and paste the key into the **Free Tier API Key (Primary)** field.

> **Note on the Free Tier:** Free Tier keys use `gemini-4-helium` with lower rate limits, and Google may use prompts and responses to improve its products. Check the **Rate limit** page in Google AI Studio to see your project's current limits.

### 2. Optional: Set Up a Paid Tier API Key (Fallback or Primary)

The Paid Tier uses `gemini-4-neon`, provides significantly higher rate limits, and does not use your prompts or images to improve Google products.

1. In [Google AI Studio](https://aistudio.google.com/), open **Projects** or **Billing** from the sidebar.
   - *Tip:* Because Gemini API billing and rate limits apply **per Google Cloud project**, create or select a **separate** Google Cloud project for your Paid Tier key if you want to keep both a Free Tier key and a Paid Tier fallback key active at the same time.
2. Link a Google Cloud billing account to that project and add Prepay credits (standard minimum is $5; you can also configure spend caps or disable auto-reload to limit spending).
3. Under **API keys**, click **Create API key** for your billed project and copy the key.
4. Paste it into the **Paid Tier API Key (Fallback if 503/Busy)** field in the app.
   - Keep **Try Free Tier API Key first** checked to use the free key first and fall back to the paid key automatically on errors/rate limits.
   - Uncheck **Try Free Tier API Key first** (or leave the Free Tier key blank) to send all requests directly to the paid tier.

> **Key Storage & Privacy:** API keys are saved locally on your device in app-private `SharedPreferences` and are only sent directly to `generativelanguage.googleapis.com` when you tap **Analyze with Gemini**. Never commit your API keys to source control.

---

## Requirements

- **Android:** API level 37 (`minSdk = 37`, `targetSdk = 37`, `compileSdk = 37`)
- **Health Connect:** Available on device with **Nutrition (Write)** permission granted when prompted
- **Permissions Used:**
  - `android.permission.INTERNET` — communicates with the Gemini REST API
  - `android.permission.health.WRITE_NUTRITION` — writes, updates, and deletes nutrition records in Health Connect

---

## Installing & Building

### Download Signed Pre-release APK (and Obtainium Support)

Every push to `master` automatically builds a signed release APK with a UTC timestamp version (`<baseVersion>.YYYYMMDD.HHMMSS`, e.g., `1.1.20261224.194829`) and a monotonically increasing `versionCode`, publishes it as a pre-release tagged `v<version>` on the **Releases** page, and cleans up the previous rolling pre-release.

- **Obtainium:** Add this repository's GitHub URL, enable **Include pre-releases**, and leave **Verify 'Latest' Tag** off. Because each rolling pre-release uses a unique timestamped tag matching the APK's `versionName`, Obtainium detects updates automatically.
- Workflow runs in [`.github/workflows/android-build.yml`](.github/workflows/android-build.yml) also attach `app-debug` and `app-release` APK artifacts under the **Actions** tab.

### Build Locally

**Prerequisites:**
- **JDK 25** (configured via [`gradle/gradle-daemon-jvm.properties`](gradle/gradle-daemon-jvm.properties))
- **Android SDK** with `platform-tools`, `platforms;android-37.0`, and `build-tools;37.0.0`

**Release Signing (Local):**

Place your release keystore (`release.jks`) and a `keystore.properties` file in the project root (both are excluded from Git via [`.gitignore`](.gitignore)):

```properties
storeFile=release.jks
storePassword=<your-store-password>
keyAlias=release
keyPassword=<your-key-password>
```

If `keystore.properties` (and the `SIGNING_*` environment variables) are not present, `:app:assembleRelease` produces an unsigned APK.

**Commands:**

```bash
# Run local unit tests
./gradlew :app:testDebugUnitTest

# Build debug APK
./gradlew :app:assembleDebug

# Build signed release APK
./gradlew :app:assembleRelease
```

Built APKs are written to `app/build/outputs/apk/debug/` and `app/build/outputs/apk/release/`.

### Configuring Signed Builds in GitHub Actions

To enable signed release builds and automatic updates to the rolling `latest` pre-release on pushes to `master`, add the following repository secrets in GitHub under **Settings → Secrets and variables → Actions → New repository secret**:

| Secret Name | Value |
| :--- | :--- |
| `KEYSTORE_BASE64` | Base64-encoded contents of `release.jks` (single line, no line breaks) |
| `KEYSTORE_PASSWORD` | `storePassword` value from `keystore.properties` |
| `KEY_ALIAS` | `keyAlias` value from `keystore.properties` (e.g., `release`) |
| `KEY_PASSWORD` | `keyPassword` value from `keystore.properties` |

Generate the `KEYSTORE_BASE64` value locally:

```bash
# macOS (copies directly to clipboard)
base64 -i release.jks | tr -d '\n' | pbcopy

# Linux
base64 -w 0 release.jks
```

> **Important:** Back up `release.jks` and `keystore.properties` securely (e.g., in a password manager). If the signing key is lost, future builds signed with a different key cannot be installed over existing installations without uninstalling the app first. Also ensure **Settings → Actions → General → Workflow permissions** allows GitHub Actions to create/update releases (or relies on the workflow's `contents: write` permission).
