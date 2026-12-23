const {
  initializeTestEnvironment,
  assertFails,
  assertSucceeds,
} = require("@firebase/rules-unit-testing");
const { test, before, after, beforeEach } = require("node:test");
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

before(async () => {
  testEnv = await initializeTestEnvironment({
    projectId: PROJECT_ID,
    firestore: {
      rules: fs.readFileSync("./firestore.rules", "utf8"),
      host: fsHost,
      port: parseInt(fsPortStr, 10),
    },
    storage: {
      rules: fs.readFileSync("./storage.rules", "utf8"),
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
    await testEnv.clearStorage();
  }
});

const smallJpeg = () => new Uint8Array([0xff, 0xd8, 0xff, 0xe0, 0x00, 0x10]);

test("Unauthenticated users cannot upload or read avatars/posts", async () => {
  const storage = testEnv.unauthenticatedContext().storage();
  await assertFails(storage.ref(`avatars/${ALICE}/pic.jpg`).put(smallJpeg(), { contentType: "image/jpeg" }).then(t => t));
  await assertFails(storage.ref(`avatars/${ALICE}/pic.jpg`).getDownloadURL());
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
  // Invalid filename rejected
  await assertFails(
    aliceStorage.ref(`avatars/${ALICE}/bad name!@#.jpg`).put(smallJpeg(), { contentType: "image/jpeg" }).then(t => t)
  );
});

test("Posts, Reels, Stories enforce owner write & admin moderation delete", async () => {
  const aliceStorage = testEnv.authenticatedContext(ALICE).storage();
  const bobStorage = testEnv.authenticatedContext(BOB).storage();
  const adminStorage = testEnv.authenticatedContext(ADMIN, { role: "MODERATOR" }).storage();

  await assertSucceeds(
    aliceStorage.ref(`posts/${ALICE}/post_1/img.jpg`).put(smallJpeg(), { contentType: "image/jpeg" }).then(t => t)
  );
  await assertFails(
    bobStorage.ref(`posts/${ALICE}/post_1/hijack.jpg`).put(smallJpeg(), { contentType: "image/jpeg" }).then(t => t)
  );
  // Moderator can delete flagged post media
  await assertSucceeds(adminStorage.ref(`posts/${ALICE}/post_1/img.jpg`).delete());
});

test("Music curation artwork restricted to MUSIC_MANAGER / ADMIN / SUPER_ADMIN", async () => {
  const aliceStorage = testEnv.authenticatedContext(ALICE).storage();
  const mgrStorage = testEnv.authenticatedContext(MUSIC_MGR, { role: "MUSIC_MANAGER" }).storage();

  await assertFails(
    aliceStorage.ref("music_curation/banner.jpg").put(smallJpeg(), { contentType: "image/jpeg" }).then(t => t)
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
