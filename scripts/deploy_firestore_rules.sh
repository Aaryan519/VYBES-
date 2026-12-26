#!/usr/bin/env bash
set -euo pipefail

# Isolated deployment script for VYBES named Firestore database rules & indexes ONLY.
# Never modifies sibling Firestore databases, Storage, Cloud Functions, or Auth.

EXPECTED_PROJECT="gen-lang-client-0495321550"
EXPECTED_DB="ai-studio-android-vybes-1f702227-bd7f-4708-b134-82eaa0770854"
SCRIPT_DIR="$(cd "$(dirname "${BASH_SOURCE[0]}")" && pwd)"
ROOT_DIR="$(cd "$SCRIPT_DIR/.." && pwd)"

cd "$ROOT_DIR"

for f in firebase.json .firebaserc firestore.rules firestore.indexes.json; do
  if [[ ! -f "$f" ]]; then
    echo "BLOCKED: Missing required file: $f" >&2
    exit 1
  fi
done

node -e '
const fs = require("fs");
const rc = JSON.parse(fs.readFileSync(".firebaserc", "utf8"));
if (rc.projects?.default !== process.argv[1]) {
  console.error("BLOCKED: .firebaserc default project mismatch.");
  process.exit(1);
}
const cfg = JSON.parse(fs.readFileSync("firebase.json", "utf8"));
const entries = Array.isArray(cfg.firestore) ? cfg.firestore : [cfg.firestore].filter(Boolean);
if (entries.length !== 1 || entries[0].database !== process.argv[2]) {
  console.error("BLOCKED: firebase.json firestore config must target ONLY " + process.argv[2]);
  process.exit(1);
}
if (!entries[0].rules || !entries[0].indexes) {
  console.error("BLOCKED: firebase.json firestore entry must declare both rules and indexes.");
  process.exit(1);
}
' "$EXPECTED_PROJECT" "$EXPECTED_DB"

echo "=== VYBES ISOLATED FIRESTORE DEPLOYMENT PLAN ==="
echo "  Project:  $EXPECTED_PROJECT"
echo "  Database: $EXPECTED_DB"
echo "  Rules:    firestore.rules"
echo "  Indexes:  firestore.indexes.json"
echo "  Command:  firebase deploy --project $EXPECTED_PROJECT --only firestore:$EXPECTED_DB"
echo ""
read -r -p "Type 'DEPLOY VYBES FIRESTORE' to proceed: " CONFIRM
if [[ "$CONFIRM" != "DEPLOY VYBES FIRESTORE" ]]; then
  echo "Aborted by operator."
  exit 1
fi

firebase deploy --project "$EXPECTED_PROJECT" --only "firestore:$EXPECTED_DB"
