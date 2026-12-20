import { FieldValue, Timestamp } from "firebase-admin/firestore";
import { HttpsError, onCall } from "firebase-functions/v2/https";
import {
  getDb,
  callableOptions,
  isEpochInSyncEnforced,
} from "../config/firebase.js";
import { ANIMAL_CATALOG, isValidAnimalId } from "../config/catalog.js";
import type { KoClaimValue, KoClaimsDoc, MatchDocument } from "../types.js";
import {
  buildDisputeTaskKey,
  buildSyncTaskKey,
  resolveMatchDeadlinesInTx,
  type DeferredEnqueueTask,
} from "./matchResolution.js";
import {
  computeEffectiveSeenMs,
  computeNextDeadlineTimestamp,
  disconnectThresholdMs,
  getRoundAnchorMs,
  readSettlementDependenciesTx,
  roundFloorMs,
  settleMatchInTx,
  transitionRoundOrSettleTx,
} from "./settlement.js";
import { enqueueKoTask } from "./tasks.js";
import {
  requireAuthUid,
  logAppCheckTelemetry,
  logStructuredWarning,
} from "../utils/errors.js";
import { assertValidDocId } from "../utils/validation.js";

const SYNC_WINDOW_MS = 1_200;
const DISPUTE_WINDOW_MS = 6_000;

function serializeMatchDto(id: string, m: MatchDocument): Record<string, any> {
  return {
    id,
    schemaVersion: m.schemaVersion ?? 1,
    mode: m.mode,
    roomCode: m.roomCode ?? null,
    invitedUid: m.invitedUid ?? null,
    stage: m.stage,
    player1Uid: m.player1Uid,
    player1Name: m.player1Name,
    player1Animal: m.player1Animal,
    player1Level: m.player1Level,
    player2Uid: m.player2Uid ?? null,
    player2Name: m.player2Name ?? null,
    player2Animal: m.player2Animal ?? null,
    player2Level: m.player2Level ?? null,
    p1Upgrades: m.p1Upgrades ?? null,
    p2Upgrades: m.p2Upgrades ?? null,
    p1MaxHp: m.p1MaxHp ?? null,
    p2MaxHp: m.p2MaxHp ?? null,
    memberUids: m.memberUids,
    status: m.status,
    roundNumber: m.roundNumber,
    p1RoundWins: m.p1RoundWins,
    p2RoundWins: m.p2RoundWins,
    p1Epoch: m.p1Epoch ?? 1,
    p2Epoch: m.p2Epoch ?? 1,
    enforceEpochInSync: Boolean(m.enforceEpochInSync),
    p1Seq: m.p1Seq,
    p1Action: m.p1Action,
    p1X: m.p1X,
    p1Y: m.p1Y,
    p1Hp: m.p1Hp,
    p1Super: m.p1Super,
    p2Seq: m.p2Seq,
    p2Action: m.p2Action,
    p2X: m.p2X,
    p2Y: m.p2Y,
    p2Hp: m.p2Hp,
    p2Super: m.p2Super,
    p1Ready: m.p1Ready,
    p2Ready: m.p2Ready,
    countdownStartedAtMs: m.countdownStartedAt?.toMillis?.() ?? null,
    round1StartedAtMs: m.round1StartedAt?.toMillis?.() ?? null,
    round2StartedAtMs: m.round2StartedAt?.toMillis?.() ?? null,
    round3StartedAtMs: m.round3StartedAt?.toMillis?.() ?? null,
    finishReason: m.finishReason ?? null,
    lastRoundOutcome: m.lastRoundOutcome ?? null,
    winnerUid: m.winnerUid ?? null,
    serverP1Coins: m.serverP1Coins ?? null,
    serverP2Coins: m.serverP2Coins ?? null,
    serverP1Xp: m.serverP1Xp ?? null,
    serverP2Xp: m.serverP2Xp ?? null,
    serverP1RankDelta: m.serverP1RankDelta ?? null,
    serverP2RankDelta: m.serverP2RankDelta ?? null,
    serverNowMs: Timestamp.now().toMillis(),
  };
}

export async function getActiveMatchForUid(uid: string): Promise<{
  active: boolean;
  match?: Record<string, any>;
  finishedMatch?: Record<string, any>;
}> {
  const db = getDb();
  const activeSnap = await db
    .collection("matches")
    .where("memberUids", "array-contains", uid)
    .where("status", "==", "active")
    .limit(1)
    .get();

  if (!activeSnap.empty) {
    const matchDoc = activeSnap.docs[0];
    let deferredTask: DeferredEnqueueTask | null = null;
    const txOut = await db.runTransaction(async (tx) => {
      const liveSnap = await tx.get(matchDoc.ref);
      if (!liveSnap.exists) return null;
      const live = liveSnap.data() as MatchDocument;
      const serverNowMs = Timestamp.now().toMillis();
      const res = await resolveMatchDeadlinesInTx({
        tx,
        matchId: matchDoc.id,
        match: live,
        serverNowMs,
      });
      deferredTask = res.deferredTask ?? null;
      return res;
    });

    if (deferredTask) {
      await enqueueKoTask(deferredTask);
    }

    const updatedSnap = await matchDoc.ref.get();
    if (updatedSnap.exists) {
      const updated = updatedSnap.data() as MatchDocument;
      if (updated.status === "active" && txOut?.action !== "terminal") {
        return { active: true, match: serializeMatchDto(matchDoc.id, updated) };
      }
      return {
        active: false,
        finishedMatch: serializeMatchDto(matchDoc.id, updated),
      };
    }
  }

  // Self-heal stale in_battle presence pointing to settled/abandoned/missing match
  const presRef = db.collection("presence").doc(uid);
  const presSnap = await presRef.get();
  const pres = presSnap.exists ? presSnap.data() : undefined;
  let finishedMatch: Record<string, any> | undefined;

  if (
    pres?.status === "in_battle" &&
    typeof pres.currentMatchId === "string" &&
    pres.currentMatchId.length > 0
  ) {
    const prevMatchId = pres.currentMatchId;
    const prevMatchSnap = await db.collection("matches").doc(prevMatchId).get();
    const prevStatus = prevMatchSnap.exists
      ? prevMatchSnap.data()?.status
      : null;

    if (!prevMatchSnap.exists || prevStatus !== "active") {
      await presRef.set(
        {
          status: "online",
          lobbyVisible: true,
          currentMatchId: null,
          updatedAt: FieldValue.serverTimestamp(),
        },
        { merge: true }
      );
      if (prevMatchSnap.exists) {
        finishedMatch = serializeMatchDto(
          prevMatchId,
          prevMatchSnap.data() as MatchDocument
        );
      }
    }
  }

  return { active: false, ...(finishedMatch ? { finishedMatch } : {}) };
}

export async function acquireMatchSessionEpochForUid(
  uid: string,
  rawMatchId: unknown
): Promise<{
  resumed: boolean;
  epoch?: number;
  minSeq?: number;
  match?: Record<string, any>;
  finishedMatch?: Record<string, any>;
}> {
  const matchId = assertValidDocId(rawMatchId, "matchId");
  const db = getDb();
  const matchRef = db.collection("matches").doc(matchId);
  const presRef = db.collection("presence").doc(uid);

  let deferredTask: DeferredEnqueueTask | null = null;

  const outcome = await db.runTransaction(async (tx) => {
    const [matchSnap, presSnap] = await Promise.all([
      tx.get(matchRef),
      tx.get(presRef),
    ]);

    if (!matchSnap.exists) {
      throw new HttpsError("not-found", "Match not found.");
    }
    const match = matchSnap.data() as MatchDocument;
    const slot: 1 | 2 | null =
      match.player1Uid === uid ? 1 : match.player2Uid === uid ? 2 : null;
    if (slot == null) {
      throw new HttpsError("permission-denied", "Not a match participant.");
    }

    const serverNowMs = Timestamp.now().toMillis();
    const res = await resolveMatchDeadlinesInTx({
      tx,
      matchId,
      match,
      serverNowMs,
      wakeRespondentSlot: slot,
    });
    deferredTask = res.deferredTask ?? null;

    const settledDuringResolve =
      match.status !== "active" ||
      match.settledAt != null ||
      res.action === "terminal" ||
      res.action === "ko_settled" ||
      res.action === "disconnect_settled" ||
      res.action === "dual_disconnect_settled" ||
      res.action === "disputed_settled";

    if (settledDuringResolve) {
      if (presSnap.exists && presSnap.data()?.currentMatchId === matchId) {
        tx.set(
          presRef,
          {
            status: "online",
            lobbyVisible: true,
            currentMatchId: null,
            updatedAt: FieldValue.serverTimestamp(),
          },
          { merge: true }
        );
      }
      return { resumed: false as const };
    }

    const nextEpoch =
      slot === 1 ? (match.p1Epoch ?? 1) + 1 : (match.p2Epoch ?? 1) + 1;
    const curSeq = slot === 1 ? match.p1Seq ?? 0 : match.p2Seq ?? 0;
    const epochField = slot === 1 ? "p1Epoch" : "p2Epoch";
    const seenField = slot === 1 ? "p1LastSeenAt" : "p2LastSeenAt";
    const nextDeadlineAt = computeNextDeadlineTimestamp(match, {
      ...(slot === 1
        ? { p1LastSeenMs: serverNowMs }
        : { p2LastSeenMs: serverNowMs }),
    });

    tx.set(
      matchRef,
      {
        [epochField]: nextEpoch,
        [seenField]: FieldValue.serverTimestamp(),
        enforceEpochInSync: isEpochInSyncEnforced(),
        ...(res.action === "noop" || res.action === "round_advanced"
          ? { nextDeadlineAt }
          : {}),
        updatedAt: FieldValue.serverTimestamp(),
      },
      { merge: true }
    );

    return {
      resumed: true as const,
      epoch: nextEpoch,
      minSeq: curSeq + 1,
    };
  });

  if (deferredTask) {
    await enqueueKoTask(deferredTask);
  }

  const latestSnap = await matchRef.get();
  const latestData = latestSnap.data() as MatchDocument;

  if (!outcome.resumed) {
    return {
      resumed: false,
      finishedMatch: serializeMatchDto(matchId, latestData),
    };
  }

  return {
    resumed: true,
    epoch: outcome.epoch,
    minSeq: outcome.minSeq,
    match: serializeMatchDto(matchId, latestData),
  };
}

export async function markPlayerReadyForUid(
  uid: string,
  rawMatchId: unknown
): Promise<{
  p1Ready: boolean;
  p2Ready: boolean;
  countdownStarted: boolean;
}> {
  const matchId = assertValidDocId(rawMatchId, "matchId");
  const db = getDb();
  const matchRef = db.collection("matches").doc(matchId);

  return db.runTransaction(async (tx) => {
    const matchSnap = await tx.get(matchRef);
    if (!matchSnap.exists) {
      throw new HttpsError("not-found", "Match not found.");
    }
    const match = matchSnap.data() as MatchDocument;
    if (match.status !== "active") {
      throw new HttpsError("failed-precondition", "Match is not active.");
    }

    const slot: 1 | 2 | null =
      match.player1Uid === uid ? 1 : match.player2Uid === uid ? 2 : null;
    if (slot == null) {
      throw new HttpsError("permission-denied", "Not a match participant.");
    }

    const nextP1Ready = slot === 1 ? true : Boolean(match.p1Ready);
    const nextP2Ready = slot === 2 ? true : Boolean(match.p2Ready);
    const bothReady = nextP1Ready && nextP2Ready;
    const serverNowMs = Timestamp.now().toMillis();
    const shouldStartCountdown = bothReady && match.countdownStartedAt == null;

    const seenField = slot === 1 ? "p1LastSeenAt" : "p2LastSeenAt";
    const readyField = slot === 1 ? "p1Ready" : "p2Ready";
    const nextDeadlineAt = computeNextDeadlineTimestamp(match, {
      p1Ready: nextP1Ready,
      p2Ready: nextP2Ready,
      ...(slot === 1
        ? { p1LastSeenMs: serverNowMs }
        : { p2LastSeenMs: serverNowMs }),
      ...(shouldStartCountdown ? { roundAnchorMs: serverNowMs } : {}),
    });

    tx.set(
      matchRef,
      {
        [readyField]: true,
        [seenField]: FieldValue.serverTimestamp(),
        ...(shouldStartCountdown
          ? {
              countdownStartedAt: FieldValue.serverTimestamp(),
              round1StartedAt: FieldValue.serverTimestamp(),
            }
          : {}),
        nextDeadlineAt,
        updatedAt: FieldValue.serverTimestamp(),
      },
      { merge: true }
    );

    return {
      p1Ready: nextP1Ready,
      p2Ready: nextP2Ready,
      countdownStarted: shouldStartCountdown || match.countdownStartedAt != null,
    };
  });
}

export async function heartbeatForUid(
  uid: string,
  rawMatchId: unknown
): Promise<{
  active: boolean;
  action: string;
  serverNowMs: number;
}> {
  const matchId = assertValidDocId(rawMatchId, "matchId");
  const db = getDb();
  const matchRef = db.collection("matches").doc(matchId);
  let deferredTask: DeferredEnqueueTask | null = null;

  const result = await db.runTransaction(async (tx) => {
    const matchSnap = await tx.get(matchRef);
    const serverNowMs = Timestamp.now().toMillis();
    if (!matchSnap.exists) {
      return { active: false, action: "not_found", serverNowMs };
    }
    const match = matchSnap.data() as MatchDocument;
    if (match.status !== "active" || match.settledAt != null) {
      return { active: false, action: "terminal", serverNowMs };
    }

    const slot: 1 | 2 | null =
      match.player1Uid === uid ? 1 : match.player2Uid === uid ? 2 : null;
    if (slot == null) {
      throw new HttpsError("permission-denied", "Not a match participant.");
    }

    const seenField = slot === 1 ? "p1LastSeenAt" : "p2LastSeenAt";
    const res = await resolveMatchDeadlinesInTx({
      tx,
      matchId,
      match,
      serverNowMs,
      callerSeenOverrideSlot: slot,
      wakeRespondentSlot: slot,
    });
    deferredTask = res.deferredTask ?? null;

    const settledNow =
      res.action === "terminal" ||
      res.action === "ko_settled" ||
      res.action === "disconnect_settled" ||
      res.action === "dual_disconnect_settled" ||
      res.action === "disputed_settled";

    if (settledNow) {
      return { active: false, action: res.action, serverNowMs };
    }

    const p1SeenMs =
      slot === 1 ? serverNowMs : computeEffectiveSeenMs(match, 1);
    const p2SeenMs =
      slot === 2 ? serverNowMs : computeEffectiveSeenMs(match, 2);

    const nextDeadlineAt =
      res.action === "noop" || res.action === "refreshed_deadline"
        ? computeNextDeadlineTimestamp(match, {
            p1LastSeenMs: p1SeenMs,
            p2LastSeenMs: p2SeenMs,
          })
        : undefined;

    tx.set(
      matchRef,
      {
        [seenField]: FieldValue.serverTimestamp(),
        ...(nextDeadlineAt !== undefined ? { nextDeadlineAt } : {}),
        updatedAt: FieldValue.serverTimestamp(),
      },
      { merge: true }
    );

    return { active: true, action: res.action, serverNowMs };
  });

  if (deferredTask) {
    await enqueueKoTask(deferredTask);
  }

  return result;
}

export async function reportRoundKoForUid(
  uid: string,
  input: {
    matchId?: unknown;
    roundNumber?: unknown;
    claim?: unknown;
  }
): Promise<{
  status: string;
  waitMs?: number;
  retryAfterMs?: number;
  roundNumber?: number;
}> {
  const matchId = assertValidDocId(input.matchId, "matchId");
  const roundNumber = Number(input.roundNumber);
  if (!Number.isInteger(roundNumber) || roundNumber < 1 || roundNumber > 3) {
    throw new HttpsError("invalid-argument", "Invalid roundNumber.");
  }

  const claim = input.claim as KoClaimValue;
  if (
    claim !== "SELF_KO" &&
    claim !== "OPPONENT_KO_CLAIMED" &&
    claim !== "ALIVE"
  ) {
    throw new HttpsError(
      "invalid-argument",
      "claim must be SELF_KO, OPPONENT_KO_CLAIMED, or ALIVE."
    );
  }

  const db = getDb();
  const matchRef = db.collection("matches").doc(matchId);
  let taskToEnqueue: DeferredEnqueueTask | null = null;

  const outcome = await db.runTransaction(async (tx) => {
    const matchSnap = await tx.get(matchRef);
    if (!matchSnap.exists) {
      throw new HttpsError("not-found", "Match not found.");
    }
    const match = matchSnap.data() as MatchDocument;
    if (match.status !== "active" || match.settledAt != null) {
      return { status: "already_finished" };
    }

    const slot: 1 | 2 | null =
      match.player1Uid === uid ? 1 : match.player2Uid === uid ? 2 : null;
    if (slot == null) {
      throw new HttpsError("permission-denied", "Not a match participant.");
    }
    if (!match.player2Uid) {
      throw new HttpsError("failed-precondition", "Opponent has not joined.");
    }

    const serverNowMs = Timestamp.now().toMillis();

    // Run priority deadline sweep first (handles overdue prior deadlines or disconnects)
    const preRes = await resolveMatchDeadlinesInTx({
      tx,
      matchId,
      match,
      serverNowMs,
      callerSeenOverrideSlot: slot,
      wakeRespondentSlot: claim === "ALIVE" ? slot : undefined,
    });

    if (
      preRes.action === "terminal" ||
      preRes.action === "ko_settled" ||
      preRes.action === "round_advanced" ||
      preRes.action === "disconnect_settled" ||
      preRes.action === "dual_disconnect_settled" ||
      preRes.action === "disputed_settled"
    ) {
      if (preRes.deferredTask) {
        taskToEnqueue = preRes.deferredTask;
      }
      return { status: "resolved_by_precedence" };
    }

    if (match.roundNumber !== roundNumber) {
      return {
        status: "stale_round",
        roundNumber: match.roundNumber,
      };
    }

    // Fight-start floor guard (9_000ms R1, 7_050ms R2/R3); ALIVE ack allowed anytime during active dispute
    if (claim !== "ALIVE") {
      const roundAnchorMs = getRoundAnchorMs(match, roundNumber);
      const { koFloorMs } = roundFloorMs(roundNumber);
      if (roundAnchorMs == null || serverNowMs - roundAnchorMs < koFloorMs) {
        throw new HttpsError(
          "failed-precondition",
          "KO_FLOOR_NOT_MET"
        );
      }
    }

    const currentEpoch = match.koEpoch ?? 1;
    const existingClaims: KoClaimsDoc =
      match.koClaims && match.koClaims.round === roundNumber
        ? { ...match.koClaims }
        : { round: roundNumber, koEpoch: currentEpoch };

    const seenField = slot === 1 ? "p1LastSeenAt" : "p2LastSeenAt";
    if (slot === 1) {
      existingClaims.p1Claim = claim;
      existingClaims.p1At = Timestamp.fromMillis(serverNowMs);
    } else {
      existingClaims.p2Claim = claim;
      existingClaims.p2At = Timestamp.fromMillis(serverNowMs);
    }

    const p1C = existingClaims.p1Claim;
    const p2C = existingClaims.p2Claim;

    // 1. Immediate Mutual Agreement or Mutual Victory Conflict
    if (
      (p1C === "SELF_KO" && p2C === "SELF_KO") ||
      (p1C === "SELF_KO" && p2C === "OPPONENT_KO_CLAIMED") ||
      (p2C === "SELF_KO" && p1C === "OPPONENT_KO_CLAIMED") ||
      (p1C === "OPPONENT_KO_CLAIMED" && p2C === "OPPONENT_KO_CLAIMED")
    ) {
      const reads = await readSettlementDependenciesTx(
        tx,
        matchId,
        match.player1Uid,
        match.player2Uid
      );

      if (p1C === "OPPONENT_KO_CLAIMED" && p2C === "OPPONENT_KO_CLAIMED") {
        const claimantUid =
          existingClaims.initiatorSlot === 2
            ? match.player2Uid
            : match.player1Uid;
        const respondentUid =
          claimantUid === match.player1Uid
            ? match.player2Uid
            : match.player1Uid;
        settleMatchInTx({
          tx,
          matchId,
          match,
          reads,
          winnerUid: null,
          finishReason: "disputed",
          p1RoundWins: match.p1RoundWins,
          p2RoundWins: match.p2RoundWins,
          roundNumber,
          lastRoundOutcome: null,
          serverNowMs,
          disputeContext: {
            subType: "MUTUAL_VICTORY_CLAIM",
            claimantUid,
            respondentUid,
          },
          extraMatchFields: { [seenField]: FieldValue.serverTimestamp() },
        });
        return { status: "disputed" };
      }

      const roundWinner =
        p1C === "SELF_KO" && p2C === "SELF_KO"
          ? "tie"
          : p1C === "SELF_KO"
            ? "p2"
            : "p1";

      const tr = transitionRoundOrSettleTx({
        tx,
        matchId,
        match,
        reads,
        roundWinner,
        cause: "ko",
        serverNowMs,
      });
      tx.set(
        matchRef,
        { [seenField]: FieldValue.serverTimestamp() },
        { merge: true }
      );
      return {
        status: tr.settled ? "match_settled" : "round_advanced",
        roundNumber: tr.transition.nextRoundNumber,
      };
    }

    // 2. Single SELF_KO without opponent claim yet -> open 1.2s SYNC_WINDOW
    const otherC = slot === 1 ? p2C : p1C;
    if (claim === "SELF_KO" && otherC == null) {
      const syncDeadlineMs = serverNowMs + SYNC_WINDOW_MS;
      const syncTaskKey = buildSyncTaskKey(matchId, roundNumber, currentEpoch);
      const nextDeadlineAt = computeNextDeadlineTimestamp(match, {
        syncDeadlineMs,
        ...(slot === 1
          ? { p1LastSeenMs: serverNowMs }
          : { p2LastSeenMs: serverNowMs }),
      });

      const updatedClaims: KoClaimsDoc = {
        ...existingClaims,
        koEpoch: currentEpoch,
        phase: "SYNC_WINDOW",
        firstClaimAt:
          existingClaims.firstClaimAt ?? Timestamp.fromMillis(serverNowMs),
        syncDeadlineAt: Timestamp.fromMillis(syncDeadlineMs),
        syncTaskKey,
        initiatorSlot: existingClaims.initiatorSlot ?? slot,
        dispatchStatus: "PENDING_ENQUEUE",
      };

      tx.set(
        matchRef,
        {
          [seenField]: FieldValue.serverTimestamp(),
          koClaims: updatedClaims,
          nextDeadlineAt,
          updatedAt: FieldValue.serverTimestamp(),
        },
        { merge: true }
      );

      taskToEnqueue = {
        payload: { matchId, round: roundNumber, koEpoch: currentEpoch, kind: "sync" },
        taskKey: syncTaskKey,
        scheduleMs: syncDeadlineMs,
      };

      return { status: "ko_pending_sync", waitMs: SYNC_WINDOW_MS };
    }

    // 3. Single OPPONENT_KO_CLAIMED (or ALIVE ack on existing dispute) -> 6.0s DISPUTE_WINDOW
    if (claim === "OPPONENT_KO_CLAIMED" || (claim === "ALIVE" && otherC === "OPPONENT_KO_CLAIMED")) {
      const disputeStartedMs =
        existingClaims.disputeStartedAt?.toMillis?.() ?? serverNowMs;
      const existingDispMs =
        existingClaims.disputeDeadlineAt?.toMillis?.() ?? 0;
      const disputeDeadlineMs =
        claim === "OPPONENT_KO_CLAIMED"
          ? existingDispMs > 0
            ? existingDispMs
            : serverNowMs + DISPUTE_WINDOW_MS
          : Math.max(existingDispMs, serverNowMs + 1_500);

      const needNewTask = existingDispMs === 0 || existingClaims.phase === "AWAITING_DISCONNECT_OR_ACK";
      const nextEpoch = needNewTask ? currentEpoch + (existingClaims.phase === "AWAITING_DISCONNECT_OR_ACK" ? 1 : 0) : currentEpoch;
      const disputeTaskKey =
        existingClaims.disputeTaskKey && !needNewTask
          ? existingClaims.disputeTaskKey
          : buildDisputeTaskKey(matchId, roundNumber, nextEpoch);

      const nextDeadlineAt = computeNextDeadlineTimestamp(match, {
        disputeDeadlineMs,
        ...(slot === 1
          ? { p1LastSeenMs: serverNowMs }
          : { p2LastSeenMs: serverNowMs }),
      });

      const updatedClaims: KoClaimsDoc = {
        ...existingClaims,
        koEpoch: nextEpoch,
        phase: "DISPUTE_WINDOW",
        firstClaimAt:
          existingClaims.firstClaimAt ?? Timestamp.fromMillis(serverNowMs),
        disputeStartedAt: Timestamp.fromMillis(disputeStartedMs),
        disputeDeadlineAt: Timestamp.fromMillis(disputeDeadlineMs),
        disputeTaskKey,
        initiatorSlot: existingClaims.initiatorSlot ?? (claim === "OPPONENT_KO_CLAIMED" ? slot : slot === 1 ? 2 : 1),
        dispatchStatus: needNewTask
          ? "PENDING_ENQUEUE"
          : existingClaims.dispatchStatus ?? "PENDING_ENQUEUE",
      };

      tx.set(
        matchRef,
        {
          [seenField]: FieldValue.serverTimestamp(),
          koEpoch: nextEpoch,
          koClaims: updatedClaims,
          nextDeadlineAt,
          updatedAt: FieldValue.serverTimestamp(),
        },
        { merge: true }
      );

      if (needNewTask) {
        taskToEnqueue = {
          payload: { matchId, round: roundNumber, koEpoch: nextEpoch, kind: "dispute" },
          taskKey: disputeTaskKey,
          scheduleMs: disputeDeadlineMs,
        };
      }

      return {
        status: claim === "ALIVE" ? "dispute_acknowledged" : "dispute_pending",
        retryAfterMs: Math.max(0, disputeDeadlineMs - serverNowMs),
      };
    }

    // Benign ALIVE without active dispute
    tx.set(
      matchRef,
      {
        [seenField]: FieldValue.serverTimestamp(),
        updatedAt: FieldValue.serverTimestamp(),
      },
      { merge: true }
    );
    return { status: "recorded" };
  });

  if (taskToEnqueue) {
    await enqueueKoTask(taskToEnqueue);
  }

  return outcome;
}

export async function claimTimeOverForUid(
  uid: string,
  input: { matchId?: unknown; roundNumber?: unknown }
): Promise<{
  status: string;
  remainingMs?: number;
  retryAfterMs?: number;
  roundNumber?: number;
}> {
  const matchId = assertValidDocId(input.matchId, "matchId");
  const requestedRound =
    input.roundNumber !== undefined ? Number(input.roundNumber) : undefined;

  const db = getDb();
  const matchRef = db.collection("matches").doc(matchId);
  let deferredTask: DeferredEnqueueTask | null = null;

  const result = await db.runTransaction(async (tx) => {
    const matchSnap = await tx.get(matchRef);
    if (!matchSnap.exists) {
      throw new HttpsError("not-found", "Match not found.");
    }
    const match = matchSnap.data() as MatchDocument;
    if (match.status !== "active" || match.settledAt != null) {
      return { status: "already_finished" };
    }

    const slot: 1 | 2 | null =
      match.player1Uid === uid ? 1 : match.player2Uid === uid ? 2 : null;
    if (slot == null) {
      throw new HttpsError("permission-denied", "Not a match participant.");
    }

    const serverNowMs = Timestamp.now().toMillis();

    // Priority check first: pending overdue SELF_KO or disconnect beats time_over!
    const preRes = await resolveMatchDeadlinesInTx({
      tx,
      matchId,
      match,
      serverNowMs,
      callerSeenOverrideSlot: slot,
    });
    deferredTask = preRes.deferredTask ?? null;

    if (
      preRes.action === "terminal" ||
      preRes.action === "ko_settled" ||
      preRes.action === "round_advanced" ||
      preRes.action === "disconnect_settled" ||
      preRes.action === "dual_disconnect_settled" ||
      preRes.action === "disputed_settled"
    ) {
      return { status: "resolved_by_precedence" };
    }

    if (requestedRound !== undefined && requestedRound !== match.roundNumber) {
      return { status: "stale_round", roundNumber: match.roundNumber };
    }

    // If an open KO/dispute claim is still pending inside its grace window, defer to KO resolution!
    if (match.koClaims && match.koClaims.round === match.roundNumber) {
      return { status: "ko_resolution_pending", retryAfterMs: 1_500 };
    }

    const roundAnchorMs = getRoundAnchorMs(match, match.roundNumber);
    const { timeOverFloorMs } = roundFloorMs(match.roundNumber);
    if (roundAnchorMs == null) {
      return { status: "timer_pending", remainingMs: timeOverFloorMs };
    }
    const elapsedMs = serverNowMs - roundAnchorMs;
    if (elapsedMs < timeOverFloorMs) {
      return {
        status: "timer_pending",
        remainingMs: timeOverFloorMs - elapsedMs,
      };
    }

    const reads = await readSettlementDependenciesTx(
      tx,
      matchId,
      match.player1Uid,
      match.player2Uid
    );

    // Blocker B Safe Legacy maxHp Check: NEVER infer hpLevel from damaged p*Hp!
    const isMissingMaxHp =
      match.schemaVersion !== 2 ||
      typeof match.p1MaxHp !== "number" ||
      match.p1MaxHp <= 0 ||
      typeof match.p2MaxHp !== "number" ||
      match.p2MaxHp <= 0;

    let roundWinner: "p1" | "p2" | "tie";

    if (isMissingMaxHp) {
      logStructuredWarning("MISSING_SERVER_MAXHP", {
        matchId,
        mode: match.mode,
        schemaVersion: match.schemaVersion ?? null,
      });

      if (match.mode === "ranked") {
        // Ranked refuses percentage win from untrusted current HP
        settleMatchInTx({
          tx,
          matchId,
          match,
          reads,
          winnerUid: null,
          finishReason: "draw",
          p1RoundWins: match.p1RoundWins,
          p2RoundWins: match.p2RoundWins,
          roundNumber: match.roundNumber,
          lastRoundOutcome: "time_over_tie",
          serverNowMs,
        });
        return { status: "legacy_ranked_draw" };
      }

      const p1Base =
        ANIMAL_CATALOG[
          isValidAnimalId(match.player1Animal) ? match.player1Animal : "LION"
        ].baseHp;
      const p2Base =
        ANIMAL_CATALOG[
          isValidAnimalId(match.player2Animal) ? match.player2Animal : "TIGER"
        ].baseHp;
      if (match.p1Hp > p1Base || match.p2Hp > p2Base) {
        roundWinner = "tie";
      } else {
        const lhs = BigInt(Math.max(0, Math.trunc(match.p1Hp))) * BigInt(p2Base);
        const rhs = BigInt(Math.max(0, Math.trunc(match.p2Hp))) * BigInt(p1Base);
        roundWinner = lhs > rhs ? "p1" : rhs > lhs ? "p2" : "tie";
      }
    } else {
      // Exact cross-multiplied integer rational comparison: (p1Hp / p1MaxHp) vs (p2Hp / p2MaxHp)
      const p1Hp = Math.max(0, Math.min(match.p1MaxHp!, Math.trunc(match.p1Hp)));
      const p2Hp = Math.max(0, Math.min(match.p2MaxHp!, Math.trunc(match.p2Hp)));
      const lhs = BigInt(p1Hp) * BigInt(match.p2MaxHp!);
      const rhs = BigInt(p2Hp) * BigInt(match.p1MaxHp!);
      roundWinner = lhs > rhs ? "p1" : rhs > lhs ? "p2" : "tie";
    }

    const tr = transitionRoundOrSettleTx({
      tx,
      matchId,
      match,
      reads,
      roundWinner,
      cause: "time_over",
      serverNowMs,
    });

    return {
      status: tr.settled ? "match_settled" : "round_advanced",
      roundNumber: tr.transition.nextRoundNumber,
    };
  });

  if (deferredTask) {
    await enqueueKoTask(deferredTask);
  }

  return result;
}

export async function claimOpponentDisconnectForUid(
  uid: string,
  rawMatchId: unknown
): Promise<{
  status: "settled" | "still_connected" | "already_finished";
  remainingGraceMs?: number;
}> {
  const matchId = assertValidDocId(rawMatchId, "matchId");
  const db = getDb();
  const matchRef = db.collection("matches").doc(matchId);
  let deferredTask: DeferredEnqueueTask | null = null;

  const outcome = await db.runTransaction(async (tx) => {
    const matchSnap = await tx.get(matchRef);
    if (!matchSnap.exists) {
      throw new HttpsError("not-found", "Match not found.");
    }
    const match = matchSnap.data() as MatchDocument;
    if (match.status !== "active" || match.settledAt != null) {
      return { status: "already_finished" as const };
    }

    const slot: 1 | 2 | null =
      match.player1Uid === uid ? 1 : match.player2Uid === uid ? 2 : null;
    if (slot == null) {
      throw new HttpsError("permission-denied", "Not a match participant.");
    }

    const serverNowMs = Timestamp.now().toMillis();
    const res = await resolveMatchDeadlinesInTx({
      tx,
      matchId,
      match,
      serverNowMs,
      callerSeenOverrideSlot: slot,
    });
    deferredTask = res.deferredTask ?? null;

    if (
      res.action === "disconnect_settled" ||
      res.action === "dual_disconnect_settled" ||
      res.action === "ko_settled" ||
      res.action === "disputed_settled"
    ) {
      return { status: "settled" as const };
    }

    const oppSlot: 1 | 2 = slot === 1 ? 2 : 1;
    const oppSeenMs = computeEffectiveSeenMs(match, oppSlot);
    const thresh = disconnectThresholdMs(match);
    const remainingGraceMs = Math.max(0, oppSeenMs + thresh - serverNowMs);
    const seenField = slot === 1 ? "p1LastSeenAt" : "p2LastSeenAt";

    tx.set(
      matchRef,
      {
        [seenField]: FieldValue.serverTimestamp(),
        updatedAt: FieldValue.serverTimestamp(),
      },
      { merge: true }
    );

    return {
      status: "still_connected" as const,
      remainingGraceMs,
    };
  });

  if (deferredTask) {
    await enqueueKoTask(deferredTask);
  }

  return outcome;
}

export async function forfeitMatchForUid(
  uid: string,
  rawMatchId: unknown
): Promise<{ forfeited: boolean; winnerUid: string | null }> {
  const matchId = assertValidDocId(rawMatchId, "matchId");
  const db = getDb();
  const matchRef = db.collection("matches").doc(matchId);

  return db.runTransaction(async (tx) => {
    const matchSnap = await tx.get(matchRef);
    if (!matchSnap.exists) {
      throw new HttpsError("not-found", "Match not found.");
    }
    const match = matchSnap.data() as MatchDocument;
    if (match.status !== "active" || match.settledAt != null) {
      return { forfeited: false, winnerUid: match.winnerUid ?? null };
    }

    const slot: 1 | 2 | null =
      match.player1Uid === uid ? 1 : match.player2Uid === uid ? 2 : null;
    if (slot == null) {
      throw new HttpsError("permission-denied", "Not a match participant.");
    }

    const oppUid = slot === 1 ? match.player2Uid ?? null : match.player1Uid;
    const reads = await readSettlementDependenciesTx(
      tx,
      matchId,
      match.player1Uid,
      match.player2Uid
    );

    const nextP1Wins = slot === 1 ? match.p1RoundWins : 2;
    const nextP2Wins = slot === 2 ? match.p2RoundWins : 2;

    settleMatchInTx({
      tx,
      matchId,
      match,
      reads,
      winnerUid: oppUid,
      finishReason: "forfeit",
      p1RoundWins: nextP1Wins,
      p2RoundWins: nextP2Wins,
      roundNumber: match.roundNumber,
      lastRoundOutcome: null,
      serverNowMs: Timestamp.now().toMillis(),
    });

    return { forfeited: true, winnerUid: oppUid };
  });
}

export const aboGetActiveMatch = onCall(callableOptions(), async (request) => {
  logAppCheckTelemetry("aboGetActiveMatch", request);
  const uid = requireAuthUid(request);
  return getActiveMatchForUid(uid);
});

export const aboAcquireMatchSessionEpoch = onCall(
  callableOptions(),
  async (request) => {
    logAppCheckTelemetry("aboAcquireMatchSessionEpoch", request);
    const uid = requireAuthUid(request);
    const data = (request.data ?? {}) as Record<string, unknown>;
    return acquireMatchSessionEpochForUid(uid, data.matchId);
  }
);

export const aboMarkPlayerReady = onCall(callableOptions(), async (request) => {
  logAppCheckTelemetry("aboMarkPlayerReady", request);
  const uid = requireAuthUid(request);
  const data = (request.data ?? {}) as Record<string, unknown>;
  return markPlayerReadyForUid(uid, data.matchId);
});

export const aboHeartbeat = onCall(callableOptions(), async (request) => {
  logAppCheckTelemetry("aboHeartbeat", request);
  const uid = requireAuthUid(request);
  const data = (request.data ?? {}) as Record<string, unknown>;
  return heartbeatForUid(uid, data.matchId);
});

export const aboReportRoundKo = onCall(callableOptions(), async (request) => {
  logAppCheckTelemetry("aboReportRoundKo", request);
  const uid = requireAuthUid(request);
  const data = (request.data ?? {}) as Record<string, unknown>;
  return reportRoundKoForUid(uid, {
    matchId: data.matchId,
    roundNumber: data.roundNumber,
    claim: data.claim,
  });
});

export const aboClaimTimeOver = onCall(callableOptions(), async (request) => {
  logAppCheckTelemetry("aboClaimTimeOver", request);
  const uid = requireAuthUid(request);
  const data = (request.data ?? {}) as Record<string, unknown>;
  return claimTimeOverForUid(uid, {
    matchId: data.matchId,
    roundNumber: data.roundNumber,
  });
});

export const aboClaimOpponentDisconnect = onCall(
  callableOptions(),
  async (request) => {
    logAppCheckTelemetry("aboClaimOpponentDisconnect", request);
    const uid = requireAuthUid(request);
    const data = (request.data ?? {}) as Record<string, unknown>;
    return claimOpponentDisconnectForUid(uid, data.matchId);
  }
);

export const aboForfeitMatch = onCall(callableOptions(), async (request) => {
  logAppCheckTelemetry("aboForfeitMatch", request);
  const uid = requireAuthUid(request);
  const data = (request.data ?? {}) as Record<string, unknown>;
  return forfeitMatchForUid(uid, data.matchId);
});
