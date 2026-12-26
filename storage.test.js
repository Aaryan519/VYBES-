const {
  initializeTestEnvironment,
  assertFails,
  assertSucceeds,
} = require("@firebase/rules-unit-testing");
const { test, before, after, beforeEach } = require("node:test");
const assert = require("node:assert/strict");
const fs = require("node:fs");

let testEnv;
const PROJECT_ID = process.env.GCP_PROJECT || "demo-no-project";
const DB_ID = "ai-studio-android-vybes-1f702227-bd7f-4708-b134-82eaa0770854";
const ALICE = "alice_uid_001";
const BOB = "bob_uid_002";
const CAROL = "carol_uid_003";
const ADMIN = "admin_uid_001";
const MUSIC_MGR = "music_mgr_001";

const [storageHost, storagePortStr] = (process.env.FIREBASE_STORAGE_EMULATOR_HOST || "127.0.0.1:9199").split(":");
const [fsHost, fsPortStr] = (process.env.FIRESTORE_EMULATOR_HOST || "127.0.0.1:8085").split(":");
const STORAGE_RULES_SRC = fs.readFileSync("./storage.rules", "utf8");

async function seedConversation(conversationId, memberUids) {
  const url = `http://${fsHost}:${fsPortStr}/v1/projects/${PROJECT_ID}/databases/${DB_ID}/documents/conversations/${encodeURIComponent(conversationId)}`;
  const res = await fetch(url, {
    method: "PATCH",
    headers: {
      Authorization: "Bearer owner",
      "Content-Type": "application/json",
    },
    body: JSON.stringify({
      fields: {
        memberUids: {
          arrayValue: {
            values: memberUids.map((uid) => ({ stringValue: uid })),
          },
        },
      },
    }),
  });
  if (!res.ok) {
    const body = await res.text();
    throw new Error(`Failed to seed conversation ${conversationId} in DB ${DB_ID}: ${res.status} ${body}`);
  }
}

async function clearNamedFirestore() {
  const url = `http://${fsHost}:${fsPortStr}/emulator/v1/projects/${PROJECT_ID}/databases/${DB_ID}/documents`;
  const res = await fetch(url, {
    method: "DELETE",
    headers: { Authorization: "Bearer owner" },
  });
  if (!res.ok && res.status !== 404) {
    const body = await res.text();
    throw new Error(`Failed to clear named Firestore DB ${DB_ID}: ${res.status} ${body}`);
  }
}

before(async () => {
  testEnv = await initializeTestEnvironment({
    projectId: PROJECT_ID,
    firestore: {
      rules: fs.readFileSync("./firestore.rules", "utf8"),
      host: fsHost,
      port: parseInt(fsPortStr, 10),
    },
    storage: {
      rules: STORAGE_RULES_SRC,
      host: storageHost,
      port: parseInt(storagePortStr, 10),
    },
  });
});

after(async () => {
  if (testEnv) await testEnv.cleanup();
});

beforeEach(async () => {
  if (testEnv) {
    await testEnv.clearFirestore();
    await clearNamedFirestore();
    await testEnv.clearStorage();
  }
});

const smallJpeg = () => new Uint8Array([0xff, 0xd8, 0xff, 0xe0, 0x00, 0x10]);
const smallAudio = () => new Uint8Array([0x49, 0x44, 0x33, 0x03, 0x00, 0x00]);
const oversizedBytes = (limitBytes) => new Uint8Array(limitBytes + 1);

test("storage.rules cross-service lookup targets exact named VYBES database (never default)", () => {
  assert.ok(
    STORAGE_RULES_SRC.includes(`/databases/${DB_ID}/documents/conversations/$(conversationId)`),
    `storage.rules must look up conversations inside named DB ${DB_ID}`
  );
  assert.ok(
    !STORAGE_RULES_SRC.includes("/databases/(default)/"),
    "storage.rules must never reference the (default) Firestore database"
  );
});

test("Unauthenticated users cannot upload or read avatars/posts/messages", async () => {
  await seedConversation("conv_unauth", [ALICE, BOB]);
  const storage = testEnv.unauthenticatedContext().storage();
  await assertFails(storage.ref(`avatars/${ALICE}/pic.jpg`).put(smallJpeg(), { contentType: "image/jpeg" }).then(t => t));
  await assertFails(storage.ref(`avatars/${ALICE}/pic.jpg`).getDownloadURL());
  await assertFails(
    storage.ref(`messages/conv_unauth/${ALICE}/dm.jpg`).put(smallJpeg(), { contentType: "image/jpeg" }).then(t => t)
  );
  await assertFails(storage.ref(`messages/conv_unauth/${ALICE}/dm.jpg`).getDownloadURL());
});

test("Owner can upload image avatar; non-owner cannot overwrite; executable MIME rejected", async () => {
  const aliceStorage = testEnv.authenticatedContext(ALICE).storage();
  const bobStorage = testEnv.authenticatedContext(BOB).storage();

  await assertSucceeds(
    aliceStorage.ref(`avatars/${ALICE}/avatar_1.jpg`).put(smallJpeg(), { contentType: "image/jpeg" }).then(t => t)
  );
  // Signed-in Bob can read avatar, cannot overwrite or delete it
  await assertSucceeds(bobStorage.ref(`avatars/${ALICE}/avatar_1.jpg`).getDownloadURL());
  await assertFails(
    bobStorage.ref(`avatars/${ALICE}/avatar_1.jpg`).put(smallJpeg(), { contentType: "image/jpeg" }).then(t => t)
  );
  await assertFails(bobStorage.ref(`avatars/${ALICE}/avatar_1.jpg`).delete());
  // Disallowed MIME type rejected
  await assertFails(
    aliceStorage.ref(`avatars/${ALICE}/bad.exe`).put(smallJpeg(), { contentType: "application/octet-stream" }).then(t => t)
  );
  // SVG XSS vector rejected
  await assertFails(
    aliceStorage.ref(`avatars/${ALICE}/xss.svg`).put(smallJpeg(), { contentType: "image/svg+xml" }).then(t => t)
  );
  // Invalid filename rejected
  await assertFails(
    aliceStorage.ref(`avatars/${ALICE}/bad name!@#.jpg`).put(smallJpeg(), { contentType: "image/jpeg" }).then(t => t)
  );
});

test("Conversation members can upload and read DM media via named DB cross-service lookup", async () => {
  await seedConversation("conv_members", [ALICE, BOB]);
  const aliceStorage = testEnv.authenticatedContext(ALICE).storage();
  const bobStorage = testEnv.authenticatedContext(BOB).storage();

  await assertSucceeds(
    aliceStorage.ref(`messages/conv_members/${ALICE}/photo_1.jpg`).put(smallJpeg(), { contentType: "image/jpeg" }).then(t => t)
  );
  await assertSucceeds(
    aliceStorage.ref(`messages/conv_members/${ALICE}/voice_1.m4a`).put(smallAudio(), { contentType: "audio/m4a" }).then(t => t)
  );
  // Bob (member) can read Alice's DM attachments and upload under his own senderId
  await assertSucceeds(bobStorage.ref(`messages/conv_members/${ALICE}/photo_1.jpg`).getDownloadURL());
  await assertSucceeds(bobStorage.ref(`messages/conv_members/${ALICE}/voice_1.m4a`).getDownloadURL());
  await assertSucceeds(
    bobStorage.ref(`messages/conv_members/${BOB}/reply.jpg`).put(smallJpeg(), { contentType: "image/jpeg" }).then(t => t)
  );
  // Cross-user sender spoofing and deletion denied even for another conversation member
  await assertFails(
    bobStorage.ref(`messages/conv_members/${ALICE}/spoof.jpg`).put(smallJpeg(), { contentType: "image/jpeg" }).then(t => t)
  );
  await assertFails(bobStorage.ref(`messages/conv_members/${ALICE}/photo_1.jpg`).delete());
  // Owner can delete own DM attachment
  await assertSucceeds(aliceStorage.ref(`messages/conv_members/${ALICE}/photo_1.jpg`).delete());
});

test("Non-members and nonexistent conversations cannot upload or read DM attachments", async () => {
  await seedConversation("conv_private", [ALICE, BOB]);
  const aliceStorage = testEnv.authenticatedContext(ALICE).storage();
  const carolStorage = testEnv.authenticatedContext(CAROL).storage();

  await assertSucceeds(
    aliceStorage.ref(`messages/conv_private/${ALICE}/secret.jpg`).put(smallJpeg(), { contentType: "image/jpeg" }).then(t => t)
  );
  // Carol is not in memberUids
  await assertFails(carolStorage.ref(`messages/conv_private/${ALICE}/secret.jpg`).getDownloadURL());
  await assertFails(
    carolStorage.ref(`messages/conv_private/${CAROL}/intrude.jpg`).put(smallJpeg(), { contentType: "image/jpeg" }).then(t => t)
  );
  await assertFails(
    carolStorage.ref(`messages/conv_private/${ALICE}/spoof.jpg`).put(smallJpeg(), { contentType: "image/jpeg" }).then(t => t)
  );
  // Nonexistent conversation fails closed
  await assertFails(
    aliceStorage.ref(`messages/conv_missing/${ALICE}/orphan.jpg`).put(smallJpeg(), { contentType: "image/jpeg" }).then(t => t)
  );
});

test("DM uploads reject invalid file types and oversized payloads", async () => {
  await seedConversation("conv_limits", [ALICE, BOB]);
  const aliceStorage = testEnv.authenticatedContext(ALICE).storage();

  // Invalid MIME types
  await assertFails(
    aliceStorage.ref(`messages/conv_limits/${ALICE}/payload.html`).put(smallJpeg(), { contentType: "text/html" }).then(t => t)
  );
  await assertFails(
    aliceStorage.ref(`messages/conv_limits/${ALICE}/vector.svg`).put(smallJpeg(), { contentType: "image/svg+xml" }).then(t => t)
  );
  await assertFails(
    aliceStorage.ref(`messages/conv_limits/${ALICE}/bin.dat`).put(smallJpeg(), { contentType: "application/octet-stream" }).then(t => t)
  );

  // Oversized avatar (> 5 MB)
  await assertFails(
    aliceStorage.ref(`avatars/${ALICE}/huge.jpg`).put(oversizedBytes(5 * 1024 * 1024), { contentType: "image/jpeg" }).then(t => t)
  );
  // Oversized DM audio (> 10 MB)
  await assertFails(
    aliceStorage.ref(`messages/conv_limits/${ALICE}/huge.m4a`).put(oversizedBytes(10 * 1024 * 1024), { contentType: "audio/m4a" }).then(t => t)
  );
  // Oversized DM image (> 12 MB)
  await assertFails(
    aliceStorage.ref(`messages/conv_limits/${ALICE}/huge.jpg`).put(oversizedBytes(12 * 1024 * 1024), { contentType: "image/jpeg" }).then(t => t)
  );
});

test("Posts, Reels, Stories enforce owner write & VYBES-namespaced admin moderation delete", async () => {
  const aliceStorage = testEnv.authenticatedContext(ALICE).storage();
  const bobStorage = testEnv.authenticatedContext(BOB).storage();
  const genericModStorage = testEnv.authenticatedContext("generic_mod", { role: "MODERATOR", superAdmin: true }).storage();
  const adminStorage = testEnv.authenticatedContext(ADMIN, { vybesRole: "MODERATOR" }).storage();

  await assertSucceeds(
    aliceStorage.ref(`posts/${ALICE}/post_1/img.jpg`).put(smallJpeg(), { contentType: "image/jpeg" }).then(t => t)
  );
  await assertFails(
    bobStorage.ref(`posts/${ALICE}/post_1/hijack.jpg`).put(smallJpeg(), { contentType: "image/jpeg" }).then(t => t)
  );
  // Generic sibling-app claims cannot delete VYBES media
  await assertFails(genericModStorage.ref(`posts/${ALICE}/post_1/img.jpg`).delete());
  // VYBES Moderator can delete flagged post media
  await assertSucceeds(adminStorage.ref(`posts/${ALICE}/post_1/img.jpg`).delete());
});

test("Music curation artwork restricted to VYBES MUSIC_MANAGER / ADMIN / SUPER_ADMIN", async () => {
  const aliceStorage = testEnv.authenticatedContext(ALICE).storage();
  const genericMgrStorage = testEnv.authenticatedContext("generic_mgr", { role: "MUSIC_MANAGER", superAdmin: true }).storage();
  const mgrStorage = testEnv.authenticatedContext(MUSIC_MGR, { vybesRole: "MUSIC_MANAGER" }).storage();

  await assertFails(
    aliceStorage.ref("music_curation/banner.jpg").put(smallJpeg(), { contentType: "image/jpeg" }).then(t => t)
  );
  await assertFails(
    genericMgrStorage.ref("music_curation/banner.jpg").put(smallJpeg(), { contentType: "image/jpeg" }).then(t => t)
  );
  await assertSucceeds(
    mgrStorage.ref("music_curation/banner.jpg").put(smallJpeg(), { contentType: "image/jpeg" }).then(t => t)
  );
  await assertSucceeds(aliceStorage.ref("music_curation/banner.jpg").getDownloadURL());
});

test("Default deny blocks arbitrary Storage paths", async () => {
  const aliceStorage = testEnv.authenticatedContext(ALICE).storage();
  await assertFails(
    aliceStorage.ref("system/secrets.json").put(smallJpeg(), { contentType: "application/json" }).then(t => t)
  );
});

async function seedNamedDoc(docPath, fields) {
  const url = `http://${fsHost}:${fsPortStr}/v1/projects/${PROJECT_ID}/databases/${DB_ID}/documents/${docPath}`;
  const res = await fetch(url, {
    method: "PATCH",
    headers: {
      Authorization: "Bearer owner",
      "Content-Type": "application/json",
    },
    body: JSON.stringify({ fields }),
  });
  if (!res.ok) {
    throw new Error(`Failed to seed ${docPath}: ${res.status} ${await res.text()}`);
  }
}

test("Broadcast channel media enforces owner/mod write, private read, and soft-delete write lock", async () => {
  await seedNamedDoc("broadcast_channels/ch_pub", {
    ownerId: { stringValue: ALICE },
    moderatorUids: { arrayValue: { values: [{ stringValue: BOB }] } },
    publicChannel: { booleanValue: true },
    deleted: { booleanValue: false },
  });
  await seedNamedDoc("broadcast_channels/ch_priv", {
    ownerId: { stringValue: ALICE },
    moderatorUids: { arrayValue: { values: [] } },
    publicChannel: { booleanValue: false },
    deleted: { booleanValue: false },
  });
  await seedNamedDoc(`broadcast_channels/ch_priv/members/${BOB}`, {
    userId: { stringValue: BOB },
  });
  await seedNamedDoc("broadcast_channels/ch_deleted", {
    ownerId: { stringValue: ALICE },
    moderatorUids: { arrayValue: { values: [] } },
    publicChannel: { booleanValue: true },
    deleted: { booleanValue: true },
  });

  const aliceStorage = testEnv.authenticatedContext(ALICE).storage();
  const bobStorage = testEnv.authenticatedContext(BOB).storage();
  const carolStorage = testEnv.authenticatedContext(CAROL).storage();

  // Owner & moderator can upload to active public channel; non-mod Carol cannot
  await assertSucceeds(
    aliceStorage.ref(`broadcast_channels/ch_pub/${ALICE}/drop.jpg`).put(smallJpeg(), { contentType: "image/jpeg" }).then(t => t)
  );
  await assertSucceeds(
    bobStorage.ref(`broadcast_channels/ch_pub/${BOB}/update.jpg`).put(smallJpeg(), { contentType: "image/jpeg" }).then(t => t)
  );
  await assertFails(
    carolStorage.ref(`broadcast_channels/ch_pub/${CAROL}/spam.jpg`).put(smallJpeg(), { contentType: "image/jpeg" }).then(t => t)
  );
  await assertSucceeds(carolStorage.ref(`broadcast_channels/ch_pub/${ALICE}/drop.jpg`).getDownloadURL());

  // Private channel: owner uploads, member Bob reads, non-member Carol blocked
  await assertSucceeds(
    aliceStorage.ref(`broadcast_channels/ch_priv/${ALICE}/vip.jpg`).put(smallJpeg(), { contentType: "image/jpeg" }).then(t => t)
  );
  await assertSucceeds(bobStorage.ref(`broadcast_channels/ch_priv/${ALICE}/vip.jpg`).getDownloadURL());
  await assertFails(carolStorage.ref(`broadcast_channels/ch_priv/${ALICE}/vip.jpg`).getDownloadURL());

  // Soft-deleted channel blocks even owner uploads
  await assertFails(
    aliceStorage.ref(`broadcast_channels/ch_deleted/${ALICE}/late.jpg`).put(smallJpeg(), { contentType: "image/jpeg" }).then(t => t)
  );
});

