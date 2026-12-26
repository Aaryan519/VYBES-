/**
 * Safe, DRY-RUN-BY-DEFAULT migration utility to move Firestore base64 data-URL
 * images (`data:image/...;base64,...`) into Firebase Storage and replace field values
 * with HTTPS download URLs.
 *
 * USAGE (run locally AFTER Firebase Storage bucket is provisioned and Firestore is backed up):
 *   GOOGLE_APPLICATION_CREDENTIALS=/path/to/creds.json node functions/scripts/migrate_data_urls.js --dry-run
 *   GOOGLE_APPLICATION_CREDENTIALS=/path/to/creds.json node functions/scripts/migrate_data_urls.js --apply
 */
const crypto = require("crypto");

const DEFAULT_DB_ID = "ai-studio-android-vybes-1f702227-bd7f-4708-b134-82eaa0770854";
const SHARED_DEFAULT_STORAGE_BUCKET = "gen-lang-client-0495321550.firebasestorage.app";
const SUGGESTED_VYBES_STORAGE_BUCKET = "vybes-kxzpmr-media";

function resolveVybesStorageBucket(env = process.env) {
  const raw = String(env.VYBES_STORAGE_BUCKET || "").trim();
  if (!raw) {
    throw new Error(
      `VYBES_STORAGE_BUCKET is not set. Refusing to target shared default bucket (${SHARED_DEFAULT_STORAGE_BUCKET}).`
    );
  }
  if (raw.includes("..") || raw.includes("/") || !/^[a-z0-9][a-z0-9._-]{1,220}[a-z0-9]$/.test(raw)) {
    throw new Error(`Invalid VYBES_STORAGE_BUCKET name: ${raw}`);
  }
  if (raw === SHARED_DEFAULT_STORAGE_BUCKET && env.VYBES_ALLOW_SHARED_DEFAULT_BUCKET !== "true") {
    throw new Error(
      `Refusing to target shared default bucket (${SHARED_DEFAULT_STORAGE_BUCKET}). Set VYBES_STORAGE_BUCKET to a dedicated bucket (e.g. ${SUGGESTED_VYBES_STORAGE_BUCKET}).`
    );
  }
  return raw;
}

const MIGRATION_TARGETS = [
  { colName: "public_profiles", ownerField: "userId", fields: ["avatarUrl"] },
  { colName: "posts", ownerField: "authorId", fields: ["mediaUrl", "mediaUrls", "authorAvatarUrl"] },
  { colName: "reels", ownerField: "authorId", fields: ["mediaUrl", "authorAvatarUrl"] },
  { colName: "stories", ownerField: "authorId", fields: ["mediaUrl", "authorAvatarUrl"] },
  { colName: "notes", ownerField: "authorId", fields: ["authorAvatarUrl"] },
];

const ALLOWED_IMAGE_TYPES = new Set([
  "image/jpeg",
  "image/jpg",
  "image/png",
  "image/webp",
  "image/gif",
]);

function parseDataUrl(value) {
  if (typeof value !== "string" || !value.startsWith("data:image/")) return null;
  const match = value.match(/^data:(image\/[a-zA-Z0-9+.-]+);base64,([A-Za-z0-9+/=]+)$/);
  if (!match) return null;
  const contentType = match[1].toLowerCase();
  if (!ALLOWED_IMAGE_TYPES.has(contentType)) return null;
  const ext = contentType.split("/")[1].replace("jpeg", "jpg");
  const buffer = Buffer.from(match[2], "base64");
  if (buffer.length === 0) return null;
  return { contentType, ext, buffer };
}

function sanitizeSegment(raw, fallback = "unknown") {
  const cleaned = String(raw || fallback).replace(/[^a-zA-Z0-9_-]/g, "_");
  return cleaned.length > 0 ? cleaned.slice(0, 120) : fallback;
}

function computeTargetPath(colName, owner, docId, field, ext, arrayIndex = null) {
  const prefix = colName === "public_profiles" ? "avatars" : colName;
  const safeOwner = sanitizeSegment(owner);
  const safeDocId = sanitizeSegment(docId, "doc");
  const safeField = sanitizeSegment(field, "field");
  const suffix = arrayIndex === null ? "" : `_${arrayIndex}`;
  return `${prefix}/${safeOwner}/${safeDocId}_${safeField}${suffix}.${ext}`;
}

function buildDownloadUrl(bucketName, targetPath, token) {
  return `https://firebasestorage.googleapis.com/v0/b/${bucketName}/o/${encodeURIComponent(targetPath)}?alt=media&token=${token}`;
}

async function uploadBufferIdempotent(bucket, targetPath, parsed) {
  const file = bucket.file(targetPath);
  if (typeof file.exists === "function") {
    const [alreadyExists] = await file.exists();
    if (alreadyExists && typeof file.getMetadata === "function") {
      const [meta] = await file.getMetadata();
      const existingTokens = meta?.metadata?.firebaseStorageDownloadTokens;
      if (typeof existingTokens === "string" && existingTokens.trim().length > 0) {
        const firstToken = existingTokens.split(",")[0].trim();
        if (firstToken) {
          return { url: buildDownloadUrl(bucket.name, targetPath, firstToken), uploaded: false };
        }
      }
    }
  }
  const token = crypto.randomUUID();
  await file.save(parsed.buffer, {
    contentType: parsed.contentType,
    metadata: { metadata: { firebaseStorageDownloadTokens: token } },
  });
  return { url: buildDownloadUrl(bucket.name, targetPath, token), uploaded: true };
}

/**
 * Computes field-level updates for a single Firestore document without mutating
 * non-data-URL fields or issuing unnecessary writes.
 */
async function buildDocumentUpdates({
  colName,
  ownerField,
  docId,
  data,
  fields,
  apply,
  uploadFn,
}) {
  const owner = data ? data[ownerField] : "unknown";
  const updates = {};
  let dataUrlsFound = 0;
  let uploadedCount = 0;

  for (const field of fields) {
    const val = data ? data[field] : undefined;
    if (typeof val === "string") {
      const parsed = parseDataUrl(val);
      if (!parsed) continue;
      dataUrlsFound++;
      if (apply) {
        const targetPath = computeTargetPath(colName, owner, docId, field, parsed.ext);
        const res = await uploadFn(targetPath, parsed);
        updates[field] = res.url;
        if (res.uploaded) uploadedCount++;
      }
    } else if (Array.isArray(val)) {
      const nextArr = [];
      let changed = false;
      for (let i = 0; i < val.length; i++) {
        const parsed = parseDataUrl(val[i]);
        if (!parsed) {
          nextArr.push(val[i]);
          continue;
        }
        dataUrlsFound++;
        changed = true;
        if (apply) {
          const targetPath = computeTargetPath(colName, owner, docId, field, parsed.ext, i);
          const res = await uploadFn(targetPath, parsed);
          nextArr.push(res.url);
          if (res.uploaded) uploadedCount++;
        } else {
          nextArr.push(val[i]);
        }
      }
      if (apply && changed) updates[field] = nextArr;
    }
  }

  return { updates, dataUrlsFound, uploadedCount };
}

async function migrateCollectionWithDeps({
  db,
  bucket,
  colName,
  ownerField,
  fields,
  apply = false,
  logger = console,
}) {
  const snap = await db.collection(colName).get();
  let migrated = 0;
  let docsUpdated = 0;
  let uploaded = 0;
  let skippedDocs = 0;

  const uploadFn = (targetPath, parsed) => uploadBufferIdempotent(bucket, targetPath, parsed);

  for (const doc of snap.docs) {
    const data = doc.data();
    const { updates, dataUrlsFound, uploadedCount } = await buildDocumentUpdates({
      colName,
      ownerField,
      docId: doc.id,
      data,
      fields,
      apply,
      uploadFn,
    });
    migrated += dataUrlsFound;
    uploaded += uploadedCount;

    if (apply && Object.keys(updates).length > 0) {
      await doc.ref.update(updates);
      docsUpdated++;
    } else if (Object.keys(updates).length === 0) {
      skippedDocs++;
    }
  }

  logger.log(
    `[${apply ? "APPLY" : "DRY-RUN"}] ${colName}: ${migrated} data-URL field(s) found, ${docsUpdated} doc(s) updated, ${uploaded} object(s) uploaded, ${skippedDocs} doc(s) skipped`
  );
  return { colName, found: migrated, docsUpdated, uploaded, skippedDocs };
}

async function main() {
  const admin = require("firebase-admin");
  const { getFirestore } = require("firebase-admin/firestore");

  const apply = process.argv.includes("--apply");
  const dbId = process.env.VYBES_FIRESTORE_DATABASE_ID || DEFAULT_DB_ID;
  const bucketName = resolveVybesStorageBucket(process.env);

  if (!admin.apps.length) admin.initializeApp();
  const db = getFirestore(admin.app(), dbId);
  const bucket = admin.storage().bucket(bucketName);

  console.log(`Target Firestore DB: ${dbId}`);
  console.log(`Target dedicated Storage bucket: ${bucketName}`);

  for (const target of MIGRATION_TARGETS) {
    await migrateCollectionWithDeps({
      db,
      bucket,
      colName: target.colName,
      ownerField: target.ownerField,
      fields: target.fields,
      apply,
    });
  }
  console.log(apply ? "Migration complete." : "Dry run complete. Re-run with --apply after backup.");
}

if (require.main === module) {
  main().catch((err) => {
    console.error("Migration failed:", err.message);
    process.exit(1);
  });
}

module.exports = {
  DEFAULT_DB_ID,
  SHARED_DEFAULT_STORAGE_BUCKET,
  SUGGESTED_VYBES_STORAGE_BUCKET,
  MIGRATION_TARGETS,
  resolveVybesStorageBucket,
  parseDataUrl,
  sanitizeSegment,
  computeTargetPath,
  buildDownloadUrl,
  uploadBufferIdempotent,
  buildDocumentUpdates,
  migrateCollectionWithDeps,
};
