# VYBES Google Play Release Readiness Checklist

> **Do not publish automatically.** Complete every manual owner item below before submitting an AAB to Google Play Console.

## 1. Identity & Build Configuration
- **Application ID:** `com.aistudio.vybes.kxzpmr` (unique, finalized)
- **Namespace:** `com.example`
- **App Name:** `VYBES` (≤ 30 chars, clean, no emojis or promotional claims)
- **Version:** `versionCode = 1`, `versionName = "1.0"` (increment `versionCode` for every upload)
- **SDK Levels:** `minSdk = 24`, `targetSdk = 37`, `compileSdk = 37`
- **Release Signing:** Uses environment variables (`KEYSTORE_PATH`, `STORE_PASSWORD`, `KEY_PASSWORD`) with alias `upload`. Keep your upload keystore backed up securely outside Git and enroll in **Play App Signing**.
- **Cleartext Traffic:** Disabled (`android:usesCleartextTraffic="false"`).
- **Minification / Shrink:** Review `isMinifyEnabled = false` in `app/build.gradle.kts` before production launch; enable R8 (`isMinifyEnabled = true`, `isShrinkResources = true`) after verifying ProGuard rules for Moshi/Retrofit/Firebase/Media3.

## 2. Permissions Review (Play Policy Compliant)
| Permission | Justification | Status |
|---|---|---|
| `INTERNET`, `ACCESS_NETWORK_STATE` | Streaming, Firestore sync, API metadata | Install-time |
| `FOREGROUND_SERVICE`, `FOREGROUND_SERVICE_MEDIA_PLAYBACK` | Background audio playback (`mediaPlayback` declared on both services) | Compliant |
| `POST_NOTIFICATIONS` | Playback controls & social alerts on Android 13+ | Runtime |
| `WAKE_LOCK` | Uninterrupted audio playback | Install-time |
| `READ_MEDIA_AUDIO` / `READ_EXTERNAL_STORAGE` (maxSdkVersion 32) | User-requested local device music library | Runtime |
| `RECORD_AUDIO` | Voice messages in Direct Messages only when user taps mic | Runtime |
| `READ_MEDIA_IMAGES` / `READ_MEDIA_VIDEO` | **NOT requested** — uses zero-permission Android Photo Picker | Compliant |

## 3. Data Safety & Privacy Disclosures (Owner Verification Required)
Disclose in Google Play Console → App content → Data safety:
- **Personal Info:** Name, email (private), username, date of birth/age check (13+, private).
- **Photos, Videos & Audio:** User-picked photos/videos/voice notes sent to Firestore/Storage; local device music remains on device.
- **Messages & Social Activity:** Direct messages, posts, reels, stories, comments, likes, follows, playlists.
- **App Activity & Device Info:** Music listening signals (optional/pausable), login session device model/OS version, crash/error diagnostics.
- **Encryption:** Data transmitted over HTTPS/TLS; offline music vault encrypted on device with AES.
- **Account & Data Deletion:** In-app path exists (`Settings → Account → Delete Account`). **Required by Play:** also host a public web deletion request page linked in Play Console.

## 4. Legal Documents & Public URLs
- In-app legal screens (`Privacy Policy`, `Terms & Conditions`, `Community Guidelines`, `Copyright Policy`, `Cookie & Local Storage Policy`, `Data Deletion Policy`) are **marked as DRAFT templates**.
- Owner must replace draft notices, add legal entity name, jurisdiction, support email, and host public HTTPS URLs for Privacy Policy and Account Deletion before submission.

## 5. Content Moderation, Age Rating & Music Licensing
- **UGC Compliance (Play Policy):** In-app reporting (`POST`, `REEL`, `USER`), blocking, restricting, muting, hidden words, and server-verified Admin Moderation Dashboard are implemented.
- **Age Suitability:** `13+` minimum age gate enforced during registration and in `firestore.rules` (`age >= 13`). Complete the IARC questionnaire honestly (User Interact / Digital Content / Music Streaming).
- **Music Streaming Rights:** Verify licensing/API terms for every external audio/lyrics provider before commercial release.
