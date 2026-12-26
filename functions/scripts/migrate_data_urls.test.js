const test = require("node:test");
const assert = require("node:assert/strict");
const {
  DEFAULT_DB_ID,
  SHARED_DEFAULT_STORAGE_BUCKET,
  SUGGESTED_VYBES_STORAGE_BUCKET,
  MIGRATION_TARGETS,
  resolveVybesStorageBucket,
  parseDataUrl,
  computeTargetPath,
  migrateCollectionWithDeps,
} = require("./migrate_data_urls.js");

const SAMPLE_PNG_DATA_URL =
  "data:image/png;base64,iVBORw0KGgoAAAANSUhEUgAAAAEAAAABCAQAAAC1HAwCAAAAC0lEQVR42mNk+A8AAQUBAScY42YAAAAASUVORK5CYII=";
const EXISTING_HTTPS_URL = "https://firebasestorage.googleapis.com/v0/b/bucket/o/existing.jpg?alt=media&token=abc";

function createFakeDb(seedCollections) {
  const writes = [];
  const db = {
    collection(colName) {
      const items = seedCollections[colName] || [];
      return {
        async get() {
          return {
            docs: items.map((entry) => ({
              id: entry.id,
              data: () => ({ ...entry.data }),
              ref: {
                async update(patch) {
                  writes.push({ colName, id: entry.id, patch });
                  Object.assign(entry.data, patch);
                },
              },
            })),
          };
        },
      };
    },
  };
  return { db, writes };
}

function createFakeBucket(name = "gen-lang-client-0495321550.firebasestorage.app") {
  const objects = new Map();
  let saveCalls = 0;
  const bucket = {
    name,
    file(path) {
      return {
        async exists() {
          return [objects.has(path)];
        },
        async getMetadata() {
          return [objects.get(path)?.metadata || {}];
        },
        async save(buffer, opts) {
          saveCalls++;
          objects.set(path, { buffer, contentType: opts.contentType, metadata: opts.metadata });
        },
      };
    },
  };
  return { bucket, objects, getSaveCalls: () => saveCalls };
}

const silentLogger = { log() {} };

test("MIGRATION_TARGETS uses named VYBES DB default and includes notes.authorAvatarUrl", () => {
  assert.equal(DEFAULT_DB_ID, "ai-studio-android-vybes-1f702227-bd7f-4708-b134-82eaa0770854");
  const notesTarget = MIGRATION_TARGETS.find((t) => t.colName === "notes");
  assert.ok(notesTarget, "notes collection must be included");
  assert.equal(notesTarget.ownerField, "authorId");
  assert.deepEqual(notesTarget.fields, ["authorAvatarUrl"]);
});

test("parseDataUrl accepts valid image data URLs and rejects invalid/non-image URLs", () => {
  const parsed = parseDataUrl(SAMPLE_PNG_DATA_URL);
  assert.ok(parsed);
  assert.equal(parsed.contentType, "image/png");
  assert.equal(parsed.ext, "png");
  assert.ok(parsed.buffer.length > 0);

  assert.equal(parseDataUrl(EXISTING_HTTPS_URL), null);
  assert.equal(parseDataUrl("data:image/svg+xml;base64,PHN2Zz4="), null);
  assert.equal(parseDataUrl("data:text/html;base64,PHNjcmlwdD4="), null);
  assert.equal(parseDataUrl(""), null);
  assert.equal(parseDataUrl(null), null);
});

test("computeTargetPath sanitizes path traversal characters", () => {
  const p = computeTargetPath("notes", "user/../../evil", "note 1", "authorAvatarUrl", "png");
  assert.equal(p, "notes/user_______evil/note_1_authorAvatarUrl.png");
  assert.ok(!p.includes(".."));
});

test("dry-run detects notes.authorAvatarUrl data URLs without writing or uploading", async () => {
  const seed = {
    notes: [
      {
        id: "alice_uid",
        data: {
          authorId: "alice_uid",
          text: "Vibing right now",
          authorAvatarUrl: SAMPLE_PNG_DATA_URL,
        },
      },
      {
        id: "bob_uid",
        data: {
          authorId: "bob_uid",
          text: "Already HTTPS",
          authorAvatarUrl: EXISTING_HTTPS_URL,
        },
      },
    ],
  };
  const { db, writes } = createFakeDb(seed);
  const { bucket, getSaveCalls } = createFakeBucket();

  const summary = await migrateCollectionWithDeps({
    db,
    bucket,
    colName: "notes",
    ownerField: "authorId",
    fields: ["authorAvatarUrl"],
    apply: false,
    logger: silentLogger,
  });

  assert.equal(summary.found, 1);
  assert.equal(summary.docsUpdated, 0);
  assert.equal(summary.uploaded, 0);
  assert.equal(writes.length, 0);
  assert.equal(getSaveCalls(), 0);
  assert.equal(seed.notes[0].data.authorAvatarUrl, SAMPLE_PNG_DATA_URL);
  assert.equal(seed.notes[1].data.authorAvatarUrl, EXISTING_HTTPS_URL);
});

test("apply mode migrates notes.authorAvatarUrl, preserves existing fields and URLs, and avoids duplicate writes on re-run", async () => {
  const seed = {
    notes: [
      {
        id: "alice_uid",
        data: {
          authorId: "alice_uid",
          text: "Keep me untouched",
          audience: "CLOSE_FRIENDS",
          likedByUids: ["bob_uid"],
          authorAvatarUrl: SAMPLE_PNG_DATA_URL,
        },
      },
      {
        id: "bob_uid",
        data: {
          authorId: "bob_uid",
          text: "Valid URL",
          authorAvatarUrl: EXISTING_HTTPS_URL,
        },
      },
    ],
  };
  const { db, writes } = createFakeDb(seed);
  const { bucket, getSaveCalls } = createFakeBucket();

  const firstRun = await migrateCollectionWithDeps({
    db,
    bucket,
    colName: "notes",
    ownerField: "authorId",
    fields: ["authorAvatarUrl"],
    apply: true,
    logger: silentLogger,
  });

  assert.equal(firstRun.found, 1);
  assert.equal(firstRun.docsUpdated, 1);
  assert.equal(firstRun.uploaded, 1);
  assert.equal(writes.length, 1);
  assert.equal(getSaveCalls(), 1);
  assert.equal(seed.notes[0].data.text, "Keep me untouched");
  assert.equal(seed.notes[0].data.audience, "CLOSE_FRIENDS");
  assert.deepEqual(seed.notes[0].data.likedByUids, ["bob_uid"]);
  assert.ok(seed.notes[0].data.authorAvatarUrl.startsWith("https://firebasestorage.googleapis.com/v0/b/"));
  assert.equal(seed.notes[1].data.authorAvatarUrl, EXISTING_HTTPS_URL);

  // Re-run must be a complete no-op (no duplicate writes or uploads)
  const secondRun = await migrateCollectionWithDeps({
    db,
    bucket,
    colName: "notes",
    ownerField: "authorId",
    fields: ["authorAvatarUrl"],
    apply: true,
    logger: silentLogger,
  });
  assert.equal(secondRun.found, 0);
  assert.equal(secondRun.docsUpdated, 0);
  assert.equal(secondRun.uploaded, 0);
  assert.equal(writes.length, 1);
  assert.equal(getSaveCalls(), 1);
});

test("apply mode reuses existing uploaded object token instead of re-uploading", async () => {
  const seed = {
    notes: [
      {
        id: "alice_uid",
        data: {
          authorId: "alice_uid",
          authorAvatarUrl: SAMPLE_PNG_DATA_URL,
        },
      },
    ],
  };
  const { db, writes } = createFakeDb(seed);
  const { bucket, objects, getSaveCalls } = createFakeBucket();
  objects.set("notes/alice_uid/alice_uid_authorAvatarUrl.png", {
    buffer: Buffer.from("existing"),
    contentType: "image/png",
    metadata: { metadata: { firebaseStorageDownloadTokens: "reused-token-123" } },
  });

  const run = await migrateCollectionWithDeps({
    db,
    bucket,
    colName: "notes",
    ownerField: "authorId",
    fields: ["authorAvatarUrl"],
    apply: true,
    logger: silentLogger,
  });

  assert.equal(run.found, 1);
  assert.equal(run.uploaded, 0);
  assert.equal(getSaveCalls(), 0);
  assert.equal(writes.length, 1);
  assert.ok(seed.notes[0].data.authorAvatarUrl.includes("token=reused-token-123"));
});

test("apply mode preserves non-data-URL array entries in posts.mediaUrls", async () => {
  const seed = {
    posts: [
      {
        id: "post_1",
        data: {
          authorId: "alice_uid",
          caption: "Carousel",
          mediaUrls: [EXISTING_HTTPS_URL, SAMPLE_PNG_DATA_URL],
        },
      },
    ],
  };
  const { db, writes } = createFakeDb(seed);
  const { bucket, getSaveCalls } = createFakeBucket();

  const run = await migrateCollectionWithDeps({
    db,
    bucket,
    colName: "posts",
    ownerField: "authorId",
    fields: ["mediaUrl", "mediaUrls", "authorAvatarUrl"],
    apply: true,
    logger: silentLogger,
  });

  assert.equal(run.found, 1);
  assert.equal(run.docsUpdated, 1);
  assert.equal(getSaveCalls(), 1);
  assert.equal(writes.length, 1);
  assert.equal(seed.posts[0].data.caption, "Carousel");
  assert.equal(seed.posts[0].data.mediaUrls[0], EXISTING_HTTPS_URL);
  assert.ok(seed.posts[0].data.mediaUrls[1].startsWith("https://firebasestorage.googleapis.com/v0/b/"));
});

test("resolveVybesStorageBucket fails safely on unset or shared default bucket", () => {
  assert.throws(() => resolveVybesStorageBucket({}), /VYBES_STORAGE_BUCKET is not set/);
  assert.throws(
    () => resolveVybesStorageBucket({ VYBES_STORAGE_BUCKET: SHARED_DEFAULT_STORAGE_BUCKET }),
    /Refusing to target shared default bucket/
  );
  assert.throws(
    () => resolveVybesStorageBucket({ VYBES_STORAGE_BUCKET: "bad/bucket..name" }),
    /Invalid VYBES_STORAGE_BUCKET/
  );
  assert.equal(
    resolveVybesStorageBucket({ VYBES_STORAGE_BUCKET: SUGGESTED_VYBES_STORAGE_BUCKET }),
    "vybes-kxzpmr-media"
  );
  assert.equal(
    resolveVybesStorageBucket({
      VYBES_STORAGE_BUCKET: SHARED_DEFAULT_STORAGE_BUCKET,
      VYBES_ALLOW_SHARED_DEFAULT_BUCKET: "true",
    }),
    SHARED_DEFAULT_STORAGE_BUCKET
  );
});
