const {
  initializeTestEnvironment,
  assertFails,
  assertSucceeds,
} = require("@firebase/rules-unit-testing");
const rulesTestingPath = require.resolve("@firebase/rules-unit-testing");
const firebaseCompat = require(
  require.resolve("firebase/compat/app", { paths: [rulesTestingPath] })
);
require(require.resolve("firebase/compat/firestore", { paths: [rulesTestingPath] }));
const { test, before, after, beforeEach } = require("node:test");
const fs = require("node:fs");

const serverTs = () => firebaseCompat.firestore.FieldValue.serverTimestamp();

let testEnv;
const PROJECT_ID = process.env.GCP_PROJECT || "demo-no-project";
const ALICE_UID = "alice_uid_101";
const BOB_UID = "bob_uid_202";
const CHARLIE_UID = "charlie_uid_303";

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
  if (testEnv) {
    await testEnv.cleanup();
  }
});

beforeEach(async () => {
  if (testEnv) {
    await testEnv.clearFirestore();
  }
});

test("Unauthenticated requests are denied across all collections", async () => {
  const unauthDb = testEnv.unauthenticatedContext().firestore();
  await assertFails(unauthDb.collection("users").doc(ALICE_UID).get());
  await assertFails(unauthDb.collection("users").doc(ALICE_UID).collection("battles").get());
  await assertFails(unauthDb.collection("presence").where("lobbyVisible", "==", true).get());
  await assertFails(unauthDb.collection("leaderboard").where("rankPoints", ">=", 0).get());
  await assertFails(unauthDb.collection("invites").doc("inv1").get());
  await assertFails(unauthDb.collection("matches").doc("m1").get());
  await assertFails(unauthDb.collection("privateRoomLookup").doc("h").get());
  await assertFails(unauthDb.collection("appConfig").doc("global").get());
});

test("Profile ownership, economy (coins/XP/wins/losses/rank/unlocks/upgrades), battles, leaderboard & server-only collections", async () => {
  const aliceDb = testEnv.authenticatedContext(ALICE_UID).firestore();
  const bobDb = testEnv.authenticatedContext(BOB_UID).firestore();

  await testEnv.withSecurityRulesDisabled(async (ctx) => {
    const adminDb = ctx.firestore();
    await adminDb.collection("users").doc(ALICE_UID).set({
      userId: ALICE_UID,
      displayName: "SavannaKing",
      coins: 300,
      xp: 0,
      level: 1,
      rankPoints: 1000,
      wins: 0,
      losses: 0,
      selectedAnimal: "LION",
      unlockedAnimals: ["LION", "TIGER", "WOLF"],
      animalUpgrades: {},
    });
    await adminDb.collection("users").doc(ALICE_UID).collection("battles").doc("b1").set({
      playerAnimal: "LION",
      opponentName: "Bob",
      opponentAnimal: "TIGER",
      stage: "SAVANNA",
      mode: "ONLINE_RANKED",
      result: "DRAW",
      roundsScore: "1-1",
      coinsEarned: 75,
      xpEarned: 75,
    });
    await adminDb.collection("leaderboard").doc(ALICE_UID).set({
      userId: ALICE_UID,
      displayName: "SavannaKing",
      favoriteAnimal: "LION",
      rankPoints: 1000,
      wins: 0,
      losses: 0,
      level: 1,
    });
    await adminDb.collection("privateRoomLookup").doc("hash123").set({ matchId: "rm1" });
    await adminDb.collection("rateLimits").doc(ALICE_UID).set({ count: 1 });
    await adminDb.collection("pairCooldowns").doc("a_b").set({ count: 1 });
    await adminDb.collection("anticheatFlags").doc("flag1").set({ reason: "TEST" });
    await adminDb.collection("userRestrictions").doc(ALICE_UID).set({ tier: 1 });
  });

  // Positive: Owner reads succeed; signed-in leaderboard read succeeds
  await assertSucceeds(aliceDb.collection("users").doc(ALICE_UID).get());
  await assertSucceeds(aliceDb.collection("users").doc(ALICE_UID).collection("battles").doc("b1").get());
  await assertSucceeds(aliceDb.collection("users").doc(ALICE_UID).collection("battles").get());
  await assertSucceeds(aliceDb.collection("leaderboard").doc(ALICE_UID).get());
  await assertSucceeds(bobDb.collection("leaderboard").where("rankPoints", ">=", 0).get());

  // Negative: Cross-user reads & invalid doc IDs denied
  await assertFails(bobDb.collection("users").doc(ALICE_UID).get());
  await assertFails(bobDb.collection("users").doc(ALICE_UID).collection("battles").get());
  await assertFails(aliceDb.collection("users").doc("bad.id!").get());

  // Negative: Direct client manipulation of coins, XP, level, wins, losses, rankPoints, unlocks, upgrades
  await assertFails(aliceDb.collection("users").doc(ALICE_UID).update({ coins: 9999 }));
  await assertFails(aliceDb.collection("users").doc(ALICE_UID).update({ xp: 5000, level: 20 }));
  await assertFails(aliceDb.collection("users").doc(ALICE_UID).update({ wins: 50, losses: 0 }));
  await assertFails(aliceDb.collection("users").doc(ALICE_UID).update({ rankPoints: 3000 }));
  await assertFails(aliceDb.collection("users").doc(ALICE_UID).update({
    unlockedAnimals: ["LION", "TIGER", "WOLF", "RHINOCEROS"],
    selectedAnimal: "RHINOCEROS",
  }));
  await assertFails(aliceDb.collection("users").doc(ALICE_UID).update({
    animalUpgrades: { LION_atk: 10 },
  }));
  await assertFails(aliceDb.collection("users").doc(ALICE_UID).update({ injectedField: true }));
  await assertFails(aliceDb.collection("users").doc(BOB_UID).set({ userId: BOB_UID, coins: 300 }));
  await assertFails(aliceDb.collection("users").doc(ALICE_UID).delete());

  // Negative: Battle history injection / duplicate reward / delete blocked
  await assertFails(aliceDb.collection("users").doc(ALICE_UID).collection("battles").doc("b2").set({ coinsEarned: 500 }));
  await assertFails(aliceDb.collection("users").doc(ALICE_UID).collection("battles").doc("b1").update({ coinsEarned: 999 }));
  await assertFails(aliceDb.collection("users").doc(ALICE_UID).collection("battles").doc("b1").delete());

  // Negative: Leaderboard tampering & delete blocked
  await assertFails(aliceDb.collection("leaderboard").doc(ALICE_UID).update({ rankPoints: 2500 }));
  await assertFails(aliceDb.collection("leaderboard").doc(BOB_UID).set({ userId: BOB_UID, rankPoints: 5000 }));
  await assertFails(aliceDb.collection("leaderboard").doc(ALICE_UID).delete());

  // Private admin collections deny BOTH read and write
  for (const [col, docId] of [
    ["privateRoomLookup", "hash123"],
    ["rateLimits", ALICE_UID],
    ["pairCooldowns", "a_b"],
    ["anticheatFlags", "flag1"],
    ["userRestrictions", ALICE_UID],
  ]) {
    await assertFails(aliceDb.collection(col).doc(docId).get());
    await assertFails(aliceDb.collection(col).doc(docId).set({ tampered: true }));
    await assertFails(aliceDb.collection(col).doc(docId).delete());
  }
});

test("Presence restricts updates to safe availability toggles and enforces active AND waiting battle locks", async () => {
  const aliceDb = testEnv.authenticatedContext(ALICE_UID).firestore();
  const bobDb = testEnv.authenticatedContext(BOB_UID).firestore();

  await testEnv.withSecurityRulesDisabled(async (ctx) => {
    const adminDb = ctx.firestore();
    await adminDb.collection("presence").doc(ALICE_UID).set({
      userId: ALICE_UID,
      displayName: "SavannaKing",
      animalId: "LION",
      rankPoints: 1000,
      level: 1,
      status: "online",
      lobbyVisible: true,
      currentMatchId: null,
    });
    await adminDb.collection("matches").doc("activeM").set({
      player1Uid: ALICE_UID,
      memberUids: [ALICE_UID, BOB_UID],
      status: "active",
    });
    await adminDb.collection("matches").doc("waitingM").set({
      player1Uid: ALICE_UID,
      memberUids: [ALICE_UID],
      status: "waiting",
      mode: "ranked",
    });
    await adminDb.collection("matches").doc("finishedM").set({
      player1Uid: ALICE_UID,
      memberUids: [ALICE_UID, BOB_UID],
      status: "finished",
    });
  });

  // Cannot create, delete, or overwrite another user's presence
  await assertFails(aliceDb.collection("presence").doc(BOB_UID).set({ status: "online" }));
  await assertFails(bobDb.collection("presence").doc(ALICE_UID).update({
    status: "offline",
    lobbyVisible: false,
    updatedAt: serverTs(),
  }));
  await assertFails(aliceDb.collection("presence").doc(ALICE_UID).delete());

  // Cannot forge rankPoints/level/currentMatchId or set invalid in_battle status directly
  await assertFails(aliceDb.collection("presence").doc(ALICE_UID).update({
    rankPoints: 9999,
    updatedAt: serverTs(),
  }));
  await assertFails(aliceDb.collection("presence").doc(ALICE_UID).update({
    status: "in_battle",
    lobbyVisible: false,
    updatedAt: serverTs(),
  }));
  await assertFails(aliceDb.collection("presence").doc(ALICE_UID).update({
    status: "offline",
    lobbyVisible: true,
    updatedAt: serverTs(),
  }));

  // Valid online -> offline toggle succeeds
  await assertSucceeds(aliceDb.collection("presence").doc(ALICE_UID).update({
    status: "offline",
    lobbyVisible: false,
    updatedAt: serverTs(),
  }));

  // Locked in active match -> cannot unlock
  await testEnv.withSecurityRulesDisabled(async (ctx) => {
    await ctx.firestore().collection("presence").doc(ALICE_UID).update({
      status: "in_battle",
      lobbyVisible: false,
      currentMatchId: "activeM",
    });
  });
  await assertFails(aliceDb.collection("presence").doc(ALICE_UID).update({
    status: "online",
    lobbyVisible: true,
    updatedAt: serverTs(),
  }));

  // Locked in waiting match -> cannot unlock via client bypass
  await testEnv.withSecurityRulesDisabled(async (ctx) => {
    await ctx.firestore().collection("presence").doc(ALICE_UID).update({
      status: "in_battle",
      lobbyVisible: false,
      currentMatchId: "waitingM",
    });
  });
  await assertFails(aliceDb.collection("presence").doc(ALICE_UID).update({
    status: "online",
    lobbyVisible: true,
    updatedAt: serverTs(),
  }));

  // Match finished -> client may safely toggle back to online
  await testEnv.withSecurityRulesDisabled(async (ctx) => {
    await ctx.firestore().collection("presence").doc(ALICE_UID).update({
      status: "in_battle",
      lobbyVisible: false,
      currentMatchId: "finishedM",
    });
  });
  await assertSucceeds(aliceDb.collection("presence").doc(ALICE_UID).update({
    status: "online",
    lobbyVisible: true,
    updatedAt: serverTs(),
  }));
});

test("Invites block client create/update, restrict reads to participants, and preserve accepted invites", async () => {
  const aliceDb = testEnv.authenticatedContext(ALICE_UID).firestore();
  const bobDb = testEnv.authenticatedContext(BOB_UID).firestore();
  const charlieDb = testEnv.authenticatedContext(CHARLIE_UID).firestore();

  await testEnv.withSecurityRulesDisabled(async (ctx) => {
    const adminDb = ctx.firestore();
    await adminDb.collection("invites").doc("inv_pending").set({
      fromUid: ALICE_UID,
      toUid: BOB_UID,
      matchId: "rm1",
      status: "pending",
    });
    await adminDb.collection("invites").doc("inv_accepted").set({
      fromUid: ALICE_UID,
      toUid: BOB_UID,
      matchId: "rm2",
      status: "accepted",
    });
  });

  await assertFails(aliceDb.collection("invites").doc("inv2").set({ fromUid: ALICE_UID, toUid: BOB_UID }));
  await assertFails(bobDb.collection("invites").doc("inv_pending").update({ status: "accepted" }));
  await assertFails(charlieDb.collection("invites").doc("inv_pending").get());
  await assertFails(charlieDb.collection("invites").doc("inv_pending").delete());
  await assertFails(aliceDb.collection("invites").doc("inv_accepted").delete());
  await assertFails(bobDb.collection("invites").doc("inv_accepted").delete());

  await assertSucceeds(bobDb.collection("invites").doc("inv_pending").get());
  await assertSucceeds(aliceDb.collection("invites").doc("inv_pending").delete());
});

test("Matches enforce privacy, participant invariants, action allowlist, bounds, epoch, and replay-proof seq", async () => {
  const aliceDb = testEnv.authenticatedContext(ALICE_UID).firestore();
  const bobDb = testEnv.authenticatedContext(BOB_UID).firestore();
  const charlieDb = testEnv.authenticatedContext(CHARLIE_UID).firestore();

  await testEnv.withSecurityRulesDisabled(async (ctx) => {
    const adminDb = ctx.firestore();
    await adminDb.collection("matches").doc("priv_wait").set({
      schemaVersion: 2,
      mode: "private",
      stage: "SAVANNA",
      player1Uid: ALICE_UID,
      memberUids: [ALICE_UID],
      status: "waiting",
    });
    await adminDb.collection("matches").doc("pub_wait").set({
      schemaVersion: 2,
      mode: "ranked",
      stage: "SAVANNA",
      player1Uid: ALICE_UID,
      memberUids: [ALICE_UID],
      status: "waiting",
    });
    await adminDb.collection("matches").doc("m_active").set({
      schemaVersion: 2,
      mode: "ranked",
      stage: "SAVANNA",
      player1Uid: ALICE_UID,
      player2Uid: BOB_UID,
      memberUids: [ALICE_UID, BOB_UID],
      status: "active",
      roundNumber: 1,
      p1RoundWins: 0,
      p2RoundWins: 0,
      p1Epoch: 2,
      p2Epoch: 1,
      enforceEpochInSync: true,
      p1MaxHp: 1050,
      p2MaxHp: 980,
      p1Seq: 500,
      p1Action: "IDLE",
      p1X: 260,
      p1Y: 0,
      p1Hp: 700,
      p1Super: 25,
      p2Seq: 400,
      p2Action: "IDLE",
      p2X: 740,
      p2Y: 0,
      p2Hp: 600,
      p2Super: 0,
    });
    await adminDb.collection("matches").doc("m_self_dup").set({
      schemaVersion: 2,
      mode: "ranked",
      stage: "SAVANNA",
      player1Uid: ALICE_UID,
      player2Uid: ALICE_UID,
      memberUids: [ALICE_UID, ALICE_UID],
      status: "active",
      p1Seq: 1,
      p1Hp: 1000,
      p1MaxHp: 1050,
    });
  });

  // Private waiting room cannot be probed by uninvited Charlie
  await assertFails(charlieDb.collection("matches").doc("priv_wait").get());
  await assertSucceeds(aliceDb.collection("matches").doc("priv_wait").get());
  await assertSucceeds(charlieDb.collection("matches").doc("pub_wait").get());

  // Direct create, unauthorized join, delete, and self-match mutation blocked
  await assertFails(aliceDb.collection("matches").doc("client_m").set({ player1Uid: ALICE_UID, status: "waiting" }));
  await assertFails(charlieDb.collection("matches").doc("pub_wait").update({
    player2Uid: CHARLIE_UID,
    memberUids: [ALICE_UID, CHARLIE_UID],
    status: "active",
  }));
  await assertFails(charlieDb.collection("matches").doc("m_active").update({
    p1Seq: 505,
    updatedAt: serverTs(),
  }));
  await assertFails(aliceDb.collection("matches").doc("pub_wait").delete());
  await assertFails(aliceDb.collection("matches").doc("m_active").delete());
  await assertFails(aliceDb.collection("matches").doc("m_self_dup").update({
    p1Seq: 2,
    p1Hp: 990,
    updatedAt: serverTs(),
  }));

  // Cannot mutate opponent slot, round wins, match completion, or inject extra fields
  await assertFails(aliceDb.collection("matches").doc("m_active").update({
    p1Seq: 505,
    status: "finished",
    winnerUid: ALICE_UID,
    finishReason: "ko",
    updatedAt: serverTs(),
  }));
  await assertFails(aliceDb.collection("matches").doc("m_active").update({
    p1Seq: 505,
    roundNumber: 2,
    p1RoundWins: 1,
    updatedAt: serverTs(),
  }));
  await assertFails(aliceDb.collection("matches").doc("m_active").update({
    p2Hp: 0,
    updatedAt: serverTs(),
  }));
  await assertFails(bobDb.collection("matches").doc("m_active").update({
    p1Action: "KNOCKDOWN",
    updatedAt: serverTs(),
  }));
  await assertFails(aliceDb.collection("matches").doc("m_active").update({
    p1Seq: 505,
    extraTampered: true,
    updatedAt: serverTs(),
  }));

  // E-02: Zombie old epoch -> PERMISSION_DENIED
  await assertFails(aliceDb.collection("matches").doc("m_active").update({
    p1Epoch: 1,
    p1Seq: 510,
    p1Hp: 650,
    p1LastSeenAt: serverTs(),
    updatedAt: serverTs(),
  }));

  // E-03: Regressing seq & excessive seq jump -> PERMISSION_DENIED
  await assertFails(aliceDb.collection("matches").doc("m_active").update({
    p1Epoch: 2,
    p1Seq: 495,
    p1Hp: 650,
    updatedAt: serverTs(),
  }));
  await assertFails(aliceDb.collection("matches").doc("m_active").update({
    p1Epoch: 2,
    p1Seq: 1500,
    updatedAt: serverTs(),
  }));

  // Replayed equal seq attempting to mutate state -> PERMISSION_DENIED
  await assertFails(aliceDb.collection("matches").doc("m_active").update({
    p1Epoch: 2,
    p1Seq: 500,
    p1Action: "SPECIAL_ATTACK",
    p1X: 400,
    p1Y: 0,
    p1Hp: 700,
    p1Super: 100,
    updatedAt: serverTs(),
  }));

  // Equal seq pure heartbeat with identical state -> ALLOWED
  await assertSucceeds(aliceDb.collection("matches").doc("m_active").update({
    p1Epoch: 2,
    p1Seq: 500,
    p1Action: "IDLE",
    p1X: 260,
    p1Y: 0,
    p1Hp: 700,
    p1Super: 25,
    p1LastSeenAt: serverTs(),
    updatedAt: serverTs(),
  }));

  // Healing HP, invalid action enum, out-of-bounds X/Y, and invalid Super -> PERMISSION_DENIED
  await assertFails(aliceDb.collection("matches").doc("m_active").update({
    p1Epoch: 2,
    p1Seq: 510,
    p1Hp: 750,
    updatedAt: serverTs(),
  }));
  await assertFails(aliceDb.collection("matches").doc("m_active").update({
    p1Epoch: 2,
    p1Seq: 510,
    p1Action: "FAKE_HACK_MOVE",
    updatedAt: serverTs(),
  }));
  await assertFails(aliceDb.collection("matches").doc("m_active").update({
    p1Epoch: 2,
    p1Seq: 510,
    p1X: 10,
    updatedAt: serverTs(),
  }));
  await assertFails(aliceDb.collection("matches").doc("m_active").update({
    p1Epoch: 2,
    p1Seq: 510,
    p1Y: -10,
    updatedAt: serverTs(),
  }));
  await assertFails(aliceDb.collection("matches").doc("m_active").update({
    p1Epoch: 2,
    p1Seq: 510,
    p1Super: 150,
    updatedAt: serverTs(),
  }));

  // Valid combat slot sync (including valid high jump y=750) passes
  await assertSucceeds(aliceDb.collection("matches").doc("m_active").update({
    p1Epoch: 2,
    p1Seq: 520,
    p1Action: "NORMAL_ATTACK",
    p1X: 350.5,
    p1Y: 750,
    p1Hp: 640,
    p1Super: 40,
    p1LastSeenAt: serverTs(),
    updatedAt: serverTs(),
  }));

  // P2 slot sync passes independently
  await assertSucceeds(bobDb.collection("matches").doc("m_active").update({
    p2Epoch: 1,
    p2Seq: 410,
    p2Action: "BLOCK",
    p2Hp: 580,
    p2LastSeenAt: serverTs(),
    updatedAt: serverTs(),
  }));
});

test("appConfig/global allows signed-in reads and restricts writes strictly to verified owner Gmail", async () => {
  const OWNER_EMAIL = "gptgamestudioph@gmail.com";
  const ownerVerifiedDb = testEnv.authenticatedContext("owner_uid", {
    email: OWNER_EMAIL,
    email_verified: true,
  }).firestore();
  const ownerUnverifiedDb = testEnv.authenticatedContext("owner_unverified_uid", {
    email: OWNER_EMAIL,
    email_verified: false,
  }).firestore();
  const playerDb = testEnv.authenticatedContext(ALICE_UID, {
    email: "alice@example.com",
    email_verified: true,
  }).firestore();

  const validPayload = {
    autoArenaDefault: true,
    allowedStages: ["SAVANNA", "JUNGLE", "ICE", "VOLCANO", "DESERT", "ISLAND"],
    newFeaturesEnabled: true,
    maintenanceMode: false,
    updatedByEmail: OWNER_EMAIL,
    updatedAt: serverTs(),
  };

  // Non-owner and unverified owner-email cannot create or modify global config
  await assertFails(playerDb.collection("appConfig").doc("global").set(validPayload));
  await assertFails(ownerUnverifiedDb.collection("appConfig").doc("global").set(validPayload));

  // Owner cannot write invalid schema (extra field or unknown stage or wrong doc id)
  await assertFails(ownerVerifiedDb.collection("appConfig").doc("other").set(validPayload));
  await assertFails(ownerVerifiedDb.collection("appConfig").doc("global").set({
    ...validPayload,
    allowedStages: ["FAKE_ARENA"],
  }));
  await assertFails(ownerVerifiedDb.collection("appConfig").doc("global").set({
    ...validPayload,
    extraField: "blocked",
  }));

  // Verified owner CAN create valid global config
  await assertSucceeds(ownerVerifiedDb.collection("appConfig").doc("global").set(validPayload));

  // Signed-in players CAN read global config, CANNOT list collection, update, or delete
  await assertSucceeds(playerDb.collection("appConfig").doc("global").get());
  await assertFails(playerDb.collection("appConfig").get());
  await assertFails(playerDb.collection("appConfig").doc("global").update({
    maintenanceMode: true,
    updatedByEmail: OWNER_EMAIL,
    updatedAt: serverTs(),
  }));
  await assertFails(ownerVerifiedDb.collection("appConfig").doc("global").delete());

  // Verified owner CAN update valid global config
  await assertSucceeds(ownerVerifiedDb.collection("appConfig").doc("global").update({
    autoArenaDefault: false,
    newFeaturesEnabled: true,
    maintenanceMode: true,
    updatedByEmail: OWNER_EMAIL,
    updatedAt: serverTs(),
  }));
});

