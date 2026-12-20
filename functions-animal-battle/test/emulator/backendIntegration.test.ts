import test from "node:test";
import assert from "node:assert/strict";
import { getApps, initializeApp } from "firebase-admin/app";
import { getFirestore as getDefaultOrNamedFirestore, Timestamp } from "firebase-admin/firestore";
import { DB_ID, getDb } from "../../src/config/firebase.js";
import { ensureProfileForUid } from "../../src/modules/profile.js";
import {
  recordAiBattleForUid,
  unlockAnimalForUid,
  upgradeAnimalStatForUid,
} from "../../src/modules/economy.js";
import { findOrCreatePublicMatchForUid } from "../../src/modules/matchmaking.js";
import {
  createPrivateRoomForUid,
  joinPrivateRoomByCodeForUid,
  respondToChallengeInviteForUid,
  sendChallengeInviteForUid,
} from "../../src/modules/rooms.js";
import {
  acquireMatchSessionEpochForUid,
  claimOpponentDisconnectForUid,
  claimTimeOverForUid,
  forfeitMatchForUid,
  getActiveMatchForUid,
  heartbeatForUid,
  markPlayerReadyForUid,
  reportRoundKoForUid,
} from "../../src/modules/matchLifecycle.js";
import {
  handleKoTaskDispatch,
  setTaskEnqueuerForTests,
  sweepOverdueDeadlinesOnce,
} from "../../src/modules/tasks.js";
import { settleMatchIfFinishedIdempotent } from "../../src/modules/settlement.js";
import { deleteUserAccountForUid } from "../../src/modules/accountDeletion.js";
import { buildSyncTaskKey } from "../../src/modules/matchResolution.js";

if (!process.env.FIRESTORE_EMULATOR_HOST) {
  throw new Error(
    "FIRESTORE_EMULATOR_HOST must be set (run via firebase emulators:exec --only firestore)"
  );
}

const PROJECT_ID = process.env.GCLOUD_PROJECT || "demo-no-project";

if (getApps().length === 0) {
  initializeApp({ projectId: PROJECT_ID });
}

async function clearEmulatorDb(): Promise<void> {
  const host = process.env.FIRESTORE_EMULATOR_HOST!;
  const res = await fetch(
    `http://${host}/emulator/v1/projects/${PROJECT_ID}/databases/${DB_ID}/documents`,
    { method: "DELETE" }
  );
  assert.equal(res.status, 200);
}

test.beforeEach(async () => {
  await clearEmulatorDb();
  setTaskEnqueuerForTests(async () => {
    // Capture task calls deterministically without external Cloud Tasks HTTP endpoint
  });
});

test("Option 6B + Full KO & Round 1->2->3 Settlement Parity + Idempotency + (default) DB Isolation", async () => {
  const db = getDb();
  // Write a sentinel doc in (default) DB to assert complete isolation
  const defaultDb = getDefaultOrNamedFirestore(getApps()[0]);
  await defaultDb.collection("sentinel_do_not_touch").doc("sogo_app").set({ ok: true });

  await ensureProfileForUid("p1_uid", "LionMaster");
  await ensureProfileForUid("p2_uid", "TigerKing");

  // Upgrade Lion HP Lv2 in users/p1_uid (should be ignored in Ranked, applied in Casual)
  await upgradeAnimalStatForUid("p1_uid", "LION", "hp");
  await upgradeAnimalStatForUid("p1_uid", "LION", "hp");

  // Ranked Match: Option 6B forces 0 upgrades & baseHp 1050
  const m1 = await findOrCreatePublicMatchForUid("p1_uid", {
    mode: "ranked",
    stage: "SAVANNA",
  });
  const m2 = await findOrCreatePublicMatchForUid("p2_uid", {
    mode: "ranked",
    stage: "SAVANNA",
  });
  assert.equal(m1.matchId, m2.matchId);
  assert.equal(m2.role, "p2");

  const rankedSnap = (await db.collection("matches").doc(m1.matchId).get()).data()!;
  assert.equal(rankedSnap.schemaVersion, 2);
  assert.deepEqual(rankedSnap.p1Upgrades, { hp: 0, atk: 0, def: 0, spd: 0 });
  assert.equal(rankedSnap.p1MaxHp, 1050);
  assert.equal(rankedSnap.p2MaxHp, 1050);

  await markPlayerReadyForUid("p1_uid", m1.matchId);
  const readyRes = await markPlayerReadyForUid("p2_uid", m1.matchId);
  assert.equal(readyRes.countdownStarted, true);

  // Too early KO rejected
  await assert.rejects(
    () =>
      reportRoundKoForUid("p1_uid", {
        matchId: m1.matchId,
        roundNumber: 1,
        claim: "OPPONENT_KO_CLAIMED",
      }),
    /KO_FLOOR_NOT_MET/
  );

  // Simulate Round 1 elapsed 10s -> Simultaneous Double KO
  const tNow = Timestamp.now().toMillis();
  await db.collection("matches").doc(m1.matchId).update({
    countdownStartedAt: Timestamp.fromMillis(tNow - 10_000),
    round1StartedAt: Timestamp.fromMillis(tNow - 10_000),
  });
  const ko1 = await reportRoundKoForUid("p1_uid", {
    matchId: m1.matchId,
    roundNumber: 1,
    claim: "SELF_KO",
  });
  assert.equal(ko1.status, "ko_pending_sync");
  const ko2 = await reportRoundKoForUid("p2_uid", {
    matchId: m1.matchId,
    roundNumber: 1,
    claim: "SELF_KO",
  });
  assert.equal(ko2.status, "round_advanced");
  assert.equal(ko2.roundNumber, 2);

  // Round 2: P2 wins R2 cleanly
  await db.collection("matches").doc(m1.matchId).update({
    round2StartedAt: Timestamp.fromMillis(Timestamp.now().toMillis() - 8_000),
  });
  await reportRoundKoForUid("p2_uid", {
    matchId: m1.matchId,
    roundNumber: 2,
    claim: "OPPONENT_KO_CLAIMED",
  });
  const r2Done = await reportRoundKoForUid("p1_uid", {
    matchId: m1.matchId,
    roundNumber: 2,
    claim: "SELF_KO",
  });
  assert.equal(r2Done.status, "round_advanced");
  assert.equal(r2Done.roundNumber, 3);

  // Round 3: Time-over test! First verify 299s rejected, then >= 303.05s accepted with T21 outcome (0,1 + Tie -> P2 wins!)
  await db.collection("matches").doc(m1.matchId).update({
    round3StartedAt: Timestamp.fromMillis(Timestamp.now().toMillis() - 299_000),
  });
  const earlyTime = await claimTimeOverForUid("p1_uid", {
    matchId: m1.matchId,
    roundNumber: 3,
  });
  assert.equal(earlyTime.status, "timer_pending");

  // Exact 50% tie on R3 -> P2 wins on Round 2 lead (0-1 -> T21!)
  await db.collection("matches").doc(m1.matchId).update({
    round3StartedAt: Timestamp.fromMillis(Timestamp.now().toMillis() - 304_000),
    p1Hp: 525,
    p2Hp: 525,
  });
  const timeSettled = await claimTimeOverForUid("p1_uid", {
    matchId: m1.matchId,
    roundNumber: 3,
  });
  assert.equal(timeSettled.status, "match_settled");

  const finalMatch = (await db.collection("matches").doc(m1.matchId).get()).data()!;
  assert.equal(finalMatch.status, "finished");
  assert.equal(finalMatch.winnerUid, "p2_uid");
  assert.equal(finalMatch.finishReason, "time_over");
  assert.equal(finalMatch.lastRoundOutcome, "time_over_tie");
  assert.equal(finalMatch.serverP2Coins, 180);
  assert.equal(finalMatch.serverP1Coins, 65);
  assert.ok(finalMatch.serverP2RankDelta >= 8 && finalMatch.serverP2RankDelta <= 45);

  // Re-invoking trigger idempotency backup must be a complete no-op
  const extraSettle = await settleMatchIfFinishedIdempotent(m1.matchId);
  assert.equal(extraSettle, false);

  // Sentinel in (default) untouched
  const defaultDoc = await defaultDb.collection("sentinel_do_not_touch").doc("sogo_app").get();
  assert.equal(defaultDoc.data()?.ok, true);
});

test("E-01, E-04a, E-05, E-06, E-07 Concurrency & Task/Reaper Race Verification", async () => {
  const db = getDb();
  await ensureProfileForUid("u1", "Alpha");
  await ensureProfileForUid("u2", "Beta");

  const { matchId } = await findOrCreatePublicMatchForUid("u1", {
    mode: "casual",
    stage: "ICE",
  });
  await findOrCreatePublicMatchForUid("u2", {
    mode: "casual",
    stage: "ICE",
  });
  await markPlayerReadyForUid("u1", matchId);
  await markPlayerReadyForUid("u2", matchId);

  // E-01: Two devices simultaneously acquire session epoch for u1
  const [devA, devB] = await Promise.all([
    acquireMatchSessionEpochForUid("u1", matchId),
    acquireMatchSessionEpochForUid("u1", matchId),
  ]);
  assert.equal(devA.resumed, true);
  assert.equal(devB.resumed, true);
  const epochs = [devA.epoch!, devB.epoch!].sort((a, b) => a - b);
  assert.deepEqual(epochs, [2, 3]);
  const liveAfterE01 = (await db.collection("matches").doc(matchId).get()).data()!;
  assert.equal(liveAfterE01.p1Epoch, 3);

  // E-04a & E-07: Single SELF_KO expires -> concurrent handleKoTaskDispatch, sweepOverdueDeadlinesOnce, and heartbeatForUid
  const tNow = Timestamp.now().toMillis();
  await db.collection("matches").doc(matchId).update({
    countdownStartedAt: Timestamp.fromMillis(tNow - 20_000),
  });
  await reportRoundKoForUid("u2", {
    matchId,
    roundNumber: 1,
    claim: "SELF_KO",
  });
  const mBeforeRace = (await db.collection("matches").doc(matchId).get()).data()!;
  const koEpoch = mBeforeRace.koEpoch as number;

  // Move syncDeadlineAt to the past so all 3 racers try to settle Round 1 simultaneously
  await db.collection("matches").doc(matchId).update({
    "koClaims.syncDeadlineAt": Timestamp.fromMillis(tNow - 500),
    nextDeadlineAt: Timestamp.fromMillis(tNow - 500),
  });

  await Promise.all([
    handleKoTaskDispatch({ matchId, round: 1, koEpoch, kind: "sync" }),
    sweepOverdueDeadlinesOnce(),
    heartbeatForUid("u1", matchId),
  ]);

  const mAfterE07 = (await db.collection("matches").doc(matchId).get()).data()!;
  assert.equal(mAfterE07.roundNumber, 2);
  assert.equal(mAfterE07.p1RoundWins, 1);
  assert.equal(mAfterE07.p2RoundWins, 0);

  // E-06: Concurrent heartbeat vs disconnect claim right at 12.6s cutoff
  const staleTime = Timestamp.fromMillis(Timestamp.now().toMillis() - 12_600);
  await db.collection("matches").doc(matchId).update({
    p2LastSeenAt: staleTime,
    joinedAt: staleTime,
    p1LastSeenAt: Timestamp.now(),
  });
  const [hbRes, dcRes] = await Promise.all([
    heartbeatForUid("u2", matchId),
    claimOpponentDisconnectForUid("u1", matchId),
  ]);
  // Consistent single outcome: either heartbeat kept match alive & dc returned still_connected, OR dc settled & hb exited terminal
  const afterE06 = (await db.collection("matches").doc(matchId).get()).data()!;
  if (dcRes.status === "settled") {
    assert.equal(afterE06.status, "finished");
    assert.equal(afterE06.finishReason, "disconnect");
  } else {
    assert.equal(dcRes.status, "still_connected");
    assert.equal(hbRes.active, true);
    assert.equal(afterE06.status, "active");
    // Finish cleanly for E-05 test
    await forfeitMatchForUid("u2", matchId);
  }

  // E-05: Reconnect post-settlement heals presence idempotently & returns finishedMatch
  const e05 = await acquireMatchSessionEpochForUid("u2", matchId);
  assert.equal(e05.resumed, false);
  assert.equal(e05.finishedMatch?.status, "finished");
  const u2Pres = (await db.collection("presence").doc("u2").get()).data()!;
  assert.equal(u2Pres.status, "online");
  assert.equal(u2Pres.currentMatchId, null);

  const battlesU1 = await db.collection("users").doc("u1").collection("battles").get();
  assert.equal(battlesU1.size, 1);
});

test("Scenario 2 (Silence -> Disconnect) & Wakeup Transition + Post-Commit ENQUEUE_FAILED Reaper Recovery", async () => {
  const db = getDb();
  await ensureProfileForUid("winner", "Winner");
  await ensureProfileForUid("rage", "RageQuitter");

  const { matchId } = await findOrCreatePublicMatchForUid("winner", {
    mode: "ranked",
    stage: "VOLCANO",
  });
  await findOrCreatePublicMatchForUid("rage", {
    mode: "ranked",
    stage: "VOLCANO",
  });
  await markPlayerReadyForUid("winner", matchId);
  await markPlayerReadyForUid("rage", matchId);

  const t0 = Timestamp.now().toMillis();
  await db.collection("matches").doc(matchId).update({
    countdownStartedAt: Timestamp.fromMillis(t0 - 15_000),
    joinedAt: Timestamp.fromMillis(t0 - 20_000),
    p1LastSeenAt: Timestamp.fromMillis(t0),
    p2LastSeenAt: Timestamp.fromMillis(t0 - 500),
  });

  // Winner claims OPPONENT_KO_CLAIMED; RageQuitter closes app silently
  const disp = await reportRoundKoForUid("winner", {
    matchId,
    roundNumber: 1,
    claim: "OPPONENT_KO_CLAIMED",
  });
  assert.equal(disp.status, "dispute_pending");

  // Simulate 6.1s elapsing with NO activity from rage (< 12.5s disconnect)
  const docAfterClaim = (await db.collection("matches").doc(matchId).get()).data()!;
  const disputeStartedMs = docAfterClaim.koClaims.disputeStartedAt.toMillis();
  await db.collection("matches").doc(matchId).update({
    p1LastSeenAt: Timestamp.fromMillis(disputeStartedMs + 5_500),
    "koClaims.disputeDeadlineAt": Timestamp.fromMillis(disputeStartedMs - 100),
  });

  await handleKoTaskDispatch({
    matchId,
    round: 1,
    koEpoch: docAfterClaim.koEpoch,
    kind: "dispute",
  });

  // Scenario 2A: MUST NOT settle 'disputed'! Must transition to AWAITING_DISCONNECT_OR_ACK
  const deferredDoc = (await db.collection("matches").doc(matchId).get()).data()!;
  assert.equal(deferredDoc.status, "active");
  assert.equal(deferredDoc.koClaims?.phase, "AWAITING_DISCONNECT_OR_ACK");

  // Scenario 2B: Now simulate 12.6s elapsing since rage's p2LastSeenAt -> Task settles 'disconnect' (NOT 'disputed'!)
  await db.collection("matches").doc(matchId).update({
    p1LastSeenAt: Timestamp.now(),
    p2LastSeenAt: Timestamp.fromMillis(Timestamp.now().toMillis() - 13_000),
  });
  await handleKoTaskDispatch({
    matchId,
    round: 1,
    koEpoch: deferredDoc.koEpoch,
    kind: "dispute",
  });

  const finalDoc = (await db.collection("matches").doc(matchId).get()).data()!;
  assert.equal(finalDoc.status, "finished");
  assert.equal(finalDoc.finishReason, "disconnect");
  assert.equal(finalDoc.winnerUid, "winner");

  // Now verify Post-Commit ENQUEUE_FAILED + 1-minute Reaper fallback recovery
  const { matchId: m2Id } = await findOrCreatePublicMatchForUid("winner", {
    mode: "casual",
    stage: "DESERT",
  });
  await findOrCreatePublicMatchForUid("rage", {
    mode: "casual",
    stage: "DESERT",
  });
  await markPlayerReadyForUid("winner", m2Id);
  await markPlayerReadyForUid("rage", m2Id);

  // Inject Cloud Tasks 503 failure
  setTaskEnqueuerForTests(async () => {
    throw new Error("503 UNAVAILABLE");
  });

  await db.collection("matches").doc(m2Id).update({
    countdownStartedAt: Timestamp.fromMillis(Timestamp.now().toMillis() - 15_000),
  });
  await reportRoundKoForUid("rage", {
    matchId: m2Id,
    roundNumber: 1,
    claim: "SELF_KO",
  });

  const failedEnqueueDoc = (await db.collection("matches").doc(m2Id).get()).data()!;
  assert.equal(failedEnqueueDoc.koClaims?.dispatchStatus, "ENQUEUE_FAILED");
  assert.equal(
    failedEnqueueDoc.koClaims?.syncTaskKey,
    buildSyncTaskKey(m2Id, 1, failedEnqueueDoc.koEpoch)
  );

  // Backdate syncDeadlineAt + nextDeadlineAt and invoke reaper
  const past = Timestamp.fromMillis(Timestamp.now().toMillis() - 2_000);
  await db.collection("matches").doc(m2Id).update({
    "koClaims.syncDeadlineAt": past,
    nextDeadlineAt: past,
  });
  const sweep = await sweepOverdueDeadlinesOnce();
  assert.equal(sweep.resolved, 1);

  const reaperAfter = (await db.collection("matches").doc(m2Id).get()).data()!;
  assert.equal(reaperAfter.roundNumber, 2);
  assert.equal(reaperAfter.p1RoundWins, 1);
});

test("Private Rooms Brute Force, Invites, Anti-Collusion, AI Daily Cap, & Account Deletion", async () => {
  const db = getDb();
  await ensureProfileForUid("host", "HostPlayer");
  await ensureProfileForUid("guest", "GuestPlayer");

  // Unlock bear (cost 200) cleanly -> leaves 100 coins
  const unlock = await unlockAnimalForUid("host", "GRIZZLY_BEAR");
  assert.equal(unlock.coins, 100);

  // Private room + brute-force 6 wrong attempts -> 6th hits RESOURCE_EXHAUSTED
  const { matchId: roomMatchId, roomCode } = await createPrivateRoomForUid("host", {
    stage: "JUNGLE",
  });
  assert.ok(roomMatchId.length > 0);
  assert.equal(roomCode.length, 8);
  const lookupDocs = await db.collection("privateRoomLookup").get();
  assert.equal(lookupDocs.size, 1);

  for (let i = 0; i < 5; i++) {
    await assert.rejects(
      () => joinPrivateRoomByCodeForUid("guest", "WRONG999"),
      /Invalid or expired room code/
    );
  }
  await assert.rejects(
    () => joinPrivateRoomByCodeForUid("guest", roomCode),
    /Too many room code attempts/
  );

  // Invite flow test
  const { inviteId, matchId: invMatchId } = await sendChallengeInviteForUid("host", {
    targetUid: "guest",
    stage: "ISLAND",
  });
  const invRes = await respondToChallengeInviteForUid("guest", {
    inviteId,
    accept: true,
  });
  assert.equal(invRes.status, "accepted");
  assert.equal(invRes.matchId, invMatchId);

  // Verify getActiveMatch finds active match
  const activeCheck = await getActiveMatchForUid("guest");
  assert.equal(activeCheck.active, true);
  assert.equal(activeCheck.match?.id, invMatchId);

  // Account deletion rejects stale auth_time (> 300s)
  const staleAuth = Math.floor(Timestamp.now().toMillis() / 1000) - 600;
  await assert.rejects(
    () =>
      deleteUserAccountForUid("guest", {
        confirmationPhrase: "DELETE",
        authTimeSeconds: staleAuth,
      }),
    /REAUTH_REQUIRED/
  );

  // Fresh auth deletes guest cleanly AND forfeits active match in favor of host!
  const freshAuth = Math.floor(Timestamp.now().toMillis() / 1000);
  const delRes = await deleteUserAccountForUid("guest", {
    confirmationPhrase: "DELETE",
    authTimeSeconds: freshAuth,
  });
  assert.equal(delRes.deleted, true);
  assert.equal(delRes.authUserDeleted, false); // ABO_DELETE_AUTH_USER defaults false!

  const guestProfileAfter = await db.collection("users").doc("guest").get();
  assert.equal(guestProfileAfter.exists, false);

  const settledMatch = (await db.collection("matches").doc(invMatchId).get()).data()!;
  assert.equal(settledMatch.status, "finished");
  assert.equal(settledMatch.finishReason, "forfeit");
  assert.equal(settledMatch.winnerUid, "host");
  assert.equal(settledMatch.player2Name, "Deleted Fighter");

  // AI battle daily cap + cooldown check
  const ai1 = await recordAiBattleForUid("host", {
    playerAnimal: "LION",
    opponentAnimal: "WOLF",
    opponentName: "CPU Wolf",
    stage: "SAVANNA",
    won: true,
    roundsScore: "2-0",
    mode: "VS_AI",
  });
  assert.equal(ai1.coinsEarned, 110);
  await assert.rejects(
    () =>
      recordAiBattleForUid("host", {
        playerAnimal: "LION",
        opponentAnimal: "WOLF",
        stage: "SAVANNA",
        won: true,
        mode: "VS_AI",
      }),
    /cooldown active/
  );
});

test("Phase 3C: NaN balance rejection, strict AI inputs, invite pre-validation & double-queue cleanup", async () => {
  const db = getDb();
  await ensureProfileForUid("sec_a", "SecAlpha");
  await ensureProfileForUid("sec_b", "SecBeta");

  // 1. Corrupt NaN/negative coin balance cannot bypass unlock/upgrade cost check
  await db.collection("users").doc("sec_a").update({ coins: Number.NaN });
  await assert.rejects(
    () => unlockAnimalForUid("sec_a", "GRIZZLY_BEAR"),
    /integrity check failed/
  );
  await assert.rejects(
    () => upgradeAnimalStatForUid("sec_a", "LION", "atk"),
    /integrity check failed/
  );
  await db.collection("users").doc("sec_a").update({ coins: 300 });

  // 2. Strict AI validation rejects invalid opponentAnimal and malformed roundsScore
  await assert.rejects(
    () =>
      recordAiBattleForUid("sec_a", {
        playerAnimal: "LION",
        opponentAnimal: "DRAGON",
        stage: "SAVANNA",
        won: true,
        roundsScore: "2-0",
        mode: "VS_AI",
      }),
    /Invalid animalId/
  );
  await assert.rejects(
    () =>
      recordAiBattleForUid("sec_a", {
        playerAnimal: "LION",
        opponentAnimal: "WOLF",
        stage: "SAVANNA",
        won: true,
        roundsScore: "99-hacked",
        mode: "VS_AI",
      }),
    /Invalid roundsScore/
  );

  // 3. Inviting a nonexistent target fails WITHOUT creating an orphaned waiting room or locking sender
  await assert.rejects(
    () =>
      sendChallengeInviteForUid("sec_a", {
        targetUid: "does_not_exist_uid",
        stage: "SAVANNA",
      }),
    /not found/
  );
  const secAPres = (await db.collection("presence").doc("sec_a").get()).data()!;
  assert.equal(secAPres.status, "online");
  assert.equal(secAPres.currentMatchId, null);
  const orphanedRooms = await db
    .collection("matches")
    .where("player1Uid", "==", "sec_a")
    .where("status", "==", "waiting")
    .get();
  assert.equal(orphanedRooms.size, 0);

  // 4. Double-queueing public matchmaking abandons caller's stale waiting match cleanly
  const q1 = await findOrCreatePublicMatchForUid("sec_a", {
    mode: "casual",
    stage: "ICE",
  });
  const q2 = await findOrCreatePublicMatchForUid("sec_a", {
    mode: "casual",
    stage: "DESERT",
  });
  assert.notEqual(q1.matchId, q2.matchId);
  const q1Doc = (await db.collection("matches").doc(q1.matchId).get()).data()!;
  const q2Doc = (await db.collection("matches").doc(q2.matchId).get()).data()!;
  assert.equal(q1Doc.status, "abandoned");
  assert.equal(q2Doc.status, "waiting");
});
