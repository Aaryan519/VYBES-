"use strict";

const fs = require("fs");
const path = require("path");

/**
 * Standalone fail-closed validator for VYBES deployment environment variables.
 * Reads process.env and, if present, parses an explicit env file path passed as argv[2]
 * (e.g. `node functions/scripts/validate_env.js functions/.env.gen-lang-client-0495321550`).
 * Never prints secrets or raw tokens.
 */
function parseEnvFile(filePath) {
  const result = {};
  if (!filePath || !fs.existsSync(filePath)) return result;
  const lines = fs.readFileSync(filePath, "utf8").split(/\r?\n/);
  for (const rawLine of lines) {
    const line = rawLine.trim();
    if (!line || line.startsWith("#")) continue;
    const eq = line.indexOf("=");
    if (eq <= 0) continue;
    const key = line.slice(0, eq).trim();
    let val = line.slice(eq + 1).trim();
    if ((val.startsWith('"') && val.endsWith('"')) || (val.startsWith("'") && val.endsWith("'"))) {
      val = val.slice(1, -1);
    }
    result[key] = val;
  }
  return result;
}

function main() {
  const envFile = process.argv[2] ? path.resolve(process.argv[2]) : null;
  if (envFile && !fs.existsSync(envFile)) {
    console.error(`FAIL: Env file not found: ${envFile}`);
    process.exit(1);
  }
  const merged = { ...parseEnvFile(envFile), ...process.env };

  const EXPECTED_DB = "ai-studio-android-vybes-1f702227-bd7f-4708-b134-82eaa0770854";
  const SHARED_DEFAULT_BUCKET = "gen-lang-client-0495321550.firebasestorage.app";
  const REGION_RE = /^[a-z]+-[a-z]+\d+$/;
  const BUCKET_RE = /^[a-z0-9][a-z0-9._-]{1,220}[a-z0-9]$/;
  const EMAIL_RE = /^[^\s@]+@[^\s@]+\.[^\s@]+$/;
  const UID_RE = /^[a-zA-Z0-9:_-]{6,128}$/;

  const errors = [];
  const dbId = String(merged.VYBES_FIRESTORE_DATABASE_ID || "").trim();
  if (!dbId) errors.push("VYBES_FIRESTORE_DATABASE_ID is missing.");
  else if (dbId !== EXPECTED_DB) errors.push(`VYBES_FIRESTORE_DATABASE_ID must equal ${EXPECTED_DB} (got ${dbId}).`);

  const bucket = String(merged.VYBES_STORAGE_BUCKET || "").trim();
  if (!bucket) errors.push("VYBES_STORAGE_BUCKET is missing (refusing shared default bucket fallback).");
  else if (bucket === SHARED_DEFAULT_BUCKET) errors.push(`VYBES_STORAGE_BUCKET must NOT be the shared default bucket (${SHARED_DEFAULT_BUCKET}).`);
  else if (bucket.includes("..") || bucket.includes("/") || !BUCKET_RE.test(bucket)) errors.push(`VYBES_STORAGE_BUCKET has invalid format: ${bucket}`);

  const region = String(merged.VYBES_FUNCTIONS_REGION || "").trim();
  if (!region) errors.push("VYBES_FUNCTIONS_REGION is blank. Verify deployed region via firebase functions:list first.");
  else if (!REGION_RE.test(region)) errors.push(`VYBES_FUNCTIONS_REGION has invalid format: ${region}`);

  const email = String(merged.VYBES_SUPER_ADMIN_EMAIL || "").trim().toLowerCase();
  if (!email) errors.push("VYBES_SUPER_ADMIN_EMAIL is missing.");
  else if (!EMAIL_RE.test(email)) errors.push(`VYBES_SUPER_ADMIN_EMAIL is invalid: ${email}`);

  const uid = String(merged.VYBES_SUPER_ADMIN_UID || "").trim();
  if (uid && !UID_RE.test(uid)) errors.push("VYBES_SUPER_ADMIN_UID has invalid format.");

  if (errors.length > 0) {
    console.error("VYBES ENV VALIDATION FAILED:");
    for (const e of errors) console.error("  - " + e);
    process.exit(1);
  }

  console.log("VYBES ENV VALIDATION OK:");
  console.log(`  database=${dbId}`);
  console.log(`  bucket=${bucket}`);
  console.log(`  region=${region}`);
  console.log(`  superAdminEmail=${email}`);
  console.log(`  superAdminUidPinned=${Boolean(uid)}`);
}

main();
