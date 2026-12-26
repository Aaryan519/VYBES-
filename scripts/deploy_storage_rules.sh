#!/usr/bin/env bash
set -euo pipefail

# Isolated deployment script for VYBES dedicated Storage bucket rules ONLY.
# Never targets the shared default bucket (gen-lang-client-0495321550.firebasestorage.app).

EXPECTED_PROJECT="gen-lang-client-0495321550"
EXPECTED_TARGET="vybes-media"
EXPECTED_BUCKET="vybes-kxzpmr-media"
SHARED_DEFAULT_BUCKET="gen-lang-client-0495321550.firebasestorage.app"
SCRIPT_DIR="$(cd "$(dirname "${BASH_SOURCE[0]}")" && pwd)"
ROOT_DIR="$(cd "$SCRIPT_DIR/.." && pwd)"

cd "$ROOT_DIR"

for f in firebase.json .firebaserc storage.rules; do
  if [[ ! -f "$f" ]]; then
    echo "BLOCKED: Missing required file: $f" >&2
    exit 1
  fi
done

node -e '
const fs = require("fs");
const [proj, target, bucket, shared] = process.argv.slice(1);
const rc = JSON.parse(fs.readFileSync(".firebaserc", "utf8"));
if (rc.projects?.default !== proj) {
  console.error("BLOCKED: .firebaserc default project mismatch.");
  process.exit(1);
}
const cfg = JSON.parse(fs.readFileSync("firebase.json", "utf8"));
if (!Array.isArray(cfg.storage)) {
  console.error("BLOCKED: firebase.json storage config MUST be an array with explicit target.");
  process.exit(1);
}
const hit = cfg.storage.find((s) => s.target === target);
if (!hit || hit.rules !== "storage.rules") {
  console.error("BLOCKED: firebase.json storage must contain target " + target + " -> storage.rules");
  process.exit(1);
}
const mapped = rc.targets?.[proj]?.storage?.[target];
if (!Array.isArray(mapped) || mapped.length !== 1 || mapped[0] !== bucket) {
  console.error("BLOCKED: .firebaserc storage target " + target + " is not mapped strictly to " + bucket + ".");
  console.error("Run after creating bucket: firebase target:apply storage " + target + " " + bucket + " --project " + proj);
  process.exit(1);
}
if (mapped.includes(shared)) {
  console.error("BLOCKED: Refusing to target shared default bucket " + shared);
  process.exit(1);
}
' "$EXPECTED_PROJECT" "$EXPECTED_TARGET" "$EXPECTED_BUCKET" "$SHARED_DEFAULT_BUCKET"

echo "=== VYBES ISOLATED STORAGE RULES DEPLOYMENT PLAN ==="
echo "  Project: $EXPECTED_PROJECT"
echo "  Target:  $EXPECTED_TARGET"
echo "  Bucket:  $EXPECTED_BUCKET"
echo "  Rules:   storage.rules"
echo "  Command: firebase deploy --project $EXPECTED_PROJECT --only storage:$EXPECTED_TARGET"
echo ""
read -r -p "Type 'DEPLOY VYBES STORAGE' to proceed: " CONFIRM
if [[ "$CONFIRM" != "DEPLOY VYBES STORAGE" ]]; then
  echo "Aborted by operator."
  exit 1
fi

firebase deploy --project "$EXPECTED_PROJECT" --only "storage:$EXPECTED_TARGET"
