# VYBES Production Deployment & Shared-Project Isolation Guide

> **Firebase Project ID:** `gen-lang-client-0495321550` *(shared with 3 sibling apps)*  
> **VYBES Application ID:** `com.aistudio.vybes.kxzpmr`  
> **Named Firestore Database:** `ai-studio-android-vybes-1f702227-bd7f-4708-b134-82eaa0770854`  
> **Sibling Apps (DO NOT modify):** `com.aistudio.betadrop.kxmpzq`, `com.aistudio.studenthub.kqzmx`, `com.aistudio.vybes.krmvpx`  
> **Suggested Dedicated Storage Bucket:** `vybes-kxzpmr-media`  
> **Suggested Dedicated Functions Codebase:** `vybes-kxzpmr`  
> **Primary Super Admin Email:** `imaryan315@gmail.com`

---

## 1. Authenticate & Audit Live Shared Resources First

Run locally (never inside the sandbox):

```bash
firebase login
firebase use gen-lang-client-0495321550
firebase functions:list --project gen-lang-client-0495321550
```

Before deploying anything, verify in Firebase Console:
1. Whether Blaze billing is enabled.
2. Whether any sibling app already deploys Cloud Functions under `codebase: "default"` or shares any of the 10 VYBES function names.
3. Whether any sibling app stores files in the shared default Storage bucket (`gen-lang-client-0495321550.firebasestorage.app`).

---

## 2. Custom Claims Namespace (Hardened)

VYBES uses strictly namespaced Firebase Auth custom claims so sibling apps cannot collide with or elevate into VYBES admin access:

- `vybesSuperAdmin` (`boolean`)
- `vybesRole` (`"SUPER_ADMIN" | "ADMIN" | "MODERATOR" | "MUSIC_MANAGER" | "SUPPORT" | "ANALYTICS" | "CUSTOM"`)
- `vybesPermissions` (`string[]`)

Generic `role`, `superAdmin`, and `permissions` claims are **never trusted** by VYBES Cloud Functions, `firestore.rules`, `storage.rules`, or `AdminRepository.kt`. Server-side claim updates always read existing `userRecord.customClaims`, merge or strip ONLY VYBES keys, and preserve all unrelated sibling-app claims.

---

## 3. Dedicated Storage Bucket Isolation (`VYBES_STORAGE_BUCKET`)

Do **not** deploy default-deny `storage.rules` to `gen-lang-client-0495321550.firebasestorage.app` if any sibling app uses it.

1. Create a dedicated bucket (suggested: `vybes-kxzpmr-media`) in the same region as your Firestore database.
2. Configure environment variable on Cloud Functions:
   ```bash
   VYBES_STORAGE_BUCKET=vybes-kxzpmr-media
   ```
   If `VYBES_STORAGE_BUCKET` is absent or points to `gen-lang-client-0495321550.firebasestorage.app`, `deleteMediaPrefix` and `migrate_data_urls.js` **fail safely** instead of touching the shared default bucket, and `deleteAccountCascade` skips Storage cleanup (`storageCleanup: "SKIPPED_BUCKET_NOT_CONFIGURED"`).
3. Bind `storage.rules` exclusively to the dedicated bucket using a Firebase deploy target in `.firebaserc` + `firebase.json` before running `firebase deploy --only storage:vybes-media`.

---

## 4. Cloud Functions Codebase Isolation (`vybes-kxzpmr`)

`firebase.json` currently keeps `"codebase": "default"` until live `firebase functions:list` is verified, because blindly changing `codebase` after a `default` deployment can orphan or duplicate live functions.

Once you confirm no sibling app conflicts (or after retiring old `default` VYBES-only deploys):
```json
"functions": [
  {
    "source": "functions",
    "codebase": "vybes-kxzpmr",
    "ignore": ["node_modules", ".git", "firebase-debug.log", "firebase-debug.*.log", "*.test.js"],
    "predeploy": ["npm --prefix \"$RESOURCE_DIR\" run build"]
  }
]
```
Then deploy strictly that codebase:
```bash
firebase deploy --only functions:vybes-kxzpmr --project gen-lang-client-0495321550
```

All 10 exported functions remain intact (`provisionSuperAdmin`, `createTeamInvite`, `acceptTeamInvite`, `revokeTeamInvite`, `manageTeamMember`, `onNotificationCreated`, `onAnnouncementCreated`, `deleteAccountCascade`, `refreshMusicRecommendations`, `deleteMediaPrefix`). Both Firestore triggers bind explicitly to `ai-studio-android-vybes-1f702227-bd7f-4708-b134-82eaa0770854`.

---

## 5. Account Deletion & Refresh-Token Revocation (Shared Auth)

Because Firebase Auth is shared across all 4 apps:
- **Default deletion (`Settings → Delete Account`)** deletes **only VYBES data** inside the named VYBES database (and dedicated Storage prefixes when `VYBES_STORAGE_BUCKET` is set) and signs out locally — preserving the user's login for sibling apps.
- **Irreversible shared Auth identity deletion** is strictly opt-in:
  - Client UI: user must check the opt-in box AND type `DELETE`.
  - Server callable `deleteAccountCascade`: requires `{ deleteSharedAuthIdentity: true, confirmDeleteSharedIdentity: "DELETE_SHARED_AUTH_ACCOUNT" }`.
- **Team member suspension/removal (`manageTeamMember`)**: marks `admin_roles/{uid}` `SUSPENDED` / deletes it and strips ONLY VYBES custom claims. Shared `revokeRefreshTokens(targetUid)` is **not** called silently; pass `revokeSharedAuthSessions: true` only when you intentionally want to sign that user out of all 4 apps.

---

## 6. Data-URL Media Migration (Dry-Run First)

```bash
export VYBES_STORAGE_BUCKET=vybes-kxzpmr-media
GOOGLE_APPLICATION_CREDENTIALS=/path/to/local-adc.json \
  node functions/scripts/migrate_data_urls.js --dry-run
```

Covers `public_profiles.avatarUrl`, `posts.{mediaUrl,mediaUrls,authorAvatarUrl}`, `reels.{mediaUrl,authorAvatarUrl}`, `stories.{mediaUrl,authorAvatarUrl}`, and `notes.authorAvatarUrl`. Back up Firestore (`gcloud firestore export`) before running with `--apply`. Never pass the shared default bucket unless you have verified it is unused by sibling apps.

---

## 7. SMS Multi-Factor Authentication (Project-Wide Impact)

Enabling Identity Platform and SMS MFA in **Firebase Console → Authentication → Settings → Multi-factor authentication** applies **project-wide** to all 4 Android apps sharing `gen-lang-client-0495321550`.

- **VYBES (`com.aistudio.vybes.kxzpmr`):** Implements both enrollment (`SmsMfaEnrollmentDialog`) and email/password login challenge handling (`FirebaseAuthMultiFactorException` → `SmsMfaChallengeDialog`), preserving Google Sign-In.
- **Sibling app compatibility requirement:** Any user who enrolls in SMS MFA will be challenged during email/password login in **every** app sharing this Auth pool. Sibling apps must either handle `FirebaseAuthMultiFactorException` or avoid sharing accounts with MFA-enrolled VYBES users.
- **Status:** NOT enabled in Firebase Console yet; requires owner activation and real-device SMS testing.
