/**
 * Safe, DRY-RUN-BY-DEFAULT migration utility to move Firestore base64 data-URL
 * images (`data:image/...;base64,...`) into Firebase Storage and replace field values
 * with HTTPS download URLs.
 *
 * USAGE (run locally AFTER Firebase Storage bucket is provisioned and Firestore is backed up):
 *   GOOGLE_APPLICATION_CREDENTIALS=/path/to/creds.json node functions/scripts/migrate_data_urls.js --dry-run
 *   GOOGLE_APPLICATION_CREDENTIALS=/path/to/creds.json node functions/scripts/migrate_data_urls.js --apply
 */
const admin = require("firebase-admin");
const { getFirestore } = require("firebase-admin/firestore");
const crypto = require("crypto");

const APPLY = process.argv.includes("--apply");
const DB_ID =
  process.env.VYBES_FIRESTORE_DATABASE_ID ||
  "ai-studio-android-vybes-1f702227-bd7f-4708-b134-82eaa0770854";

if (!admin.apps.length) admin.initializeApp();
const db = getFirestore(admin.app(), DB_ID);
const bucket = admin.storage().bucket();

function parseDataUrl(value) {
  if (typeof value !== "string" || !value.startsWith("data:image/")) return null;
  const match = value.match(/^data:(image\/[a-zA-Z0-9+.-]+);base64,(.+)$/);
  if (!match) return null;
  const contentType = match[1];
  const ext = contentType.split("/")[1].replace("jpeg", "jpg");
  return { contentType, ext, buffer: Buffer.from(match[2], "base64") };
}

async function uploadBuffer(path, parsed) {
  const token = crypto.randomUUID();
  const file = bucket.file(path);
  await file.save(parsed.buffer, {
    contentType: parsed.contentType,
    metadata: { metadata: { firebaseStorageDownloadTokens: token } },
  });
  return `https://firebasestorage.googleapis.com/v0/b/${bucket.name}/o/${encodeURIComponent(path)}?alt=media&token=${token}`;
}

async function migrateCollection(colName, ownerField, fields) {
  const snap = await db.collection(colName).get();
  let migrated = 0;
  for (const doc of snap.docs) {
    const data = doc.data();
    const owner = String(data[ownerField] || "unknown").replace(/[^a-zA-Z0-9_-]/g, "_");
    const updates = {};
    for (const field of fields) {
      const val = data[field];
      if (typeof val === "string") {
        const parsed = parseDataUrl(val);
        if (parsed) {
          const targetPath = `${colName === "public_profiles" ? "avatars" : colName}/${owner}/${doc.id}_${field}.${parsed.ext}`;
          if (APPLY) {
            updates[field] = await uploadBuffer(targetPath, parsed);
          }
          migrated++;
        }
      } else if (Array.isArray(val)) {
        const nextArr = [];
        let changed = false;
        for (let i = 0; i < val.length; i++) {
          const parsed = parseDataUrl(val[i]);
          if (parsed) {
            const targetPath = `${colName}/${owner}/${doc.id}_${field}_${i}.${parsed.ext}`;
            if (APPLY) {
              nextArr.push(await uploadBuffer(targetPath, parsed));
            } else {
              nextArr.push(val[i]);
            }
            migrated++;
            changed = true;
          } else {
            nextArr.push(val[i]);
          }
        }
        if (APPLY && changed) updates[field] = nextArr;
      }
    }
    if (APPLY && Object.keys(updates).length > 0) {
      await doc.ref.update(updates);
    }
  }
  console.log(`[${APPLY ? "APPLY" : "DRY-RUN"}] ${colName}: ${migrated} data-URL field(s) found`);
}

async function main() {
  await migrateCollection("public_profiles", "userId", ["avatarUrl"]);
  await migrateCollection("posts", "authorId", ["mediaUrl", "mediaUrls", "authorAvatarUrl"]);
  await migrateCollection("reels", "authorId", ["mediaUrl", "authorAvatarUrl"]);
  await migrateCollection("stories", "authorId", ["mediaUrl", "authorAvatarUrl"]);
  console.log(APPLY ? "Migration complete." : "Dry run complete. Re-run with --apply after backup.");
}

main().catch((err) => {
  console.error("Migration failed:", err.message);
  process.exit(1);
});
