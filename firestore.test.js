const {
  initializeTestEnvironment,
  assertFails,
  assertSucceeds,
} = require("@firebase/rules-unit-testing");
const { test, before, after, beforeEach } = require("node:test");
const fs = require("node:fs");

let testEnv;
const PROJECT_ID = process.env.GCP_PROJECT || "demo-no-project";
const ALICE = "alice_uid_001";
const BOB = "bob_uid_002";
const CAROL = "carol_uid_003";

const [emulatorHost, emulatorPortStr] = (process.env.FIRESTORE_EMULATOR_HOST || "127.0.0.1:8085").split(":");
const emulatorPort = parseInt(emulatorPortStr, 10);

before(async () => {
  const rules = fs.readFileSync("./firestore.rules", "utf8");
  testEnv = await initializeTestEnvironment({
    projectId: PROJECT_ID,
    firestore: {
      rules,
      host: emulatorHost,
      port: emulatorPort,
    },
  });
});

after(async () => {
  if (testEnv) await testEnv.cleanup();
});

beforeEach(async () => {
  if (testEnv) await testEnv.clearFirestore();
});

const past = (ms = 5000) => new Date(Date.now() - ms);

test("Unauthenticated users cannot read or write any collection", async () => {
  const db = testEnv.unauthenticatedContext().firestore();
  await assertFails(db.collection("posts").get());
  await assertFails(db.collection("public_profiles").get());
  await assertFails(db.collection("users").doc(ALICE).get());
  await assertFails(
    db.collection("posts").doc("p1").set({
      authorId: ALICE,
      authorName: "Alice",
      authorUsername: "alice",
      mediaUrl: "https://example.com/a.jpg",
      mediaType: "PHOTO",
      caption: "Hi",
      likesCount: 0,
      commentsCount: 0,
      createdAt: past(),
      updatedAt: past(),
    })
  );
});

test("Private user doc isolates PII strictly to owner", async () => {
  const aliceDb = testEnv.authenticatedContext(ALICE).firestore();
  const bobDb = testEnv.authenticatedContext(BOB).firestore();

  await assertSucceeds(
    aliceDb.collection("users").doc(ALICE).set({
      userId: ALICE,
      email: "alice@example.com",
      privateAccount: false,
      showMusicActivity: true,
      notifyLikes: true,
      notifyComments: true,
      notifyMessages: true,
      createdAt: past(10000),
      updatedAt: past(10000),
    })
  );

  // Bob cannot read or modify Alice's private user document
  await assertFails(bobDb.collection("users").doc(ALICE).get());
  await assertFails(
    bobDb.collection("users").doc(ALICE).update({
      privateAccount: true,
      updatedAt: past(),
    })
  );

  // Owner partial update succeeds
  await assertSucceeds(
    aliceDb.collection("users").doc(ALICE).update({
      showMusicActivity: false,
      updatedAt: past(),
    })
  );

  // Reject future timestamp
  await assertFails(
    aliceDb.collection("users").doc(ALICE).update({
      showMusicActivity: true,
      updatedAt: new Date(Date.now() + 120000),
    })
  );

  // Reject ghost field
  await assertFails(
    aliceDb.collection("users").doc(ALICE).update({
      isAdmin: true,
      updatedAt: past(),
    })
  );
});

test("User subcollections (liked_tracks, recently_played, saved_posts) are owner-only", async () => {
  const aliceDb = testEnv.authenticatedContext(ALICE).firestore();
  const bobDb = testEnv.authenticatedContext(BOB).firestore();

  const track = {
    trackId: "track_abc123",
    title: "Midnight Pulse",
    artist: "Neon Echo",
    genre: "Electronic",
    artworkUrl: "https://example.com/art.jpg",
    streamUrl: "https://api.audius.co/v1/tracks/abc123/stream?app_name=VYBES",
    durationMs: 214000,
    provider: "AUDIUS",
    downloadable: true,
    fullTrackAvailable: true,
    createdAt: past(10000),
    updatedAt: past(10000),
  };

  await assertSucceeds(
    aliceDb.collection("users").doc(ALICE).collection("liked_tracks").doc("track_abc123").set(track)
  );
  await assertSucceeds(
    aliceDb.collection("users").doc(ALICE).collection("liked_tracks").get()
  );
  await assertFails(
    bobDb.collection("users").doc(ALICE).collection("liked_tracks").get()
  );
  await assertFails(
    bobDb.collection("users").doc(ALICE).collection("liked_tracks").doc("track_abc123").delete()
  );
});

test("Posts allow author creation, bounded likes/comments count updates, and block hijacking", async () => {
  const aliceDb = testEnv.authenticatedContext(ALICE).firestore();
  const bobDb = testEnv.authenticatedContext(BOB).firestore();

  await assertSucceeds(
    aliceDb.collection("posts").doc("post_1").set({
      authorId: ALICE,
      authorName: "Alice",
      authorUsername: "alice",
      mediaUrl: "https://example.com/photo.jpg",
      mediaType: "PHOTO",
      caption: "Studio session #nightvibes",
      hashtags: ["nightvibes"],
      attachedTrackId: "D7g52",
      attachedTrackTitle: "Synth Drift",
      attachedTrackArtist: "Wave Lab",
      attachedTrackStreamUrl: "https://api.audius.co/v1/tracks/D7g52/stream?app_name=VYBES",
      attachedTrackDurationMs: 195000,
      likesCount: 0,
      commentsCount: 0,
      createdAt: past(10000),
      updatedAt: past(10000),
    })
  );

  // Reject spoofed authorId
  await assertFails(
    bobDb.collection("posts").doc("post_spoof").set({
      authorId: ALICE,
      authorName: "Alice",
      authorUsername: "alice",
      mediaUrl: "https://example.com/photo.jpg",
      mediaType: "PHOTO",
      caption: "Spoof",
      likesCount: 0,
      commentsCount: 0,
      createdAt: past(),
      updatedAt: past(),
    })
  );

  // Bob can increment likesCount by +1
  await assertSucceeds(
    bobDb.collection("posts").doc("post_1").update({
      likesCount: 1,
      updatedAt: past(),
    })
  );

  // Bob cannot jump likesCount by +50 or hijack caption
  await assertFails(
    bobDb.collection("posts").doc("post_1").update({
      likesCount: 50,
      updatedAt: past(),
    })
  );
  await assertFails(
    bobDb.collection("posts").doc("post_1").update({
      caption: "Hacked caption",
      updatedAt: past(),
    })
  );
  await assertFails(bobDb.collection("posts").doc("post_1").delete());

  // Like subcollection owner-only
  await assertSucceeds(
    bobDb.collection("posts").doc("post_1").collection("likes").doc(BOB).set({
      userId: BOB,
      createdAt: past(),
    })
  );
  await assertFails(
    bobDb.collection("posts").doc("post_1").collection("likes").doc(ALICE).set({
      userId: ALICE,
      createdAt: past(),
    })
  );
});

test("Collaborative playlists enforce owner & collaborator boundaries", async () => {
  const aliceDb = testEnv.authenticatedContext(ALICE).firestore();
  const bobDb = testEnv.authenticatedContext(BOB).firestore();
  const carolDb = testEnv.authenticatedContext(CAROL).firestore();

  await assertSucceeds(
    aliceDb.collection("playlists").doc("pl_1").set({
      ownerId: ALICE,
      ownerName: "Alice",
      title: "Late Night Drives",
      description: "Electric purple atmosphere",
      collaborative: true,
      publicVisible: false,
      collaboratorUids: [BOB],
      tracks: [],
      createdAt: past(10000),
      updatedAt: past(10000),
    })
  );

  // Filtered queries work
  await assertSucceeds(
    aliceDb.collection("playlists").where("ownerId", "==", ALICE).get()
  );
  await assertSucceeds(
    bobDb.collection("playlists").where("collaboratorUids", "array-contains", BOB).get()
  );

  // Bob (collaborator) can add tracks
  await assertSucceeds(
    bobDb.collection("playlists").doc("pl_1").update({
      tracks: [{ trackId: "t1", title: "Echo", artist: "Kairo", streamUrl: "https://api.audius.co/v1/tracks/t1/stream", durationMs: 200000, artworkUrl: "", provider: "AUDIUS" }],
      updatedAt: past(),
    })
  );

  // Bob cannot rename playlist or delete it
  await assertFails(
    bobDb.collection("playlists").doc("pl_1").update({
      title: "Renamed by Bob",
      updatedAt: past(),
    })
  );
  await assertFails(bobDb.collection("playlists").doc("pl_1").delete());

  // Carol (outsider) cannot read or update private playlist
  await assertFails(carolDb.collection("playlists").doc("pl_1").get());
  await assertFails(carolDb.collection("playlists").get());
});

test("Conversations & messages strictly isolate to memberUids", async () => {
  const aliceDb = testEnv.authenticatedContext(ALICE).firestore();
  const bobDb = testEnv.authenticatedContext(BOB).firestore();
  const carolDb = testEnv.authenticatedContext(CAROL).firestore();

  await assertSucceeds(
    aliceDb.collection("conversations").doc("conv_1").set({
      memberUids: [ALICE, BOB],
      memberNames: { [ALICE]: "Alice", [BOB]: "Bob" },
      memberAvatars: {},
      groupChat: false,
      lastMessage: "Listen to this!",
      lastMessageSenderId: ALICE,
      createdAt: past(10000),
      updatedAt: past(10000),
    })
  );

  await assertSucceeds(
    aliceDb.collection("conversations").doc("conv_1").collection("messages").doc("m1").set({
      memberUids: [ALICE, BOB],
      senderId: ALICE,
      senderName: "Alice",
      text: "Check this full track out",
      messageType: "TRACK",
      sharedTrackId: "t99",
      sharedTrackTitle: "Velvet Sky",
      sharedTrackArtist: "Luma",
      sharedTrackStreamUrl: "https://api.audius.co/v1/tracks/t99/stream",
      sharedTrackDurationMs: 240000,
      createdAt: past(),
    })
  );

  // Member queries match allow list
  await assertSucceeds(
    bobDb.collection("conversations").where("memberUids", "array-contains", BOB).get()
  );
  await assertSucceeds(
    bobDb.collection("conversations").doc("conv_1").collection("messages")
      .where("memberUids", "array-contains", BOB).get()
  );

  // Outsider blocked on conv, unfiltered query, direct message read, and message create
  await assertFails(carolDb.collection("conversations").doc("conv_1").get());
  await assertFails(carolDb.collection("conversations").get());
  await assertFails(
    carolDb.collection("conversations").doc("conv_1").collection("messages").doc("m1").get()
  );
  await assertFails(
    carolDb.collection("conversations").doc("conv_1").collection("messages").get()
  );
  await assertFails(
    carolDb.collection("conversations").doc("conv_1").collection("messages").doc("m2").set({
      memberUids: [ALICE, BOB, CAROL],
      senderId: CAROL,
      senderName: "Carol",
      text: "Intrusion",
      messageType: "TEXT",
      createdAt: past(),
    })
  );
  const carolSnap = await assertSucceeds(
    carolDb.collection("conversations").doc("conv_1").collection("messages")
      .where("memberUids", "array-contains", CAROL).get()
  );
  if (carolSnap.size !== 0) throw new Error("Carol should see zero messages");
});

test("Public profiles & follows enforce self-ownership and bounded counts", async () => {
  const aliceDb = testEnv.authenticatedContext(ALICE).firestore();
  const bobDb = testEnv.authenticatedContext(BOB).firestore();

  await assertSucceeds(
    aliceDb.collection("public_profiles").doc(ALICE).set({
      userId: ALICE,
      displayName: "Alice Nova",
      username: "alicenova",
      bio: "Music & visuals",
      followersCount: 0,
      followingCount: 0,
      postsCount: 0,
      showMusicActivity: true,
      createdAt: past(10000),
      updatedAt: past(10000),
    })
  );

  await assertSucceeds(
    bobDb.collection("follows").doc(`${BOB}_${ALICE}`).set({
      followerId: BOB,
      targetId: ALICE,
      createdAt: past(),
    })
  );
  await assertSucceeds(
    bobDb.collection("public_profiles").doc(ALICE).update({
      followersCount: 1,
      updatedAt: past(),
    })
  );
  await assertFails(
    bobDb.collection("public_profiles").doc(ALICE).update({
      displayName: "Hijacked",
      updatedAt: past(),
    })
  );
});

test("Username reservations enforce atomic uniqueness, block list/hijack, and allow exact availability get", async () => {
  const unauthDb = testEnv.unauthenticatedContext().firestore();
  const aliceDb = testEnv.authenticatedContext(ALICE).firestore();
  const bobDb = testEnv.authenticatedContext(BOB).firestore();

  // Pre-signup availability check via exact get returns empty (allowed), list is denied
  const beforeSnap = await assertSucceeds(unauthDb.collection("usernames").doc("vybes_star").get());
  if (beforeSnap.exists) throw new Error("Expected username to be available");
  await assertFails(unauthDb.collection("usernames").get());
  await assertFails(aliceDb.collection("usernames").get());

  // Unauthenticated cannot reserve
  await assertFails(
    unauthDb.collection("usernames").doc("vybes_star").set({
      userId: ALICE,
      createdAt: past(),
    })
  );

  // Alice reserves lowercase username
  await assertSucceeds(
    aliceDb.collection("usernames").doc("vybes_star").set({
      userId: ALICE,
      createdAt: past(),
    })
  );

  // Reject uppercase IDs (case-insensitive enforcement at DB level)
  await assertFails(
    bobDb.collection("usernames").doc("Vybes_Star").set({
      userId: BOB,
      createdAt: past(),
    })
  );

  // Bob cannot overwrite/steal Alice's username
  await assertFails(
    bobDb.collection("usernames").doc("vybes_star").set({
      userId: BOB,
      createdAt: past(),
    })
  );
  await assertFails(bobDb.collection("usernames").doc("vybes_star").delete());

  // Exact lookup now shows reserved
  const afterSnap = await assertSucceeds(unauthDb.collection("usernames").doc("vybes_star").get());
  if (!afterSnap.exists) throw new Error("Expected username to be taken");

  // Alice can release her own username on rename
  await assertSucceeds(aliceDb.collection("usernames").doc("vybes_star").delete());
});

test("Private DOB/age enforces 13+ restriction and is rejected on public_profiles", async () => {
  const aliceDb = testEnv.authenticatedContext(ALICE).firestore();
  const bobDb = testEnv.authenticatedContext(BOB).firestore();

  // Under-13 age rejected on users/{uid}
  await assertFails(
    aliceDb.collection("users").doc(ALICE).set({
      userId: ALICE,
      email: "kid@example.com",
      dateOfBirth: "2019-05-01",
      age: 7,
      profileCompleted: true,
      privateAccount: false,
      showMusicActivity: true,
      notifyLikes: true,
      notifyComments: true,
      notifyMessages: true,
      createdAt: past(),
      updatedAt: past(),
    })
  );

  // Valid 13+ DOB/age accepted privately
  await assertSucceeds(
    aliceDb.collection("users").doc(ALICE).set({
      userId: ALICE,
      email: "alice@example.com",
      dateOfBirth: "2002-08-14",
      age: 24,
      profileCompleted: true,
      privateAccount: false,
      showMusicActivity: true,
      notifyLikes: true,
      notifyComments: true,
      notifyMessages: true,
      createdAt: past(),
      updatedAt: past(),
    })
  );

  // Bob cannot read Alice's private DOB/age
  await assertFails(bobDb.collection("users").doc(ALICE).get());

  // Email and dateOfBirth strictly rejected on public_profiles
  await assertFails(
    aliceDb.collection("public_profiles").doc(ALICE).set({
      userId: ALICE,
      displayName: "Alice Nova",
      username: "alicenova",
      email: "alice@example.com",
      dateOfBirth: "2002-08-14",
      followersCount: 0,
      followingCount: 0,
      postsCount: 0,
      showMusicActivity: true,
      createdAt: past(),
      updatedAt: past(),
    })
  );
});

test("Phase 2: Post editing, carousel mediaUrls, mentions, and author comment moderation", async () => {
  const aliceDb = testEnv.authenticatedContext(ALICE).firestore();
  const bobDb = testEnv.authenticatedContext(BOB).firestore();
  const carolDb = testEnv.authenticatedContext(CAROL).firestore();

  await assertSucceeds(
    aliceDb.collection("posts").doc("p2_carousel").set({
      authorId: ALICE,
      authorName: "Alice",
      authorUsername: "alice",
      mediaUrl: "https://example.com/1.jpg",
      mediaUrls: ["https://example.com/1.jpg", "https://example.com/2.jpg"],
      mediaType: "PHOTO",
      caption: "First drop @bob #vybes",
      hashtags: ["vybes"],
      mentions: ["bob"],
      taggedUsernames: ["bob"],
      edited: false,
      likesCount: 0,
      commentsCount: 0,
      createdAt: past(10000),
      updatedAt: past(10000),
    })
  );

  // Author can edit caption/mentions/edited flag
  await assertSucceeds(
    aliceDb.collection("posts").doc("p2_carousel").update({
      caption: "Updated drop @bob #vybes #purple",
      hashtags: ["vybes", "purple"],
      mentions: ["bob"],
      edited: true,
      updatedAt: past(),
    })
  );

  // Non-author cannot edit caption
  await assertFails(
    bobDb.collection("posts").doc("p2_carousel").update({
      caption: "Tampered",
      edited: true,
      updatedAt: past(),
    })
  );

  // Bob posts a comment
  await assertSucceeds(
    bobDb.collection("posts").doc("p2_carousel").collection("comments").doc("c1").set({
      authorId: BOB,
      authorName: "Bob",
      authorUsername: "bob",
      text: "Fire drop!",
      hidden: false,
      createdAt: past(),
    })
  );

  // Carol cannot hide or delete Bob's comment
  await assertFails(
    carolDb.collection("posts").doc("p2_carousel").collection("comments").doc("c1").update({ hidden: true })
  );
  await assertFails(
    carolDb.collection("posts").doc("p2_carousel").collection("comments").doc("c1").delete()
  );

  // Post author (Alice) can hide and delete Bob's comment
  await assertSucceeds(
    aliceDb.collection("posts").doc("p2_carousel").collection("comments").doc("c1").update({ hidden: true })
  );
  await assertSucceeds(
    aliceDb.collection("posts").doc("p2_carousel").collection("comments").doc("c1").delete()
  );
});

test("Phase 2: Story viewers/reactions are owner-only list; highlights are owner-only write", async () => {
  const aliceDb = testEnv.authenticatedContext(ALICE).firestore();
  const bobDb = testEnv.authenticatedContext(BOB).firestore();
  const carolDb = testEnv.authenticatedContext(CAROL).firestore();

  await assertSucceeds(
    aliceDb.collection("stories").doc("st_1").set({
      authorId: ALICE,
      authorName: "Alice",
      mediaUrl: "https://example.com/story.jpg",
      mediaType: "PHOTO",
      audience: "CLOSE_FRIENDS",
      caption: "Backstage",
      viewersCount: 0,
      expiresAtMs: Date.now() + 86400000,
      createdAt: past(10000),
    })
  );

  // Bob records view + reaction + increments viewersCount by +1
  await assertSucceeds(
    bobDb.collection("stories").doc("st_1").collection("viewers").doc(BOB).set({
      userId: BOB,
      displayName: "Bob",
      username: "bob",
      viewedAt: past(),
    })
  );
  await assertSucceeds(
    bobDb.collection("stories").doc("st_1").update({ viewersCount: 1 })
  );
  await assertSucceeds(
    bobDb.collection("stories").doc("st_1").collection("reactions").doc(BOB).set({
      userId: BOB,
      displayName: "Bob",
      emoji: "🔥",
      createdAt: past(),
    })
  );

  // Owner (Alice) can list viewers and reactions; outsiders (Bob/Carol) cannot list
  await assertSucceeds(aliceDb.collection("stories").doc("st_1").collection("viewers").get());
  await assertSucceeds(aliceDb.collection("stories").doc("st_1").collection("reactions").get());
  await assertFails(bobDb.collection("stories").doc("st_1").collection("viewers").get());
  await assertFails(carolDb.collection("stories").doc("st_1").collection("reactions").get());

  // Highlights: owner creates/deletes, non-owner reads only
  await assertSucceeds(
    aliceDb.collection("highlights").doc("hl_1").set({
      ownerId: ALICE,
      title: "Studio 2026",
      coverUrl: "https://example.com/story.jpg",
      storyMediaUrls: ["https://example.com/story.jpg"],
      storyCaptions: ["Backstage"],
      createdAt: past(5000),
      updatedAt: past(5000),
    })
  );
  await assertSucceeds(bobDb.collection("highlights").doc("hl_1").get());
  await assertFails(bobDb.collection("highlights").doc("hl_1").delete());
  await assertSucceeds(aliceDb.collection("highlights").doc("hl_1").delete());
});

test("Phase 2: Reels savesCount, saved_reels, sessions, search_history owner isolation", async () => {
  const aliceDb = testEnv.authenticatedContext(ALICE).firestore();
  const bobDb = testEnv.authenticatedContext(BOB).firestore();

  await assertSucceeds(
    aliceDb.collection("reels").doc("r_1").set({
      authorId: ALICE,
      authorName: "Alice",
      authorUsername: "alice",
      mediaUrl: "https://example.com/r.mp4",
      mediaType: "VIDEO",
      caption: "Synth jam",
      originalAudio: true,
      audioLabel: "Original audio • @alice",
      likesCount: 0,
      commentsCount: 0,
      savesCount: 0,
      createdAt: past(10000),
      updatedAt: past(10000),
    })
  );
  await assertSucceeds(
    bobDb.collection("reels").doc("r_1").update({ savesCount: 1, updatedAt: past() })
  );
  await assertFails(
    bobDb.collection("reels").doc("r_1").update({ savesCount: 10, updatedAt: past() })
  );

  // Saved reels, sessions, search_history are strictly owner-only
  await assertSucceeds(
    bobDb.collection("users").doc(BOB).collection("saved_reels").doc("r_1").set({
      reelId: "r_1",
      createdAt: past(),
    })
  );
  await assertFails(aliceDb.collection("users").doc(BOB).collection("saved_reels").get());

  await assertSucceeds(
    aliceDb.collection("users").doc(ALICE).collection("sessions").doc("s_1").set({
      userId: ALICE,
      deviceModel: "Pixel 9",
      osVersion: "Android 15",
      appVersion: "1.0",
      provider: "password",
      lastActiveAt: past(),
    })
  );
  await assertFails(bobDb.collection("users").doc(ALICE).collection("sessions").get());

  await assertSucceeds(
    aliceDb.collection("users").doc(ALICE).collection("search_history").doc("q_1").set({
      query: "#synthwave",
      createdAt: past(),
    })
  );
  await assertFails(bobDb.collection("users").doc(ALICE).collection("search_history").get());
});

test("Phase 2: DM requests, typing, read receipts, message reactions & soft-delete", async () => {
  const aliceDb = testEnv.authenticatedContext(ALICE).firestore();
  const bobDb = testEnv.authenticatedContext(BOB).firestore();
  const carolDb = testEnv.authenticatedContext(CAROL).firestore();

  await assertSucceeds(
    aliceDb.collection("conversations").doc("conv_p2").set({
      memberUids: [ALICE, BOB],
      memberNames: { [ALICE]: "Alice", [BOB]: "Bob" },
      memberAvatars: {},
      groupChat: false,
      isRequest: true,
      requestStatus: "PENDING",
      requestRecipientIds: [BOB],
      typingUids: [],
      lastReadBy: {},
      lastMessage: "Hey!",
      lastMessageSenderId: ALICE,
      createdAt: past(10000),
      updatedAt: past(10000),
    })
  );

  // Bob accepts request, updates typing & read receipts
  await assertSucceeds(
    bobDb.collection("conversations").doc("conv_p2").update({
      isRequest: false,
      requestStatus: "ACCEPTED",
      typingUids: [BOB],
      lastReadBy: { [BOB]: Date.now() },
      updatedAt: past(),
    })
  );

  await assertSucceeds(
    aliceDb.collection("conversations").doc("conv_p2").collection("messages").doc("mp2").set({
      memberUids: [ALICE, BOB],
      senderId: ALICE,
      senderName: "Alice",
      text: "Check this voice vibe",
      messageType: "TEXT",
      reactions: {},
      deleted: false,
      createdAt: past(),
    })
  );

  // Bob can react to Alice's message, cannot soft-delete Alice's message
  await assertSucceeds(
    bobDb.collection("conversations").doc("conv_p2").collection("messages").doc("mp2").update({
      reactions: { [BOB]: "❤️" },
    })
  );
  await assertFails(
    bobDb.collection("conversations").doc("conv_p2").collection("messages").doc("mp2").update({
      deleted: true,
      text: "",
    })
  );
  // Sender (Alice) can soft-delete her own message
  await assertSucceeds(
    aliceDb.collection("conversations").doc("conv_p2").collection("messages").doc("mp2").update({
      deleted: true,
      text: "",
    })
  );
  // Outsider (Carol) blocked
  await assertFails(
    carolDb.collection("conversations").doc("conv_p2").collection("messages").doc("mp2").update({
      reactions: { [CAROL]: "👎" },
    })
  );
});

test("Phase 2: Reports & support tickets are create-by-self, read-own-only, immutable", async () => {
  const aliceDb = testEnv.authenticatedContext(ALICE).firestore();
  const bobDb = testEnv.authenticatedContext(BOB).firestore();

  await assertSucceeds(
    aliceDb.collection("reports").doc("rep_1").set({
      reporterId: ALICE,
      targetType: "POST",
      targetId: "p1",
      reason: "Spam or misleading",
      details: "Repeated promo links",
      status: "OPEN",
      createdAt: past(),
    })
  );
  await assertSucceeds(aliceDb.collection("reports").where("reporterId", "==", ALICE).get());
  await assertFails(bobDb.collection("reports").doc("rep_1").get());
  await assertFails(aliceDb.collection("reports").doc("rep_1").update({ status: "CLOSED" }));
  await assertFails(aliceDb.collection("reports").doc("rep_1").delete());

  await assertSucceeds(
    aliceDb.collection("support_reports").doc("sup_1").set({
      userId: ALICE,
      category: "Bug",
      subject: "Audio skip",
      description: "Track skips after seek",
      status: "OPEN",
      createdAt: past(),
    })
  );
  await assertSucceeds(aliceDb.collection("support_reports").where("userId", "==", ALICE).get());
  await assertFails(bobDb.collection("support_reports").doc("sup_1").get());
  await assertFails(aliceDb.collection("support_reports").doc("sup_1").delete());
});

test("Phase 3: Zero-trust Admin RBAC blocks self-elevation & email-only spoofing", async () => {
  const spooferDb = testEnv
    .authenticatedContext("spoof_uid", { email: "imaryan315@gmail.com", email_verified: true })
    .firestore();
  const aliceDb = testEnv.authenticatedContext(ALICE).firestore();

  // Matching email WITHOUT server custom claim or admin_roles doc grants ZERO access
  await assertFails(
    spooferDb.collection("admin_roles").doc("spoof_uid").set({
      userId: "spoof_uid",
      email: "imaryan315@gmail.com",
      role: "SUPER_ADMIN",
      status: "ACTIVE",
      protectedOwner: true,
    })
  );
  await assertFails(spooferDb.collection("admin_roles").get());
  await assertFails(spooferDb.collection("audit_logs").get());
  await assertFails(spooferDb.collection("admin_invites").get());
  await assertFails(spooferDb.collection("reports").get());
  await assertFails(
    aliceDb.collection("music_curation").doc("global").set({ promoBannerTitle: "Hacked" })
  );
  await assertFails(
    aliceDb.collection("platform_settings").doc("global").set({ maintenanceMode: true })
  );
  await assertFails(
    aliceDb.collection("announcements").doc("a1").set({ title: "Fake", message: "Spam" })
  );
});

test("Phase 3: Super Admin protected owner cannot be removed/demoted & invites are Super Admin only", async () => {
  const OWNER = "owner_uid_999";
  const TEAM = "team_uid_888";

  await testEnv.withSecurityRulesDisabled(async (ctx) => {
    const adminDb = ctx.firestore();
    await adminDb.collection("admin_roles").doc(OWNER).set({
      userId: OWNER,
      email: "imaryan315@gmail.com",
      role: "SUPER_ADMIN",
      permissions: ["manage_team", "manage_roles", "manage_users", "manage_settings"],
      status: "ACTIVE",
      protectedOwner: true,
    });
  });

  const ownerDb = testEnv
    .authenticatedContext(OWNER, { superAdmin: true, role: "SUPER_ADMIN" })
    .firestore();
  const teamDb = testEnv.authenticatedContext(TEAM).firestore();

  // Cannot delete or demote protected Super Admin even as Super Admin
  await assertFails(ownerDb.collection("admin_roles").doc(OWNER).delete());
  await assertFails(
    ownerDb.collection("admin_roles").doc(OWNER).update({ role: "MODERATOR", protectedOwner: false })
  );

  // Super Admin can add a non-owner MODERATOR, cannot create another SUPER_ADMIN
  await assertFails(
    ownerDb.collection("admin_roles").doc(TEAM).set({
      userId: TEAM,
      email: "other@vybes.app",
      role: "SUPER_ADMIN",
      status: "ACTIVE",
      protectedOwner: false,
    })
  );
  await assertSucceeds(
    ownerDb.collection("admin_roles").doc(TEAM).set({
      userId: TEAM,
      email: "mod@vybes.app",
      role: "MODERATOR",
      permissions: ["moderate_content", "manage_reports", "view_audit_logs"],
      status: "ACTIVE",
      protectedOwner: false,
    })
  );

  // Super Admin can create and revoke PENDING invite; ordinary user cannot
  await assertSucceeds(
    ownerDb.collection("admin_invites").doc("inv_1").set({
      email: "new@vybes.app",
      role: "MUSIC_MANAGER",
      permissions: ["manage_music"],
      tokenHash: "a".repeat(64),
      status: "PENDING",
      invitedByUid: OWNER,
      expiresAtMs: Date.now() + 86400000,
      createdAt: past(),
    })
  );
  await assertFails(
    ownerDb.collection("admin_invites").doc("inv_1").update({ status: "ACCEPTED" })
  );
  await assertSucceeds(
    ownerDb.collection("admin_invites").doc("inv_1").update({ status: "REVOKED" })
  );
  await assertFails(teamDb.collection("admin_invites").get());
  await assertFails(ownerDb.collection("admin_invites").doc("inv_1").delete());
});

test("Phase 3: Music Manager vs Analytics vs Moderator permissions & immutable audit logs", async () => {
  const MOD = "mod_uid_101";
  const MUSIC = "music_uid_102";
  const ANALYTICS = "analytics_uid_103";

  await testEnv.withSecurityRulesDisabled(async (ctx) => {
    const adminDb = ctx.firestore();
    await adminDb.collection("admin_roles").doc(MOD).set({
      userId: MOD,
      role: "MODERATOR",
      permissions: ["moderate_content", "manage_reports", "view_audit_logs"],
      status: "ACTIVE",
      protectedOwner: false,
    });
    await adminDb.collection("admin_roles").doc(MUSIC).set({
      userId: MUSIC,
      role: "MUSIC_MANAGER",
      permissions: ["manage_music", "view_analytics"],
      status: "ACTIVE",
      protectedOwner: false,
    });
    await adminDb.collection("admin_roles").doc(ANALYTICS).set({
      userId: ANALYTICS,
      role: "ANALYTICS",
      permissions: ["view_analytics"],
      status: "ACTIVE",
      protectedOwner: false,
    });
    await adminDb.collection("posts").doc("p_flagged").set({
      authorId: ALICE,
      authorName: "Alice",
      authorUsername: "alice",
      mediaUrl: "https://example.com/p.jpg",
      mediaType: "PHOTO",
      caption: "Reported post",
      likesCount: 0,
      commentsCount: 0,
      createdAt: past(10000),
      updatedAt: past(10000),
    });
    await adminDb.collection("reports").doc("rep_admin").set({
      reporterId: BOB,
      targetType: "POST",
      targetId: "p_flagged",
      reason: "Spam",
      status: "OPEN",
      createdAt: past(5000),
    });
    await adminDb.collection("analytics_daily").doc("2026_12_23").set({
      registrations: 12,
      activeUsers: 45,
    });
  });

  const modDb = testEnv.authenticatedContext(MOD).firestore();
  const musicDb = testEnv.authenticatedContext(MUSIC).firestore();
  const analyticsDb = testEnv.authenticatedContext(ANALYTICS).firestore();

  // Moderator can review reports & delete flagged posts, cannot edit music curation
  await assertSucceeds(
    modDb.collection("reports").doc("rep_admin").update({
      status: "RESOLVED",
      resolutionNote: "Removed spam post",
      reviewedBy: MOD,
      reviewedAt: past(),
    })
  );
  await assertSucceeds(modDb.collection("posts").doc("p_flagged").delete());
  await assertFails(
    modDb.collection("music_curation").doc("global").set({ promoBannerTitle: "Nope" })
  );

  // Music Manager can update music curation, cannot read reports or delete users/posts
  await assertSucceeds(
    musicDb.collection("music_curation").doc("global").set({
      promoBannerTitle: "Fresh Weekend Picks",
      featuredArtists: ["Arijit Singh"],
    })
  );
  await assertFails(musicDb.collection("reports").get());

  // Analytics is strictly read-only on analytics_daily
  await assertSucceeds(analyticsDb.collection("analytics_daily").doc("2026_12_23").get());
  await assertFails(
    analyticsDb.collection("analytics_daily").doc("2026_12_23").update({ registrations: 999 })
  );
  await assertFails(analyticsDb.collection("audit_logs").get());

  // Audit logs are append-only & immutable
  await assertSucceeds(
    modDb.collection("audit_logs").doc("log_1").set({
      actorUid: MOD,
      actorName: "Moderator",
      actorRole: "MODERATOR",
      action: "CONTENT_REMOVED_POSTS",
      targetType: "posts",
      targetId: "p_flagged",
      summary: "Removed spam post",
      createdAt: past(),
    })
  );
  await assertSucceeds(modDb.collection("audit_logs").doc("log_1").get());
  await assertFails(modDb.collection("audit_logs").doc("log_1").update({ summary: "Tampered" }));
  await assertFails(modDb.collection("audit_logs").doc("log_1").delete());
});

test("Phase 3: Music listening signals & prefs are strictly owner-only", async () => {
  const aliceDb = testEnv.authenticatedContext(ALICE).firestore();
  const bobDb = testEnv.authenticatedContext(BOB).firestore();

  await assertSucceeds(
    aliceDb.collection("users").doc(ALICE).collection("music_signals").doc("track_1").set({
      title: "Tum Hi Ho",
      artist: "Arijit Singh",
      genre: "Romantic",
      playCount: 4,
      completionCount: 3,
      skipCount: 0,
    })
  );
  await assertSucceeds(
    aliceDb.collection("users").doc(ALICE).collection("music_prefs").doc("privacy").set({
      personalizationEnabled: true,
    })
  );
  await assertFails(bobDb.collection("users").doc(ALICE).collection("music_signals").get());
  await assertFails(bobDb.collection("users").doc(ALICE).collection("music_prefs").get());
});

test("Security Audit: fcm_tokens strictly owner-only with schema validation", async () => {
  const aliceDb = testEnv.authenticatedContext(ALICE).firestore();
  const bobDb = testEnv.authenticatedContext(BOB).firestore();

  await assertSucceeds(
    aliceDb.collection("users").doc(ALICE).collection("fcm_tokens").doc("tok_1").set({
      token: "fcm_valid_device_token_1234567890",
      platform: "android",
      updatedAt: past(),
    })
  );
  // Reject invalid platform or extra fields
  await assertFails(
    aliceDb.collection("users").doc(ALICE).collection("fcm_tokens").doc("tok_bad").set({
      token: "fcm_valid_device_token_1234567890",
      platform: "symbian",
      updatedAt: past(),
    })
  );
  await assertFails(
    aliceDb.collection("users").doc(ALICE).collection("fcm_tokens").doc("tok_extra").set({
      token: "fcm_valid_device_token_1234567890",
      platform: "android",
      isAdmin: true,
      updatedAt: past(),
    })
  );
  // Bob cannot read or delete Alice's FCM token
  await assertFails(bobDb.collection("users").doc(ALICE).collection("fcm_tokens").get());
  await assertFails(bobDb.collection("users").doc(ALICE).collection("fcm_tokens").doc("tok_1").delete());
});

test("Security Audit: Suspended user cannot unsuspend self; admin with manage_users can", async () => {
  const ADMIN = "admin_users_uid";
  await testEnv.withSecurityRulesDisabled(async (ctx) => {
    const adminDb = ctx.firestore();
    await adminDb.collection("admin_roles").doc(ADMIN).set({
      userId: ADMIN,
      role: "ADMIN",
      permissions: ["manage_users"],
      status: "ACTIVE",
      protectedOwner: false,
    });
    await adminDb.collection("public_profiles").doc(ALICE).set({
      userId: ALICE,
      displayName: "Alice",
      username: "alice",
      followersCount: 0,
      followingCount: 0,
      postsCount: 0,
      showMusicActivity: true,
      suspended: true,
      createdAt: past(10000),
      updatedAt: past(10000),
    });
  });

  const aliceDb = testEnv.authenticatedContext(ALICE).firestore();
  const adminDb = testEnv.authenticatedContext(ADMIN).firestore();

  // Suspended user CANNOT restore themselves
  await assertFails(
    aliceDb.collection("public_profiles").doc(ALICE).update({
      suspended: false,
      updatedAt: past(),
    })
  );
  // Admin with manage_users CAN restore
  await assertSucceeds(
    adminDb.collection("public_profiles").doc(ALICE).update({
      suspended: false,
      updatedAt: past(),
    })
  );
});

test("Security Audit: music_prefs rejects invalid boolean types", async () => {
  const aliceDb = testEnv.authenticatedContext(ALICE).firestore();
  await assertFails(
    aliceDb.collection("users").doc(ALICE).collection("music_prefs").doc("privacy").set({
      personalizationEnabled: "yes_hacked",
    })
  );
  await assertSucceeds(
    aliceDb.collection("users").doc(ALICE).collection("music_prefs").doc("privacy").set({
      personalizationEnabled: false,
      collectListeningHistory: false,
    })
  );
});




