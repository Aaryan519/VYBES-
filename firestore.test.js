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

  await testEnv.withSecurityRulesDisabled(async (ctx) => {
    await ctx.firestore().collection("users").doc(ALICE).set({
      userId: ALICE,
      privateAccount: false,
      showMusicActivity: true,
      notifyLikes: true,
      notifyComments: true,
      notifyMessages: true,
      closeFriendUids: [BOB],
      createdAt: past(20000),
      updatedAt: past(20000),
    });
  });

  await assertSucceeds(
    aliceDb.collection("stories").doc("st_1").set({
      authorId: ALICE,
      authorName: "Alice",
      authorPrivate: false,
      mediaUrl: "https://example.com/story.jpg",
      mediaType: "PHOTO",
      audience: "CLOSE_FRIENDS",
      closeFriendUids: [BOB],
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

  // Bob accepts request, clears requestRecipientIds, updates typing & read receipts
  await assertSucceeds(
    bobDb.collection("conversations").doc("conv_p2").update({
      isRequest: false,
      requestStatus: "ACCEPTED",
      requestRecipientIds: [],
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

test("Phase 3.6A: DM message reactions enforce own-key-only updates and block overwrites", async () => {
  const aliceDb = testEnv.authenticatedContext(ALICE).firestore();
  const bobDb = testEnv.authenticatedContext(BOB).firestore();
  const carolDb = testEnv.authenticatedContext(CAROL).firestore();

  const convRef = aliceDb.collection("conversations").doc("conv_react_36a");
  await assertSucceeds(
    convRef.set({
      memberUids: [ALICE, BOB],
      groupChat: false,
      lastMessage: "Hey!",
      lastMessageSenderId: ALICE,
      isRequest: false,
      requestStatus: "ACCEPTED",
      createdAt: past(),
      updatedAt: past(),
    })
  );

  const msgRefAlice = convRef.collection("messages").doc("msg_1");
  const msgRefBob = bobDb.collection("conversations").doc("conv_react_36a").collection("messages").doc("msg_1");
  const msgRefCarol = carolDb.collection("conversations").doc("conv_react_36a").collection("messages").doc("msg_1");

  await assertSucceeds(
    msgRefAlice.set({
      memberUids: [ALICE, BOB],
      senderId: ALICE,
      senderName: "Alice",
      text: "Drop a reaction",
      messageType: "TEXT",
      reactions: {},
      deleted: false,
      createdAt: past(),
    })
  );

  // 1. Own reaction creation (Alice & Bob independently)
  await assertSucceeds(msgRefAlice.update({ reactions: { [ALICE]: "🔥" } }));
  await assertSucceeds(msgRefBob.update({ reactions: { [ALICE]: "🔥", [BOB]: "❤️" } }));

  // 2. Own reaction update (Alice changes her own emoji while preserving Bob's)
  await assertSucceeds(msgRefAlice.update({ reactions: { [ALICE]: "👏", [BOB]: "❤️" } }));

  // 3. Invalid own reaction values rejected (empty or >12 chars)
  await assertFails(msgRefAlice.update({ reactions: { [ALICE]: "", [BOB]: "❤️" } }));
  await assertFails(msgRefAlice.update({ reactions: { [ALICE]: "1234567890123", [BOB]: "❤️" } }));

  // 4. Modification of another user's reaction rejected
  await assertFails(msgRefAlice.update({ reactions: { [ALICE]: "👏", [BOB]: "👎" } }));
  // Deletion of another user's reaction rejected
  await assertFails(msgRefAlice.update({ reactions: { [ALICE]: "👏" } }));

  // 5. Entire-map replacement rejected (empty map or wiping Bob while changing Alice)
  await assertFails(msgRefAlice.update({ reactions: {} }));
  await assertFails(msgRefBob.update({ reactions: { [BOB]: "😂" } }));

  // 6. Non-member reaction modification rejected
  await assertFails(msgRefCarol.update({ reactions: { [ALICE]: "👏", [BOB]: "❤️", [CAROL]: "👀" } }));

  // 7. Own reaction removal succeeds while preserving the other user's entry
  await assertSucceeds(msgRefAlice.update({ reactions: { [BOB]: "❤️" } }));
  await assertSucceeds(msgRefBob.update({ reactions: {} }));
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
    .authenticatedContext(OWNER, { vybesSuperAdmin: true, vybesRole: "SUPER_ADMIN" })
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

test("Instagram Notes: owner CRUD, 60-char cap, non-owner self-like only", async () => {
  const unauthDb = testEnv.unauthenticatedContext().firestore();
  const aliceDb = testEnv.authenticatedContext(ALICE).firestore();
  const bobDb = testEnv.authenticatedContext(BOB).firestore();

  const validNote = {
    userId: ALICE,
    authorName: "Alice",
    authorUsername: "alice",
    authorAvatarUrl: "",
    text: "Midnight studio session!",
    emoji: "🎧",
    audience: "FOLLOWERS",
    attachedTrackId: "yt_123",
    attachedTrackTitle: "Night Drive",
    attachedTrackArtist: "VYBES",
    attachedTrackArtUrl: "https://example.com/art.jpg",
    attachedTrackStreamUrl: "https://example.com/stream.mp4",
    attachedTrackDurationMs: 210000,
    likedByUids: [],
    expiresAtMs: Date.now() + 86400000,
    createdAt: past(),
    updatedAt: past(),
  };

  // Unauthenticated blocked
  await assertFails(unauthDb.collection("notes").doc(ALICE).get());
  await assertFails(unauthDb.collection("notes").doc(ALICE).set(validNote));

  // Over 60-char text rejected
  await assertFails(
    aliceDb.collection("notes").doc(ALICE).set({
      ...validNote,
      text: "x".repeat(61),
    })
  );

  // Invalid audience rejected
  await assertFails(
    aliceDb.collection("notes").doc(ALICE).set({
      ...validNote,
      audience: "EVERYONE_INVALID",
    })
  );

  // Seed approved follow edge so Bob (follower) can read & like Alice's FOLLOWERS note
  await testEnv.withSecurityRulesDisabled(async (ctx) => {
    await ctx.firestore().collection("follows").doc(`${BOB}_${ALICE}`).set({
      followerId: BOB,
      targetId: ALICE,
      targetPrivate: false,
      createdAt: past(15000),
    });
  });

  // Owner publish & read succeeds
  await assertSucceeds(aliceDb.collection("notes").doc(ALICE).set(validNote));
  await assertSucceeds(bobDb.collection("notes").doc(ALICE).get());

  // Non-owner cannot overwrite text or delete Alice's note
  await assertFails(
    bobDb.collection("notes").doc(ALICE).update({
      text: "Hijacked note",
      updatedAt: past(),
    })
  );
  await assertFails(bobDb.collection("notes").doc(ALICE).delete());

  // Non-owner cannot inject someone else's UID into likedByUids
  await assertFails(
    bobDb.collection("notes").doc(ALICE).update({
      likedByUids: [CAROL],
      updatedAt: past(),
    })
  );

  // Non-owner CAN like & unlike using strictly their own UID
  await assertSucceeds(
    bobDb.collection("notes").doc(ALICE).update({
      likedByUids: [BOB],
      updatedAt: past(),
    })
  );
  await assertSucceeds(
    bobDb.collection("notes").doc(ALICE).update({
      likedByUids: [],
      updatedAt: past(),
    })
  );

  // Owner delete succeeds
  await assertSucceeds(aliceDb.collection("notes").doc(ALICE).delete());
});

test("Shared-Project Isolation: generic/malformed/sibling claims rejected; VYBES namespace enforced; self-elevation blocked", async () => {
  const GENERIC_ADMIN = "generic_admin_uid";
  const MALFORMED = "malformed_claims_uid";
  const ORDINARY = "ordinary_uid";
  const VYBES_OWNER = "vybes_owner_uid";

  await testEnv.withSecurityRulesDisabled(async (ctx) => {
    const adminDb = ctx.firestore();
    await adminDb.collection("admin_roles").doc(VYBES_OWNER).set({
      userId: VYBES_OWNER,
      email: "imaryan315@gmail.com",
      role: "SUPER_ADMIN",
      permissions: ["manage_team", "manage_users"],
      status: "ACTIVE",
      protectedOwner: true,
    });
    await adminDb.collection("users").doc(ORDINARY).set({
      uid: ORDINARY,
      email: "user@example.com",
      username: "ordinaryuser",
    });
  });

  // Generic claims from a sibling app must NEVER grant VYBES privileges
  const genericDb = testEnv
    .authenticatedContext(GENERIC_ADMIN, {
      superAdmin: true,
      role: "SUPER_ADMIN",
      permissions: ["manage_team", "manage_users", "manage_settings"],
      betadropRole: "OWNER",
    })
    .firestore();
  await assertFails(genericDb.collection("admin_invites").get());
  await assertFails(genericDb.collection("audit_logs").get());
  await assertFails(
    genericDb.collection("admin_roles").doc(GENERIC_ADMIN).set({
      userId: GENERIC_ADMIN,
      role: "SUPER_ADMIN",
      status: "ACTIVE",
      protectedOwner: false,
    })
  );

  // Malformed claim types fail closed
  const malformedDb = testEnv
    .authenticatedContext(MALFORMED, {
      vybesSuperAdmin: "true",
      vybesRole: 123,
      vybesPermissions: "manage_team",
    })
    .firestore();
  await assertFails(malformedDb.collection("admin_invites").get());
  await assertFails(malformedDb.collection("audit_logs").get());

  // Ordinary users cannot self-assign VYBES admin_roles
  const ordinaryDb = testEnv.authenticatedContext(ORDINARY).firestore();
  await assertFails(
    ordinaryDb.collection("admin_roles").doc(ORDINARY).set({
      userId: ORDINARY,
      role: "MODERATOR",
      permissions: ["moderate_content"],
      status: "ACTIVE",
      protectedOwner: false,
    })
  );

  // VYBES-namespaced Super Admin is honored while preserving protected owner lock
  const vybesOwnerDb = testEnv
    .authenticatedContext(VYBES_OWNER, {
      vybesSuperAdmin: true,
      vybesRole: "SUPER_ADMIN",
      vybesPermissions: ["manage_team", "manage_users"],
      studentHubTier: "pro",
    })
    .firestore();
  await assertSucceeds(vybesOwnerDb.collection("admin_invites").get());
  await assertFails(vybesOwnerDb.collection("admin_roles").doc(VYBES_OWNER).delete());
});

// =====================================================================
// PHASE 2.1 — Server-Enforced Privacy & Authorization Hardening Tests
// =====================================================================

test("Phase 2.1: Story audience privacy (PUBLIC, FOLLOWERS, CLOSE_FRIENDS, expiry, subcollections)", async () => {
  const DAVE = "dave_uid_004";
  const aliceDb = testEnv.authenticatedContext(ALICE).firestore();
  const bobDb = testEnv.authenticatedContext(BOB).firestore();   // approved follower + close friend
  const carolDb = testEnv.authenticatedContext(CAROL).firestore(); // approved follower, NOT close friend
  const daveDb = testEnv.authenticatedContext(DAVE).firestore();   // unrelated authenticated user

  await testEnv.withSecurityRulesDisabled(async (ctx) => {
    const adminDb = ctx.firestore();
    await adminDb.collection("public_profiles").doc(ALICE).set({
      userId: ALICE, displayName: "Alice", username: "alice",
      privateAccount: false, followersCount: 2, followingCount: 0, postsCount: 0,
      showMusicActivity: true, createdAt: past(20000), updatedAt: past(20000),
    });
    await adminDb.collection("users").doc(ALICE).set({
      userId: ALICE, privateAccount: false, showMusicActivity: true,
      notifyLikes: true, notifyComments: true, notifyMessages: true,
      closeFriendUids: [BOB], createdAt: past(20000), updatedAt: past(20000),
    });
    await adminDb.collection("follows").doc(`${BOB}_${ALICE}`).set({
      followerId: BOB, targetId: ALICE, targetPrivate: false, createdAt: past(15000),
    });
    await adminDb.collection("follows").doc(`${CAROL}_${ALICE}`).set({
      followerId: CAROL, targetId: ALICE, targetPrivate: false, createdAt: past(15000),
    });
    // Seed an expired PUBLIC story
    await adminDb.collection("stories").doc("st_expired").set({
      authorId: ALICE, authorName: "Alice", authorPrivate: false,
      mediaUrl: "https://example.com/exp.jpg", mediaType: "PHOTO",
      audience: "PUBLIC", closeFriendUids: [], caption: "Expired",
      viewersCount: 0, expiresAtMs: Date.now() - 10000, createdAt: past(90000),
    });
  });

  // Create PUBLIC, FOLLOWERS, and CLOSE_FRIENDS stories
  await assertSucceeds(aliceDb.collection("stories").doc("st_pub").set({
    authorId: ALICE, authorName: "Alice", authorPrivate: false,
    mediaUrl: "https://example.com/pub.jpg", mediaType: "PHOTO",
    audience: "PUBLIC", closeFriendUids: [], caption: "Public",
    viewersCount: 0, expiresAtMs: Date.now() + 86400000, createdAt: past(5000),
  }));
  await assertSucceeds(aliceDb.collection("stories").doc("st_fol").set({
    authorId: ALICE, authorName: "Alice", authorPrivate: false,
    mediaUrl: "https://example.com/fol.jpg", mediaType: "PHOTO",
    audience: "FOLLOWERS", closeFriendUids: [], caption: "Followers",
    viewersCount: 0, expiresAtMs: Date.now() + 86400000, createdAt: past(5000),
  }));
  // Reject CLOSE_FRIENDS story containing someone NOT in owner's closeFriendUids
  await assertFails(aliceDb.collection("stories").doc("st_cf_bad").set({
    authorId: ALICE, authorName: "Alice", authorPrivate: false,
    mediaUrl: "https://example.com/cf.jpg", mediaType: "PHOTO",
    audience: "CLOSE_FRIENDS", closeFriendUids: [CAROL], caption: "Bad CF",
    viewersCount: 0, expiresAtMs: Date.now() + 86400000, createdAt: past(5000),
  }));
  await assertSucceeds(aliceDb.collection("stories").doc("st_cf").set({
    authorId: ALICE, authorName: "Alice", authorPrivate: false,
    mediaUrl: "https://example.com/cf.jpg", mediaType: "PHOTO",
    audience: "CLOSE_FRIENDS", closeFriendUids: [BOB], caption: "CF",
    viewersCount: 0, expiresAtMs: Date.now() + 86400000, createdAt: past(5000),
  }));

  // PUBLIC story: everyone reads active; expired blocked for non-owner, allowed for owner
  await assertSucceeds(daveDb.collection("stories").doc("st_pub").get());
  await assertSucceeds(aliceDb.collection("stories").doc("st_expired").get());
  await assertFails(daveDb.collection("stories").doc("st_expired").get());
  await assertFails(bobDb.collection("stories").doc("st_expired").get());
  await assertFails(daveDb.collection("stories").doc("st_expired").collection("viewers").doc(DAVE).set({
    userId: DAVE, viewedAt: past(),
  }));

  // FOLLOWERS story: approved followers (Bob, Carol) read; unrelated (Dave) denied
  await assertSucceeds(bobDb.collection("stories").doc("st_fol").get());
  await assertSucceeds(carolDb.collection("stories").doc("st_fol").get());
  await assertFails(daveDb.collection("stories").doc("st_fol").get());
  await assertFails(daveDb.collection("stories").doc("st_fol").collection("viewers").doc(DAVE).set({
    userId: DAVE, viewedAt: past(),
  }));
  await assertFails(daveDb.collection("stories").doc("st_fol").collection("reactions").doc(DAVE).set({
    userId: DAVE, emoji: "🔥", createdAt: past(),
  }));

  // CLOSE_FRIENDS story: Alice & Bob read; Carol (follower) & Dave (unrelated) denied
  await assertSucceeds(aliceDb.collection("stories").doc("st_cf").get());
  await assertSucceeds(bobDb.collection("stories").doc("st_cf").get());
  await assertFails(carolDb.collection("stories").doc("st_cf").get());
  await assertFails(daveDb.collection("stories").doc("st_cf").get());
  await assertFails(carolDb.collection("stories").doc("st_cf").collection("viewers").doc(CAROL).set({
    userId: CAROL, viewedAt: past(),
  }));
  await assertFails(carolDb.collection("stories").doc("st_cf").collection("reactions").doc(CAROL).set({
    userId: CAROL, emoji: "❤️", createdAt: past(),
  }));

  // Live revocation: remove Bob from closeFriendUids -> Bob IMMEDIATELY denied on get
  await testEnv.withSecurityRulesDisabled(async (ctx) => {
    await ctx.firestore().collection("users").doc(ALICE).update({ closeFriendUids: [] });
  });
  await assertFails(bobDb.collection("stories").doc("st_cf").get());

  // Unfiltered list denied for non-owner; scoped queries succeed
  await assertFails(daveDb.collection("stories").get());
  await assertSucceeds(
    daveDb.collection("stories")
      .where("authorPrivate", "==", false)
      .where("audience", "==", "PUBLIC")
      .where("expiresAtMs", ">", Date.now())
      .get()
  );
  await assertSucceeds(aliceDb.collection("stories").where("authorId", "==", ALICE).get());
});

test("Phase 2.1: Notes privacy (PUBLIC, FOLLOWERS, CLOSE_FRIENDS, expiry, unauthorized like blocked)", async () => {
  const DAVE = "dave_uid_004";
  const aliceDb = testEnv.authenticatedContext(ALICE).firestore();
  const bobDb = testEnv.authenticatedContext(BOB).firestore();   // follower + close friend
  const carolDb = testEnv.authenticatedContext(CAROL).firestore(); // follower only
  const daveDb = testEnv.authenticatedContext(DAVE).firestore();   // unrelated

  await testEnv.withSecurityRulesDisabled(async (ctx) => {
    const adminDb = ctx.firestore();
    await adminDb.collection("public_profiles").doc(ALICE).set({
      userId: ALICE, displayName: "Alice", username: "alice",
      privateAccount: false, followersCount: 2, followingCount: 0, postsCount: 0,
      showMusicActivity: true, createdAt: past(20000), updatedAt: past(20000),
    });
    await adminDb.collection("users").doc(ALICE).set({
      userId: ALICE, privateAccount: false, showMusicActivity: true,
      notifyLikes: true, notifyComments: true, notifyMessages: true,
      closeFriendUids: [BOB], createdAt: past(20000), updatedAt: past(20000),
    });
    await adminDb.collection("follows").doc(`${BOB}_${ALICE}`).set({
      followerId: BOB, targetId: ALICE, targetPrivate: false, createdAt: past(15000),
    });
    await adminDb.collection("follows").doc(`${CAROL}_${ALICE}`).set({
      followerId: CAROL, targetId: ALICE, targetPrivate: false, createdAt: past(15000),
    });
  });

  const base = {
    userId: ALICE, authorName: "Alice", authorUsername: "alice", authorAvatarUrl: "",
    authorPrivate: false, text: "Vibe check", emoji: "🎧", likedByUids: [],
    expiresAtMs: Date.now() + 86400000, createdAt: past(), updatedAt: past(),
  };

  // PUBLIC note: everyone can read & self-like
  await assertSucceeds(aliceDb.collection("notes").doc(ALICE).set({ ...base, audience: "PUBLIC", closeFriendUids: [] }));
  await assertSucceeds(daveDb.collection("notes").doc(ALICE).get());
  await assertSucceeds(daveDb.collection("notes").doc(ALICE).update({ likedByUids: [DAVE], updatedAt: past() }));

  // FOLLOWERS note: Bob & Carol read/like; Dave denied read & like
  await assertSucceeds(aliceDb.collection("notes").doc(ALICE).set({ ...base, audience: "FOLLOWERS", closeFriendUids: [] }));
  await assertSucceeds(bobDb.collection("notes").doc(ALICE).get());
  await assertSucceeds(carolDb.collection("notes").doc(ALICE).get());
  await assertFails(daveDb.collection("notes").doc(ALICE).get());
  await assertFails(daveDb.collection("notes").doc(ALICE).update({ likedByUids: [DAVE], updatedAt: past() }));

  // CLOSE_FRIENDS note: Alice & Bob read/like; Carol & Dave denied read & like
  await assertSucceeds(aliceDb.collection("notes").doc(ALICE).set({ ...base, audience: "CLOSE_FRIENDS", closeFriendUids: [BOB] }));
  await assertSucceeds(bobDb.collection("notes").doc(ALICE).get());
  await assertSucceeds(bobDb.collection("notes").doc(ALICE).update({ likedByUids: [BOB], updatedAt: past() }));
  await assertFails(carolDb.collection("notes").doc(ALICE).get());
  await assertFails(carolDb.collection("notes").doc(ALICE).update({ likedByUids: [CAROL], updatedAt: past() }));
  await assertFails(daveDb.collection("notes").doc(ALICE).get());
  await assertFails(aliceDb.collection("notes").doc(ALICE).set({ ...base, audience: "CLOSE_FRIENDS", closeFriendUids: [CAROL] }));

  // Expired note: owner reads, non-owner denied
  await assertSucceeds(aliceDb.collection("notes").doc(ALICE).set({
    ...base, audience: "PUBLIC", closeFriendUids: [], expiresAtMs: Date.now() - 5000,
  }));
  await assertSucceeds(aliceDb.collection("notes").doc(ALICE).get());
  await assertFails(bobDb.collection("notes").doc(ALICE).get());
  await assertFails(daveDb.collection("notes").doc(ALICE).get());
});

test("Phase 2.1: Private account enforcement & full follow-request workflow", async () => {
  const aliceDb = testEnv.authenticatedContext(ALICE).firestore(); // private account
  const bobDb = testEnv.authenticatedContext(BOB).firestore();     // requester -> accepted
  const carolDb = testEnv.authenticatedContext(CAROL).firestore(); // unapproved / declined

  await testEnv.withSecurityRulesDisabled(async (ctx) => {
    const adminDb = ctx.firestore();
    await adminDb.collection("public_profiles").doc(ALICE).set({
      userId: ALICE, displayName: "Alice Private", username: "alicepriv",
      privateAccount: true, followersCount: 0, followingCount: 0, postsCount: 1,
      showMusicActivity: true, createdAt: past(20000), updatedAt: past(20000),
    });
    await adminDb.collection("public_profiles").doc(BOB).set({
      userId: BOB, displayName: "Bob", username: "bob",
      privateAccount: false, followersCount: 0, followingCount: 0, postsCount: 0,
      showMusicActivity: true, createdAt: past(20000), updatedAt: past(20000),
    });
    await adminDb.collection("posts").doc("priv_post").set({
      authorId: ALICE, authorName: "Alice", authorUsername: "alicepriv", authorPrivate: true,
      mediaUrl: "https://example.com/p.jpg", mediaType: "PHOTO", caption: "Secret post",
      likesCount: 0, commentsCount: 0, createdAt: past(10000), updatedAt: past(10000),
    });
    await adminDb.collection("reels").doc("priv_reel").set({
      authorId: ALICE, authorName: "Alice", authorUsername: "alicepriv", authorPrivate: true,
      mediaUrl: "https://example.com/r.mp4", mediaType: "VIDEO", caption: "Secret reel",
      likesCount: 0, commentsCount: 0, savesCount: 0, createdAt: past(10000), updatedAt: past(10000),
    });
    await adminDb.collection("stories").doc("priv_story").set({
      authorId: ALICE, authorName: "Alice", authorPrivate: true,
      mediaUrl: "https://example.com/s.jpg", mediaType: "PHOTO", audience: "PUBLIC",
      closeFriendUids: [], caption: "Private acct story", viewersCount: 0,
      expiresAtMs: Date.now() + 86400000, createdAt: past(10000),
    });
    await adminDb.collection("highlights").doc("priv_hl").set({
      ownerId: ALICE, ownerPrivate: true, title: "Private HL",
      coverUrl: "https://example.com/hl.jpg", storyMediaUrls: ["https://example.com/hl.jpg"],
      storyCaptions: [], createdAt: past(10000), updatedAt: past(10000),
    });
  });

  // Unapproved users CANNOT read private posts, reels, stories, highlights, or bypass follow
  await assertFails(bobDb.collection("posts").doc("priv_post").get());
  await assertFails(bobDb.collection("reels").doc("priv_reel").get());
  await assertFails(bobDb.collection("stories").doc("priv_story").get());
  await assertFails(bobDb.collection("highlights").doc("priv_hl").get());
  await assertFails(bobDb.collection("posts").doc("priv_post").collection("comments").get());
  await assertFails(bobDb.collection("posts").doc("priv_post").update({ likesCount: 1, updatedAt: past() }));
  await assertFails(bobDb.collection("follows").doc(`${BOB}_${ALICE}`).set({
    followerId: BOB, targetId: ALICE, targetPrivate: true, createdAt: past(),
  }));
  await assertFails(bobDb.collection("follows").doc(`${BOB}_${ALICE}`).set({
    followerId: BOB, targetId: ALICE, targetPrivate: false, createdAt: past(),
  }));

  // Bob creates a follow request; duplicate blocked; Carol cannot accept/read Bob's request
  await assertSucceeds(bobDb.collection("follow_requests").doc(`${BOB}_${ALICE}`).set({
    requesterId: BOB, targetId: ALICE, requesterName: "Bob", requesterUsername: "bob",
    status: "PENDING", createdAt: past(), updatedAt: past(),
  }));
  await assertFails(bobDb.collection("follow_requests").doc(`${BOB}_${ALICE}`).set({
    requesterId: BOB, targetId: ALICE, requesterName: "Bob", requesterUsername: "bob",
    status: "PENDING", createdAt: past(), updatedAt: past(),
  }));
  await assertFails(bobDb.collection("follow_requests").doc(`${BOB}_${ALICE}`).update({
    status: "ACCEPTED", updatedAt: past(),
  }));
  await assertFails(carolDb.collection("follow_requests").doc(`${BOB}_${ALICE}`).get());
  await assertFails(carolDb.collection("follow_requests").doc(`${BOB}_${ALICE}`).update({
    status: "ACCEPTED", updatedAt: past(),
  }));

  // Alice accepts Bob's request using a batch (creates follows edge while request is still PENDING, then sets ACCEPTED)
  const batch = aliceDb.batch();
  batch.set(aliceDb.collection("follows").doc(`${BOB}_${ALICE}`), {
    followerId: BOB, targetId: ALICE, targetPrivate: true, createdAt: past(),
  });
  batch.update(aliceDb.collection("follow_requests").doc(`${BOB}_${ALICE}`), {
    status: "ACCEPTED", updatedAt: past(),
  });
  await assertSucceeds(batch.commit());

  // Now Bob (approved follower) CAN read private post, reel, story, highlight; Carol still DENIED
  await assertSucceeds(bobDb.collection("posts").doc("priv_post").get());
  await assertSucceeds(bobDb.collection("reels").doc("priv_reel").get());
  await assertSucceeds(bobDb.collection("stories").doc("priv_story").get());
  await assertSucceeds(bobDb.collection("highlights").doc("priv_hl").get());
  await assertFails(carolDb.collection("posts").doc("priv_post").get());
  await assertFails(carolDb.collection("reels").doc("priv_reel").get());
  await assertFails(carolDb.collection("stories").doc("priv_story").get());
  await assertFails(carolDb.collection("highlights").doc("priv_hl").get());

  // Carol requests -> Alice declines -> Carol remains locked out
  await assertSucceeds(carolDb.collection("follow_requests").doc(`${CAROL}_${ALICE}`).set({
    requesterId: CAROL, targetId: ALICE, requesterName: "Carol", requesterUsername: "carol",
    status: "PENDING", createdAt: past(), updatedAt: past(),
  }));
  await assertSucceeds(aliceDb.collection("follow_requests").doc(`${CAROL}_${ALICE}`).update({
    status: "DECLINED", updatedAt: past(),
  }));
  await assertFails(carolDb.collection("posts").doc("priv_post").get());

  // Alice (target) can remove Bob as follower -> Bob immediately loses access
  await assertSucceeds(aliceDb.collection("follows").doc(`${BOB}_${ALICE}`).delete());
  await assertFails(bobDb.collection("posts").doc("priv_post").get());
  await assertFails(bobDb.collection("reels").doc("priv_reel").get());
});

test("Phase 2.1: Conversation security (group admin, self-leave, message request recipient-only, DECLINED block, self typing/read)", async () => {
  const DAVE = "dave_uid_004";
  const aliceDb = testEnv.authenticatedContext(ALICE).firestore(); // group admin
  const bobDb = testEnv.authenticatedContext(BOB).firestore();     // ordinary member / DM recipient
  const carolDb = testEnv.authenticatedContext(CAROL).firestore(); // ordinary member
  const daveDb = testEnv.authenticatedContext(DAVE).firestore();   // outsider

  // Group chat requires creator in adminUids
  await assertFails(aliceDb.collection("conversations").doc("grp_bad").set({
    memberUids: [ALICE, BOB, CAROL], groupChat: true, groupName: "No Admin",
    adminUids: [], lastMessage: "Hi", lastMessageSenderId: ALICE,
    createdAt: past(), updatedAt: past(),
  }));
  await assertSucceeds(aliceDb.collection("conversations").doc("grp_1").set({
    memberUids: [ALICE, BOB, CAROL], groupChat: true, groupName: "Studio Crew",
    adminUids: [ALICE], typingUids: [], lastReadBy: {},
    lastMessage: "Welcome", lastMessageSenderId: ALICE,
    createdAt: past(10000), updatedAt: past(10000),
  }));

  // Ordinary member (Bob) CANNOT rename group, kick Carol, promote self, or delete group
  await assertFails(bobDb.collection("conversations").doc("grp_1").update({
    groupName: "Hacked Name", updatedAt: past(),
  }));
  await assertFails(bobDb.collection("conversations").doc("grp_1").update({
    memberUids: [ALICE, BOB], updatedAt: past(),
  }));
  await assertFails(bobDb.collection("conversations").doc("grp_1").update({
    adminUids: [ALICE, BOB], updatedAt: past(),
  }));
  await assertFails(bobDb.collection("conversations").doc("grp_1").delete());

  // Ordinary member cannot forge Alice's typing or read receipt
  await assertFails(bobDb.collection("conversations").doc("grp_1").update({
    typingUids: [ALICE], updatedAt: past(),
  }));
  await assertFails(bobDb.collection("conversations").doc("grp_1").update({
    lastReadBy: { [ALICE]: Date.now() }, updatedAt: past(),
  }));

  // Self typing/read receipt succeeds
  await assertSucceeds(bobDb.collection("conversations").doc("grp_1").update({
    typingUids: [BOB], lastReadBy: { [BOB]: Date.now() }, updatedAt: past(),
  }));

  // Group admin (Alice) CAN rename group & add Dave
  await assertSucceeds(aliceDb.collection("conversations").doc("grp_1").update({
    groupName: "Studio Crew VIP", memberUids: [ALICE, BOB, CAROL, DAVE], updatedAt: past(),
  }));

  // Ordinary member (Carol) CAN voluntarily self-leave (group keeps >= 2 members)
  await assertSucceeds(carolDb.collection("conversations").doc("grp_1").update({
    memberUids: [ALICE, BOB, DAVE], adminUids: [ALICE], updatedAt: past(),
  }));
  // Carol loses read access after leaving
  await assertFails(carolDb.collection("conversations").doc("grp_1").get());

  // Message request: ONLY intended recipient (Bob) can accept/decline; sender (Alice) cannot
  await assertSucceeds(aliceDb.collection("conversations").doc("dm_req").set({
    memberUids: [ALICE, BOB], groupChat: false,
    isRequest: true, requestStatus: "PENDING", requestRecipientIds: [BOB],
    typingUids: [], lastReadBy: {}, lastMessage: "Hey Bob!", lastMessageSenderId: ALICE,
    createdAt: past(5000), updatedAt: past(5000),
  }));
  await assertFails(aliceDb.collection("conversations").doc("dm_req").update({
    isRequest: false, requestStatus: "ACCEPTED", requestRecipientIds: [], updatedAt: past(),
  }));
  await assertSucceeds(bobDb.collection("conversations").doc("dm_req").update({
    isRequest: false, requestStatus: "DECLINED", requestRecipientIds: [], updatedAt: past(),
  }));
  // Messages and preview updates blocked on DECLINED thread
  await assertFails(aliceDb.collection("conversations").doc("dm_req").collection("messages").doc("m_blk").set({
    memberUids: [ALICE, BOB], senderId: ALICE, senderName: "Alice",
    text: "Still messaging?", messageType: "TEXT", createdAt: past(),
  }));
  await assertFails(aliceDb.collection("conversations").doc("dm_req").update({
    lastMessage: "Bypass", lastMessageSenderId: ALICE, updatedAt: past(),
  }));
});

test("Phase 2.3: verified badge is admin-only; pinnedPostIds max-3 & owner-only; creatorCategory owner-editable", async () => {
  const ADMIN = "admin_verify_uid";
  await testEnv.withSecurityRulesDisabled(async (ctx) => {
    const adminDb = ctx.firestore();
    await adminDb.collection("admin_roles").doc(ADMIN).set({
      userId: ADMIN, role: "ADMIN", permissions: ["manage_users"],
      status: "ACTIVE", protectedOwner: false,
    });
    await adminDb.collection("public_profiles").doc(ALICE).set({
      userId: ALICE, displayName: "Alice", username: "alice",
      followersCount: 0, followingCount: 0, postsCount: 0,
      showMusicActivity: true, verified: false, pinnedPostIds: [],
      createdAt: past(10000), updatedAt: past(10000),
    });
  });

  const aliceDb = testEnv.authenticatedContext(ALICE).firestore();
  const bobDb = testEnv.authenticatedContext(BOB).firestore();
  const adminDb = testEnv.authenticatedContext(ADMIN).firestore();

  // Ordinary user CANNOT grant themselves verified badge
  await assertFails(aliceDb.collection("public_profiles").doc(ALICE).update({
    verified: true, updatedAt: past(),
  }));
  // Admin with manage_users CAN verify
  await assertSucceeds(adminDb.collection("public_profiles").doc(ALICE).update({
    verified: true, updatedAt: past(),
  }));
  // Owner CAN pin up to 3 posts and set creatorCategory
  await assertSucceeds(aliceDb.collection("public_profiles").doc(ALICE).update({
    pinnedPostIds: ["p1", "p2", "p3"], creatorCategory: "Music Producer", updatedAt: past(),
  }));
  // > 3 pinned posts rejected
  await assertFails(aliceDb.collection("public_profiles").doc(ALICE).update({
    pinnedPostIds: ["p1", "p2", "p3", "p4"], updatedAt: past(),
  }));
  // Bob CANNOT pin Alice's posts
  await assertFails(bobDb.collection("public_profiles").doc(ALICE).update({
    pinnedPostIds: ["p9"], updatedAt: past(),
  }));
});

test("Phase 2.3: Reel viewsCount is server-authoritative; views/{uid} is create-once & non-enumerable; private access blocked", async () => {
  await testEnv.withSecurityRulesDisabled(async (ctx) => {
    const adminDb = ctx.firestore();
    await adminDb.collection("public_profiles").doc(ALICE).set({
      userId: ALICE, displayName: "Alice", username: "alice",
      privateAccount: true, followersCount: 0, followingCount: 0, postsCount: 0,
      showMusicActivity: true, createdAt: past(20000), updatedAt: past(20000),
    });
    await adminDb.collection("reels").doc("pub_reel").set({
      authorId: BOB, authorName: "Bob", authorUsername: "bob", authorPrivate: false,
      mediaUrl: "https://example.com/r1.mp4", mediaType: "VIDEO", caption: "Hi",
      likesCount: 0, commentsCount: 0, viewsCount: 0,
      createdAt: past(10000), updatedAt: past(10000),
    });
    await adminDb.collection("reels").doc("priv_reel_v").set({
      authorId: ALICE, authorName: "Alice", authorUsername: "alice", authorPrivate: true,
      mediaUrl: "https://example.com/r2.mp4", mediaType: "VIDEO", caption: "Priv",
      likesCount: 0, commentsCount: 0, viewsCount: 0,
      createdAt: past(10000), updatedAt: past(10000),
    });
  });

  const bobDb = testEnv.authenticatedContext(BOB).firestore();
  const carolDb = testEnv.authenticatedContext(CAROL).firestore();

  // Direct client write to viewsCount is FORBIDDEN
  await assertFails(carolDb.collection("reels").doc("pub_reel").update({
    viewsCount: 1, updatedAt: past(),
  }));
  // Create-once view marker succeeds for authorized viewer
  await assertSucceeds(carolDb.collection("reels").doc("pub_reel").collection("views").doc(CAROL).set({
    userId: CAROL, viewedAt: past(),
  }));
  // Updating, deleting, or listing views is FORBIDDEN
  await assertFails(carolDb.collection("reels").doc("pub_reel").collection("views").doc(CAROL).update({
    viewedAt: past(),
  }));
  await assertFails(carolDb.collection("reels").doc("pub_reel").collection("views").doc(CAROL).delete());
  await assertFails(bobDb.collection("reels").doc("pub_reel").collection("views").get());
  // Unauthorized viewer cannot record a view on Alice's private Reel
  await assertFails(carolDb.collection("reels").doc("priv_reel_v").collection("views").doc(CAROL).set({
    userId: CAROL, viewedAt: past(),
  }));
});

test("Phase 2.3: Comment likes, threaded replies, moderation, and counter_events lockdown", async () => {
  await testEnv.withSecurityRulesDisabled(async (ctx) => {
    const adminDb = ctx.firestore();
    await adminDb.collection("posts").doc("p_thread").set({
      authorId: ALICE, authorName: "Alice", authorUsername: "alice", authorPrivate: false,
      mediaUrl: "https://example.com/pt.jpg", mediaType: "PHOTO", caption: "Thread",
      likesCount: 0, commentsCount: 1, createdAt: past(20000), updatedAt: past(20000),
    });
    await adminDb.collection("posts").doc("p_thread").collection("comments").doc("c_root").set({
      authorId: BOB, authorName: "Bob", text: "Root comment", hidden: false, likesCount: 0,
      createdAt: past(10000),
    });
  });

  const aliceDb = testEnv.authenticatedContext(ALICE).firestore();
  const bobDb = testEnv.authenticatedContext(BOB).firestore();
  const carolDb = testEnv.authenticatedContext(CAROL).firestore();

  // Carol cannot spoof initial likesCount on a new reply
  await assertFails(carolDb.collection("posts").doc("p_thread").collection("comments").doc("c_bad").set({
    authorId: CAROL, authorName: "Carol", text: "Hack", parentCommentId: "c_root",
    hidden: false, likesCount: 99, createdAt: past(),
  }));
  // Carol CAN create a valid reply
  await assertSucceeds(carolDb.collection("posts").doc("p_thread").collection("comments").doc("c_rep").set({
    authorId: CAROL, authorName: "Carol", text: "Nice!", parentCommentId: "c_root",
    replyToAuthorName: "Bob", hidden: false, likesCount: 0, createdAt: past(),
  }));
  // Carol can like root comment & increment likesCount by +1
  await assertSucceeds(carolDb.collection("posts").doc("p_thread").collection("comments").doc("c_root").collection("likes").doc(CAROL).set({
    userId: CAROL, createdAt: past(),
  }));
  await assertSucceeds(carolDb.collection("posts").doc("p_thread").collection("comments").doc("c_root").update({
    likesCount: 1,
  }));
  // Arbitrary jump (+10) rejected
  await assertFails(carolDb.collection("posts").doc("p_thread").collection("comments").doc("c_root").update({
    likesCount: 11,
  }));
  // Carol CANNOT hide or delete Bob's comment; post owner Alice CAN hide it
  await assertFails(carolDb.collection("posts").doc("p_thread").collection("comments").doc("c_root").update({ hidden: true }));
  await assertFails(carolDb.collection("posts").doc("p_thread").collection("comments").doc("c_root").delete());
  await assertSucceeds(aliceDb.collection("posts").doc("p_thread").collection("comments").doc("c_root").update({ hidden: true }));
  // Author Bob CAN delete his own comment
  await assertSucceeds(bobDb.collection("posts").doc("p_thread").collection("comments").doc("c_root").delete());
  // Clients CANNOT read or write server-only counter_events
  await assertFails(aliceDb.collection("counter_events").doc("evt_1").set({ delta: 1 }));
  await assertFails(aliceDb.collection("counter_events").doc("evt_1").get());
});

test("Phase 2.3: Forwarded DM requires conversation membership and preserves valid schema", async () => {
  await testEnv.withSecurityRulesDisabled(async (ctx) => {
    await ctx.firestore().collection("conversations").doc("conv_fwd").set({
      memberUids: [ALICE, BOB], groupChat: false, requestStatus: "ACCEPTED",
      lastMessage: "Hi", lastMessageSenderId: ALICE,
      createdAt: past(10000), updatedAt: past(10000),
    });
  });

  const aliceDb = testEnv.authenticatedContext(ALICE).firestore();
  const carolDb = testEnv.authenticatedContext(CAROL).firestore();

  await assertSucceeds(aliceDb.collection("conversations").doc("conv_fwd").collection("messages").doc("m_fwd").set({
    memberUids: [ALICE, BOB], senderId: ALICE, senderName: "Alice",
    text: "Check this track", messageType: "TEXT",
    forwarded: true, forwardedFromName: "Bob", createdAt: past(),
  }));
  // Non-member Carol CANNOT forward into Alice & Bob's conversation
  await assertFails(carolDb.collection("conversations").doc("conv_fwd").collection("messages").doc("m_bad").set({
    memberUids: [ALICE, BOB], senderId: CAROL, senderName: "Carol",
    text: "Intrude", messageType: "TEXT",
    forwarded: true, forwardedFromName: "Alice", createdAt: past(),
  }));
});

test("Phase 2.4: Story archive, expired lockdown, highlights reorder, and sticker privacy", async () => {
  await testEnv.withSecurityRulesDisabled(async (ctx) => {
    const adminDb = ctx.firestore();
    await adminDb.collection("stories").doc("st_active").set({
      authorId: ALICE, authorName: "Alice", authorPrivate: false,
      mediaUrl: "https://example.com/st.jpg", mediaType: "PHOTO", audience: "PUBLIC",
      closeFriendUids: [], caption: "Poll story", viewersCount: 0, archived: false, restoredAtMs: 0,
      stickerConfigs: [{ id: "stk1", type: "POLL", prompt: "Beat?", options: ["A", "B"] }],
      expiresAtMs: Date.now() + 3600_000, createdAt: past(10000),
    });
    await adminDb.collection("stories").doc("st_expired").set({
      authorId: ALICE, authorName: "Alice", authorPrivate: false,
      mediaUrl: "https://example.com/st2.jpg", mediaType: "PHOTO", audience: "PUBLIC",
      closeFriendUids: [], caption: "Old story", viewersCount: 0, archived: true, restoredAtMs: 0,
      expiresAtMs: Date.now() - 3600_000, createdAt: past(90_000_000),
    });
  });

  const aliceDb = testEnv.authenticatedContext(ALICE).firestore();
  const bobDb = testEnv.authenticatedContext(BOB).firestore();
  const carolDb = testEnv.authenticatedContext(CAROL).firestore();

  // Owner can archive & read expired own story; Bob cannot read expired story
  await assertSucceeds(aliceDb.collection("stories").doc("st_active").update({ archived: true }));
  await assertSucceeds(aliceDb.collection("stories").doc("st_expired").get());
  await assertFails(bobDb.collection("stories").doc("st_expired").get());

  // Sticker responses: non-owner creates once on active story; owner CANNOT vote; expired story blocks votes
  await assertFails(aliceDb.collection("stories").doc("st_active").collection("sticker_responses").doc(`stk1_${ALICE}`).set({
    stickerId: "stk1", stickerType: "POLL", userId: ALICE, selectedOptionIndex: 0, createdAt: past(),
  }));
  await assertFails(bobDb.collection("stories").doc("st_expired").collection("sticker_responses").doc(`stk1_${BOB}`).set({
    stickerId: "stk1", stickerType: "POLL", userId: BOB, selectedOptionIndex: 0, createdAt: past(),
  }));
  await assertSucceeds(bobDb.collection("stories").doc("st_active").collection("sticker_responses").doc(`stk1_${BOB}`).set({
    stickerId: "stk1", stickerType: "POLL", userId: BOB, selectedOptionIndex: 1, createdAt: past(),
  }));
  // Duplicate vote / update / cross-user read blocked
  await assertFails(bobDb.collection("stories").doc("st_active").collection("sticker_responses").doc(`stk1_${BOB}`).update({
    selectedOptionIndex: 0,
  }));
  await assertFails(carolDb.collection("stories").doc("st_active").collection("sticker_responses").doc(`stk1_${BOB}`).get());
  await assertFails(bobDb.collection("stories").doc("st_active").collection("sticker_responses").get());
  // Story owner CAN list responses & Bob CAN read own response
  await assertSucceeds(aliceDb.collection("stories").doc("st_active").collection("sticker_responses").get());
  await assertSucceeds(bobDb.collection("stories").doc("st_active").collection("sticker_responses").doc(`stk1_${BOB}`).get());
  // Sticker stats are server-write-only
  await assertFails(bobDb.collection("stories").doc("st_active").collection("sticker_stats").doc("stk1").set({ totalResponses: 99 }));

  // Highlight supports storyIds & sortOrder
  await assertSucceeds(aliceDb.collection("highlights").doc("hl_p24").set({
    ownerId: ALICE, ownerPrivate: false, title: "Best Hits", coverUrl: "https://example.com/c.jpg",
    storyMediaUrls: ["https://example.com/st.jpg"], storyCaptions: ["One"], storyIds: ["st_active"],
    sortOrder: 0, createdAt: past(5000), updatedAt: past(5000),
  }));
  await assertSucceeds(aliceDb.collection("highlights").doc("hl_p24").update({ sortOrder: 2, title: "Renamed" }));
  await assertFails(bobDb.collection("highlights").doc("hl_p24").update({ sortOrder: 0 }));
});

test("Phase 2.4: Drafts, scheduled posts anti-forge, and read-only creator insights snapshots", async () => {
  const aliceDb = testEnv.authenticatedContext(ALICE).firestore();
  const bobDb = testEnv.authenticatedContext(BOB).firestore();

  // Drafts are strictly owner-only
  await assertSucceeds(aliceDb.collection("users").doc(ALICE).collection("drafts").doc("dr_1").set({
    ownerId: ALICE, mode: "POST", caption: "WIP", mediaUrls: [], storagePaths: [], updatedAt: past(),
  }));
  await assertFails(bobDb.collection("users").doc(ALICE).collection("drafts").doc("dr_1").get());
  await assertFails(bobDb.collection("users").doc(ALICE).collection("drafts").get());

  // Scheduled posts: must be future SCHEDULED, cannot forge PUBLISHED
  await assertFails(aliceDb.collection("users").doc(ALICE).collection("scheduled_posts").doc("sc_past").set({
    ownerId: ALICE, status: "SCHEDULED", scheduledForMs: Date.now() - 60_000,
    caption: "Past", mediaUrls: ["https://example.com/a.jpg"], storagePaths: [],
    createdAt: past(), updatedAt: past(),
  }));
  await assertFails(aliceDb.collection("users").doc(ALICE).collection("scheduled_posts").doc("sc_fake").set({
    ownerId: ALICE, status: "PUBLISHED", scheduledForMs: Date.now() + 3600_000,
    publishedPostId: "fake", caption: "Fake", mediaUrls: ["https://example.com/a.jpg"], storagePaths: [],
    createdAt: past(), updatedAt: past(),
  }));
  await assertSucceeds(aliceDb.collection("users").doc(ALICE).collection("scheduled_posts").doc("sc_ok").set({
    ownerId: ALICE, status: "SCHEDULED", scheduledForMs: Date.now() + 3600_000,
    publishedPostId: "", caption: "Later", mediaUrls: ["https://example.com/a.jpg"], storagePaths: [],
    createdAt: past(), updatedAt: past(),
  }));
  await assertFails(aliceDb.collection("users").doc(ALICE).collection("scheduled_posts").doc("sc_ok").update({
    status: "PUBLISHED", updatedAt: past(),
  }));
  await assertSucceeds(aliceDb.collection("users").doc(ALICE).collection("scheduled_posts").doc("sc_ok").update({
    status: "CANCELLED", updatedAt: past(),
  }));
  await assertFails(bobDb.collection("users").doc(ALICE).collection("scheduled_posts").get());

  // Insight snapshots: server-written only, owner-readable
  await assertFails(aliceDb.collection("users").doc(ALICE).collection("insight_snapshots").doc("2026-12-25").set({
    followersCount: 99999,
  }));
  await testEnv.withSecurityRulesDisabled(async (ctx) => {
    await ctx.firestore().collection("users").doc(ALICE).collection("insight_snapshots").doc("2026-12-25").set({
      dateId: "2026-12-25", followersCount: 42, postsCount: 5,
    });
  });
  await assertSucceeds(aliceDb.collection("users").doc(ALICE).collection("insight_snapshots").doc("2026-12-25").get());
  await assertFails(bobDb.collection("users").doc(ALICE).collection("insight_snapshots").doc("2026-12-25").get());
});

test("Phase 2.4: Broadcast channels enforce owner/mod publishing, private read, and soft-delete write lock", async () => {
  const aliceDb = testEnv.authenticatedContext(ALICE).firestore();
  const bobDb = testEnv.authenticatedContext(BOB).firestore();
  const carolDb = testEnv.authenticatedContext(CAROL).firestore();

  // Create public channel
  await assertSucceeds(aliceDb.collection("broadcast_channels").doc("ch_pub").set({
    ownerId: ALICE, name: "Night Sessions", description: "Drops", avatarUrl: "",
    publicChannel: true, moderatorUids: [BOB], memberCount: 1, deleted: false,
    createdAt: past(5000), updatedAt: past(5000),
  }));
  // Create private channel
  await assertSucceeds(aliceDb.collection("broadcast_channels").doc("ch_priv").set({
    ownerId: ALICE, name: "VIP Vault", description: "Private", avatarUrl: "",
    publicChannel: false, moderatorUids: [], memberCount: 1, deleted: false,
    createdAt: past(5000), updatedAt: past(5000),
  }));

  // Bob (moderator) can publish to ch_pub; Carol (outsider) CANNOT publish
  await assertSucceeds(aliceDb.collection("broadcast_channels").doc("ch_pub").collection("messages").doc("cm_1").set({
    senderId: ALICE, text: "Welcome!", messageType: "TEXT", createdAt: past(),
  }));
  await assertSucceeds(bobDb.collection("broadcast_channels").doc("ch_pub").collection("messages").doc("cm_2").set({
    senderId: BOB, text: "Mod note", messageType: "TEXT", createdAt: past(),
  }));
  await assertFails(carolDb.collection("broadcast_channels").doc("ch_pub").collection("messages").doc("cm_bad").set({
    senderId: CAROL, text: "Hijack", messageType: "TEXT", createdAt: past(),
  }));
  // Carol cannot join or read private channel
  await assertFails(carolDb.collection("broadcast_channels").doc("ch_priv").get());
  await assertFails(carolDb.collection("broadcast_channels").doc("ch_priv").collection("members").doc(CAROL).set({
    userId: CAROL, role: "MEMBER", joinedAt: past(),
  }));
  // Carol CAN join public channel and react
  await assertSucceeds(carolDb.collection("broadcast_channels").doc("ch_pub").collection("members").doc(CAROL).set({
    userId: CAROL, role: "MEMBER", joinedAt: past(),
  }));
  await assertSucceeds(carolDb.collection("broadcast_channels").doc("ch_pub").collection("messages").doc("cm_1").update({
    reactions: { [CAROL]: "🔥" },
  }));
  // Soft delete blocks all subsequent messages and metadata edits
  await assertSucceeds(aliceDb.collection("broadcast_channels").doc("ch_pub").update({
    deleted: true, updatedAt: past(),
  }));
  await assertFails(aliceDb.collection("broadcast_channels").doc("ch_pub").collection("messages").doc("cm_after").set({
    senderId: ALICE, text: "After delete", messageType: "TEXT", createdAt: past(),
  }));
  await assertFails(aliceDb.collection("broadcast_channels").doc("ch_pub").update({
    name: "Resurrected", updatedAt: past(),
  }));
  await assertFails(aliceDb.collection("broadcast_channels").doc("ch_pub").delete());
});

test("Phase 3.1: Calls, participants, terminal states, and call_events are strictly server-controlled", async () => {
  const aliceDb = testEnv.authenticatedContext(ALICE).firestore();
  const bobDb = testEnv.authenticatedContext(BOB).firestore();
  const carolDb = testEnv.authenticatedContext(CAROL).firestore();
  const unauthDb = testEnv.unauthenticatedContext().firestore();

  const activeCallData = {
    conversationId: "conv_call_1",
    callType: "VIDEO",
    mode: "DIRECT",
    initiatorId: ALICE,
    memberUids: [ALICE, BOB],
    invitedUids: [BOB],
    activeParticipantIds: [ALICE],
    state: "RINGING",
    endReason: "",
    roomName: "opaque_room_uuid_1",
    ringExpiresAtMs: Date.now() + 45000,
    startedAtMs: Date.now(),
    connectedAtMs: 0,
    endedAtMs: 0,
    durationSec: 0,
    createdAt: past(1000),
    updatedAt: past(1000),
  };

  const endedCallData = {
    ...activeCallData,
    activeParticipantIds: [],
    state: "ENDED",
    endReason: "COMPLETED",
    endedAtMs: Date.now(),
    durationSec: 42,
  };

  await testEnv.withSecurityRulesDisabled(async (ctx) => {
    const adminDb = ctx.firestore();
    await adminDb.collection("calls").doc("call_active").set(activeCallData);
    await adminDb.collection("calls").doc("call_active").collection("participants").doc(ALICE).set({
      callId: "call_active", userId: ALICE, role: "HOST", status: "JOINED",
      muted: false, videoEnabled: true, updatedAt: past(1000),
    });
    await adminDb.collection("calls").doc("call_active").collection("participants").doc(BOB).set({
      callId: "call_active", userId: BOB, role: "PARTICIPANT", status: "RINGING",
      muted: false, videoEnabled: false, updatedAt: past(1000),
    });
    await adminDb.collection("calls").doc("call_ended").set(endedCallData);
    await adminDb.collection("users").doc(ALICE).collection("call_events").doc("call_ended").set({
      callId: "call_ended", conversationId: "conv_call_1", ownerId: ALICE,
      peerId: BOB, peerName: "Bob", callType: "VIDEO", mode: "DIRECT",
      outgoing: true, finalState: "ENDED", endReason: "COMPLETED", durationSec: 42,
      eventAtMs: Date.now(), createdAt: past(1000),
    });
  });

  // 1. Unauthenticated blocked
  await assertFails(unauthDb.collection("calls").doc("call_active").get());
  await assertFails(unauthDb.collection("calls").doc("call_active").collection("participants").doc(ALICE).get());
  await assertFails(unauthDb.collection("users").doc(ALICE).collection("call_events").doc("call_ended").get());

  // 2. Authorized members can read call & participants via get and scoped list; Carol (outsider) denied
  await assertSucceeds(aliceDb.collection("calls").doc("call_active").get());
  await assertSucceeds(bobDb.collection("calls").doc("call_active").get());
  await assertSucceeds(bobDb.collection("calls").doc("call_active").collection("participants").get());
  await assertSucceeds(aliceDb.collection("calls").where("memberUids", "array-contains", ALICE).get());
  await assertFails(carolDb.collection("calls").doc("call_active").get());
  await assertFails(carolDb.collection("calls").doc("call_active").collection("participants").doc(ALICE).get());
  await assertFails(carolDb.collection("calls").doc("call_active").collection("participants").get());
  // Unfiltered list denied even for authenticated users
  await assertFails(aliceDb.collection("calls").get());

  // 3. Direct client create / update / delete blocked (even for initiator/host)
  await assertFails(aliceDb.collection("calls").doc("call_forged").set(activeCallData));
  await assertFails(aliceDb.collection("calls").doc("call_active").update({ state: "ACTIVE" }));
  await assertFails(bobDb.collection("calls").doc("call_active").update({ memberUids: [ALICE, BOB, CAROL] }));
  await assertFails(aliceDb.collection("calls").doc("call_active").delete());

  // 4. Participant role escalation & status spoofing blocked
  await assertFails(bobDb.collection("calls").doc("call_active").collection("participants").doc(BOB).update({
    role: "HOST", status: "JOINED",
  }));
  await assertFails(carolDb.collection("calls").doc("call_active").collection("participants").doc(CAROL).set({
    callId: "call_active", userId: CAROL, role: "HOST", status: "JOINED",
  }));
  await assertFails(aliceDb.collection("calls").doc("call_active").collection("participants").doc(BOB).delete());

  // 5. Terminal call state immutability: initiator cannot resurrect ENDED call
  await assertFails(aliceDb.collection("calls").doc("call_ended").update({ state: "ACTIVE", endReason: "" }));
  await assertFails(aliceDb.collection("calls").doc("call_ended").delete());

  // 6. Owner-only call_events history: Alice reads own; Bob & Carol denied; client writes denied
  await assertSucceeds(aliceDb.collection("users").doc(ALICE).collection("call_events").doc("call_ended").get());
  await assertSucceeds(aliceDb.collection("users").doc(ALICE).collection("call_events").get());
  await assertFails(bobDb.collection("users").doc(ALICE).collection("call_events").doc("call_ended").get());
  await assertFails(carolDb.collection("users").doc(ALICE).collection("call_events").get());
  await assertFails(aliceDb.collection("users").doc(ALICE).collection("call_events").doc("call_fake").set({
    callId: "call_fake", ownerId: ALICE, finalState: "ENDED",
  }));
  await assertFails(aliceDb.collection("users").doc(ALICE).collection("call_events").doc("call_ended").delete());
});

test("Phase 3.2: call_locks and call_rate_limits are server-only; notifyCalls validates bool", async () => {
  const aliceDb = testEnv.authenticatedContext(ALICE).firestore();
  const bobDb = testEnv.authenticatedContext(BOB).firestore();

  await testEnv.withSecurityRulesDisabled(async (ctx) => {
    const adminDb = ctx.firestore();
    await adminDb.collection("call_locks").doc("conv_lock_1").set({
      conversationId: "conv_lock_1",
      activeCallId: "call_1",
      state: "RINGING",
      ringExpiresAtMs: Date.now() + 45000,
    });
    await adminDb.collection("call_rate_limits").doc(ALICE).set({
      timestampsMs: [Date.now()],
    });
    await adminDb.collection("users").doc(ALICE).set({
      userId: ALICE,
      privateAccount: false,
      showMusicActivity: true,
      notifyLikes: true,
      notifyComments: true,
      notifyMessages: true,
      notifyCalls: true,
      createdAt: past(1000),
      updatedAt: past(1000),
    });
  });

  // Clients cannot read or write call_locks or call_rate_limits
  await assertFails(aliceDb.collection("call_locks").doc("conv_lock_1").get());
  await assertFails(aliceDb.collection("call_locks").doc("conv_lock_1").delete());
  await assertFails(bobDb.collection("call_locks").doc("conv_lock_2").set({ activeCallId: "x" }));
  await assertFails(aliceDb.collection("call_rate_limits").doc(ALICE).get());
  await assertFails(aliceDb.collection("call_rate_limits").doc(ALICE).set({ timestampsMs: [] }));

  // Owner can toggle notifyCalls as boolean; invalid type rejected
  await assertSucceeds(aliceDb.collection("users").doc(ALICE).update({ notifyCalls: false, updatedAt: past() }));
  await assertFails(aliceDb.collection("users").doc(ALICE).update({ notifyCalls: "off", updatedAt: past() }));
});
