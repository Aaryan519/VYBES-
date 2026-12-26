#!/usr/bin/env bash
set -euo pipefail

# Isolated deployment script for VYBES Cloud Functions codebase ONLY.
# Hard-blocks execution if firebase.json still uses codebase "default" or if
# functions/.env.gen-lang-client-0495321550 fails strict validation.

EXPECTED_PROJECT="gen-lang-client-0495321550"
EXPECTED_CODEBASE="vybes-kxzpmr"
ENV_FILE="functions/.env.$EXPECTED_PROJECT"
SCRIPT_DIR="$(cd "$(dirname "${BASH_SOURCE[0]}")" && pwd)"
ROOT_DIR="$(cd "$SCRIPT_DIR/.." && pwd)"

cd "$ROOT_DIR"

for f in firebase.json .firebaserc functions/package.json functions/scripts/validate_env.js "$ENV_FILE"; do
  if [[ ! -f "$f" ]]; then
    echo "BLOCKED: Missing required file: $f" >&2
    exit 1
  fi
done

node -e '
const fs = require("fs");
const [proj, codebase] = process.argv.slice(1);
const rc = JSON.parse(fs.readFileSync(".firebaserc", "utf8"));
if (rc.projects?.default !== proj) {
  console.error("BLOCKED: .firebaserc default project mismatch.");
  process.exit(1);
}
const cfg = JSON.parse(fs.readFileSync("firebase.json", "utf8"));
const entries = Array.isArray(cfg.functions) ? cfg.functions : [];
const vybes = entries.find((e) => e.source === "functions");
if (!vybes) {
  console.error("BLOCKED: No functions source entry found in firebase.json.");
  process.exit(1);
}
if (vybes.codebase !== codebase) {
  console.error("BLOCKED: firebase.json functions codebase is \"" + vybes.codebase + "\".");
  console.error("After verifying live deployments via firebase functions:list, update codebase to \"" + codebase + "\".");
  process.exit(1);
}
' "$EXPECTED_PROJECT" "$EXPECTED_CODEBASE"

echo "Validating environment file: $ENV_FILE"
node functions/scripts/validate_env.js "$ENV_FILE"

echo "Building and testing Functions locally..."
npm --prefix functions run build
npm --prefix functions test

echo "=== VYBES ISOLATED FUNCTIONS DEPLOYMENT PLAN ==="
echo "  Project:  $EXPECTED_PROJECT"
echo "  Codebase: $EXPECTED_CODEBASE"
echo "  Env File: $ENV_FILE"
echo "  Exports:  31 VYBES functions (5 admin, 5 services, 9 counters, 5 phase24, 7 calls — verify no name collisions with default codebase!)"
echo "  Command:  firebase deploy --project $EXPECTED_PROJECT --only functions:$EXPECTED_CODEBASE"
echo ""
read -r -p "Type 'DEPLOY VYBES FUNCTIONS' to proceed: " CONFIRM
if [[ "$CONFIRM" != "DEPLOY VYBES FUNCTIONS" ]]; then
  echo "Aborted by operator."
  exit 1
fi

firebase deploy --project "$EXPECTED_PROJECT" --only "functions:$EXPECTED_CODEBASE"
