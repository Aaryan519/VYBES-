# VYBES Production Deployment Guide

This guide lists the **exact manual steps** required to deploy server-side services that cannot be provisioned from the AI Studio Android sandbox (which supports Cloud Firestore Enterprise and Google Sign-In only).

> **Project ID:** `gen-lang-client-0495321550`  
> **Named Firestore Database:** `ai-studio-android-vybes-1f702227-bd7f-4708-b134-82eaa0770854`  
> **Primary Super Admin Email:** `imaryan315@gmail.com`

---

## 1. Authenticate Firebase CLI

Run on your local machine (not inside the sandbox):

```bash
npm install -g firebase-tools
firebase login
firebase use gen-lang-client-0495321550
```

> Confirm you are on the **Blaze (pay-as-you-go)** plan — required for Cloud Functions v2 and Cloud Storage default buckets.

---

## 2. Deploy Firestore & Storage Rules

1. In **Firebase Console → Storage → Get Started**, create the default Storage bucket (choose the same region as your Firestore database).
2. Deploy rules:

```bash
firebase deploy --only firestore:rules,storage
```

> `storage.rules` already targets the named Enterprise database `ai-studio-android-vybes-1f702227-bd7f-4708-b134-82eaa0770854` for private DM media checks.

---

## 3. Build & Deploy Cloud Functions (Node.js 20 TypeScript)

```bash
cd functions
npm install
npm run build
cd ..
firebase deploy --only functions
```

Exported functions:
- `provisionSuperAdmin` — transactional one-time owner bootstrap (verifies `email_verified`, email match, and optional `VYBES_SUPER_ADMIN_UID`)
- `createTeamInvite` — Super Admin only; stores SHA-256 hash only; returns token once
- `acceptTeamInvite` — requires `email_verified === true`; transactional one-time redemption; sets custom claims
- `revokeTeamInvite` — Super Admin only; revokes `PENDING` invites
- `manageTeamMember` — Super Admin only; locks `protectedOwner` / `SUPER_ADMIN`; revokes refresh tokens on `SUSPEND` / `REMOVE`
- `onNotificationCreated` — FCM push delivery respecting per-category user preferences (`notifyLikes`, `notifyComments`, `notifyMessages`, `notifyFollows`, `notifyMentions`, `notifyStories`, `notifyReels`, `notifyRequests`); always delivers `SECURITY` & `TEAM_INVITE`
- `onAnnouncementCreated` — broadcasts active announcements to `vybes_announcements` / `vybes_admins` FCM topics
- `deleteAccountCascade` — releases username reservation, deletes owned posts/reels/stories/highlights/playlists/follows in <=400-doc batches, recursively deletes `users/{uid}`, removes Storage prefixes best-effort, deletes Auth account
- `refreshMusicRecommendations` — server-side taste aggregation honoring `music_prefs/privacy`
- `deleteMediaPrefix` — Admin/Moderator Storage cleanup with immutable audit log entry

### Optional Environment Variable (Recommended)

Before calling `provisionSuperAdmin`, pin the verified UID of `imaryan315@gmail.com` (copy from **Firebase Console → Authentication → Users**):

```bash
firebase functions:secrets:set VYBES_SUPER_ADMIN_UID
```

Or configure `VYBES_SUPER_ADMIN_UID` in Google Cloud Console → Cloud Functions → Environment variables.

---

## 4. Provision Primary Super Admin (`imaryan315@gmail.com`)

1. Sign in once to VYBES using Google Sign-In with `imaryan315@gmail.com` (so Firebase Auth creates the verified user record).
2. Confirm in **Firebase Console → Authentication → Users** that `email_verified` is `true` and copy the UID.
3. Call `provisionSuperAdmin` while authenticated as `imaryan315@gmail.com` (or via Admin SDK script using Application Default Credentials — never commit service-account JSON keys to Git).
4. Force-refresh the ID token inside VYBES (`Settings → VYBES Admin Console → Refresh icon`).
5. Confirm `admin_roles/{uid}` contains `role: "SUPER_ADMIN"`, `status: "ACTIVE"`, and `protectedOwner: true`.

---

## 5. Migrate Existing Data-URL Media to Firebase Storage (Dry-Run First)

Once the Storage bucket is live, run the dry-run migration script locally:

```bash
GOOGLE_APPLICATION_CREDENTIALS=/path/to/local-adc.json \
  node functions/scripts/migrate_data_urls.js --dry-run
```

Inspect the printed counts. When satisfied, back up Firestore first and re-run with `--apply`. Never run without a verified backup.

---

## 6. Enable Firebase Cloud Messaging (FCM)

1. Add `firebase-messaging` (via `libs.firebase.bom`) to `app/build.gradle.kts` when you wire live device token registration.
2. Create Android notification channels matching `functions/src/services.ts`:
   - `vybes_social`
   - `vybes_security`
   - `vybes_announcements`
3. Upload device tokens to `users/{uid}/fcm_tokens/{tokenId}` with fields `{ token, platform: "android", updatedAt }`.
4. Subscribe clients to topic `vybes_announcements` (and verified admins to `vybes_admins`).

---

## 7. Enable SMS Multi-Factor Authentication (Optional, Recommended for Admins)

1. In **Firebase Console → Authentication → Settings → Multi-factor authentication**, upgrade to **Identity Platform** and enable **SMS MFA**.
2. Set SMS region policy and abuse protection (reCAPTCHA / App Check).
3. Implement `PhoneMultiFactorGenerator` enrollment/verification UI in Settings for admin accounts, then toggle `requireAdminMfa` in `Admin Console → Platform Settings`.
4. **Status:** Not active until enabled in Firebase Console and tested with a real SMS test number.
