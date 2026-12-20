import { FieldValue, Timestamp, Transaction } from "firebase-admin/firestore";
import { getDb } from "../config/firebase.js";
import type { KoClaimsDoc, KoTaskPayload, MatchDocument } from "../types.js";
import {
  computeEffectiveSeenMs,
  computeNextDeadlineTimestamp,
  disconnectThresholdMs,
  readSettlementDependenciesTx,
  settleMatchInTx,
  transitionRoundOrSettleTx,
} from "./settlement.js";

export interface DeferredEnqueueTask {
  payload: KoTaskPayload;
  taskKey: string;
  scheduleMs: number;
}

export interface ResolutionTxResult {
  action:
    | "noop"
    | "terminal"
    | "ko_settled"
    | "round_advanced"
    | "disconnect_settled"
    | "dual_disconnect_settled"
    | "disputed_settled"
    | "deferred_to_disconnect"
    | "rearmed_dispute_wakeup"
    | "refreshed_deadline";
  deferredTask?: DeferredEnqueueTask | null;
}

export function buildSyncTaskKey(
  matchId: string,
  round: number,
  koEpoch: number
): string {
  return `abo-kosync-${matchId}-r${round}-e${koEpoch}`;
}

export function buildDisputeTaskKey(
  matchId: string,
  round: number,
  koEpoch: number
): string {
  return `abo-kodisp-${matchId}-r${round}-e${koEpoch}`;
}

/**
 * Canonical 7-Step Deadline & Precedence Evaluator (Step 7A §2.4 + Step 7B + Step 7C §3.3 + Step 7D §4.1).
 * Must be called inside db.runTransaction after matchSnap (and optional deps) are read, BEFORE any writes.
 */
export async function resolveMatchDeadlinesInTx(params: {
  tx: Transaction;
  matchId: string;
  match: MatchDocument;
  serverNowMs: number;
  callerSeenOverrideSlot?: 1 | 2;
  wakeRespondentSlot?: 1 | 2;
}): Promise<ResolutionTxResult> {
  const {
    tx,
    matchId,
    match,
    serverNowMs,
    callerSeenOverrideSlot,
    wakeRespondentSlot,
  } = params;

  const db = getDb();
  const matchRef = db.collection("matches").doc(matchId);

  // Step 1: Terminal Guard
  if (match.status !== "active" || match.settledAt != null) {
    return { action: "terminal" };
  }

  const p1Uid = match.player1Uid;
  const p2Uid = match.player2Uid ?? "";
  if (!p2Uid) {
    return { action: "noop" };
  }

  const thresh = disconnectThresholdMs(match);
  const p1SeenMs =
    callerSeenOverrideSlot === 1
      ? serverNowMs
      : computeEffectiveSeenMs(match, 1);
  const p2SeenMs =
    callerSeenOverrideSlot === 2
      ? serverNowMs
      : computeEffectiveSeenMs(match, 2);

  const p1DisconnectAt = p1SeenMs > 0 ? p1SeenMs + thresh : Number.MAX_SAFE_INTEGER;
  const p2DisconnectAt = p2SeenMs > 0 ? p2SeenMs + thresh : Number.MAX_SAFE_INTEGER;
  const p1Offline = p1SeenMs > 0 && serverNowMs >= p1DisconnectAt;
  const p2Offline = p2SeenMs > 0 && serverNowMs >= p2DisconnectAt;

  const koClaims: KoClaimsDoc | null =
    match.koClaims && match.koClaims.round === match.roundNumber
      ? match.koClaims
      : null;

  const p1Claim = koClaims?.p1Claim;
  const p2Claim = koClaims?.p2Claim;
  const currentKoEpoch = match.koEpoch ?? 1;

  // Determine whether there is an overdue single SELF_KO
  const singleSelfKoSlot: 1 | 2 | null =
    koClaims && p1Claim === "SELF_KO" && p2Claim == null
      ? 1
      : koClaims && p2Claim === "SELF_KO" && p1Claim == null
        ? 2
        : null;
  const syncDeadlineMs = koClaims?.syncDeadlineAt?.toMillis?.() ?? null;
  const syncOverdue =
    singleSelfKoSlot != null &&
    syncDeadlineMs != null &&
    serverNowMs >= syncDeadlineMs;

  // Determine action flags upfront so reads happen strictly before writes
  const mutualAgreement =
    (p1Claim === "SELF_KO" && p2Claim === "SELF_KO") ||
    (p1Claim === "SELF_KO" && p2Claim === "OPPONENT_KO_CLAIMED") ||
    (p2Claim === "SELF_KO" && p1Claim === "OPPONENT_KO_CLAIMED") ||
    (p1Claim === "OPPONENT_KO_CLAIMED" && p2Claim === "OPPONENT_KO_CLAIMED");

  const disputeDeadlineMs = koClaims?.disputeDeadlineAt?.toMillis?.() ?? null;
  const disputeExpired =
    koClaims != null &&
    disputeDeadlineMs != null &&
    serverNowMs >= disputeDeadlineMs &&
    !mutualAgreement;

  const needsSettlementRead =
    syncOverdue || p1Offline || p2Offline || mutualAgreement || disputeExpired;

  const reads = needsSettlementRead
    ? await readSettlementDependenciesTx(tx, matchId, p1Uid, p2Uid)
    : null;

  // Step 2: Overdue Single-SELF_KO Chronological Tie-Break (Step 7C §3.3 & Step 7D §4.1)
  if (syncOverdue && reads && singleSelfKoSlot != null && syncDeadlineMs != null) {
    const oppDisconnectAt =
      singleSelfKoSlot === 1 ? p2DisconnectAt : p1DisconnectAt;
    const oppDisconnectedBeforeSyncExpired = oppDisconnectAt < syncDeadlineMs;
    const loserDisconnectedBeforeSyncExpired =
      (singleSelfKoSlot === 1 ? p1DisconnectAt : p2DisconnectAt) < syncDeadlineMs;

    if (!oppDisconnectedBeforeSyncExpired && !loserDisconnectedBeforeSyncExpired) {
      const roundWinner = singleSelfKoSlot === 1 ? "p2" : "p1";
      const res = transitionRoundOrSettleTx({
        tx,
        matchId,
        match,
        reads,
        roundWinner,
        cause: "ko",
        serverNowMs,
      });
      return {
        action: res.settled ? "ko_settled" : "round_advanced",
      };
    }
  }

  // Step 3: Dual-Disconnect Check
  if (p1Offline && p2Offline && reads) {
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
      lastRoundOutcome: "dual_disconnect",
      serverNowMs,
      bothDisconnected: true,
    });
    return { action: "dual_disconnect_settled" };
  }

  // Step 4: Single-Player Disconnect Check (Precedes any open dispute!)
  if ((p1Offline || p2Offline) && reads) {
    const winnerUid = p1Offline ? p2Uid : p1Uid;
    const nextP1Wins = p1Offline ? match.p1RoundWins : 2;
    const nextP2Wins = p2Offline ? match.p2RoundWins : 2;
    settleMatchInTx({
      tx,
      matchId,
      match,
      reads,
      winnerUid,
      finishReason: "disconnect",
      p1RoundWins: nextP1Wins,
      p2RoundWins: nextP2Wins,
      roundNumber: match.roundNumber,
      lastRoundOutcome: null,
      serverNowMs,
    });
    return { action: "disconnect_settled" };
  }

  // Step 5: Mutual KO Agreement Check
  if (mutualAgreement && reads) {
    if (p1Claim === "SELF_KO" && p2Claim === "SELF_KO") {
      const res = transitionRoundOrSettleTx({
        tx,
        matchId,
        match,
        reads,
        roundWinner: "tie",
        cause: "ko",
        serverNowMs,
      });
      return { action: res.settled ? "ko_settled" : "round_advanced" };
    }
    if (p1Claim === "SELF_KO" && p2Claim === "OPPONENT_KO_CLAIMED") {
      const res = transitionRoundOrSettleTx({
        tx,
        matchId,
        match,
        reads,
        roundWinner: "p2",
        cause: "ko",
        serverNowMs,
      });
      return { action: res.settled ? "ko_settled" : "round_advanced" };
    }
    if (p2Claim === "SELF_KO" && p1Claim === "OPPONENT_KO_CLAIMED") {
      const res = transitionRoundOrSettleTx({
        tx,
        matchId,
        match,
        reads,
        roundWinner: "p1",
        cause: "ko",
        serverNowMs,
      });
      return { action: res.settled ? "ko_settled" : "round_advanced" };
    }
    // Both claimed victory -> immediate disputed
    const claimantUid =
      koClaims?.initiatorSlot === 2 ? p2Uid : p1Uid;
    const respondentUid = claimantUid === p1Uid ? p2Uid : p1Uid;
    settleMatchInTx({
      tx,
      matchId,
      match,
      reads,
      winnerUid: null,
      finishReason: "disputed",
      p1RoundWins: match.p1RoundWins,
      p2RoundWins: match.p2RoundWins,
      roundNumber: match.roundNumber,
      lastRoundOutcome: null,
      serverNowMs,
      disputeContext: {
        subType: "MUTUAL_VICTORY_CLAIM",
        claimantUid,
        respondentUid,
      },
    });
    return { action: "disputed_settled" };
  }

  // Step 5B: Respondent Wakeup During AWAITING_DISCONNECT_OR_ACK (Step 7B §3)
  if (
    wakeRespondentSlot != null &&
    koClaims != null &&
    koClaims.phase === "AWAITING_DISCONNECT_OR_ACK"
  ) {
    const claimantSlot: 1 | 2 =
      koClaims.initiatorSlot ??
      (p1Claim === "OPPONENT_KO_CLAIMED" ? 1 : 2);
    if (wakeRespondentSlot !== claimantSlot) {
      const existingDispMs = koClaims.disputeDeadlineAt?.toMillis?.() ?? 0;
      const nextDispMs = Math.max(existingDispMs, serverNowMs + 1_500);
      const nextKoEpoch = currentKoEpoch + 1;
      const nextTaskKey = buildDisputeTaskKey(
        matchId,
        match.roundNumber,
        nextKoEpoch
      );
      const nextDeadlineAt = computeNextDeadlineTimestamp(match, {
        disputeDeadlineMs: nextDispMs,
        p1LastSeenMs: p1SeenMs,
        p2LastSeenMs: p2SeenMs,
      });

      tx.set(
        matchRef,
        {
          koEpoch: nextKoEpoch,
          koClaims: {
            ...koClaims,
            koEpoch: nextKoEpoch,
            phase: "DISPUTE_WINDOW",
            disputeDeadlineAt: Timestamp.fromMillis(nextDispMs),
            disputeTaskKey: nextTaskKey,
            dispatchStatus: "PENDING_ENQUEUE",
          },
          nextDeadlineAt,
          updatedAt: FieldValue.serverTimestamp(),
        },
        { merge: true }
      );

      return {
        action: "rearmed_dispute_wakeup",
        deferredTask: {
          kind: "dispute",
          payload: {
            matchId,
            round: match.roundNumber,
            koEpoch: nextKoEpoch,
            kind: "dispute",
          },
          taskKey: nextTaskKey,
          scheduleMs: nextDispMs,
        } as unknown as DeferredEnqueueTask,
      };
    }
  }

  // Step 6: Dispute Deadline Evaluation (6.0s window expired)
  if (disputeExpired && koClaims && reads) {
    const claimantSlot: 1 | 2 =
      koClaims.initiatorSlot ??
      (p1Claim === "OPPONENT_KO_CLAIMED" ? 1 : 2);
    const oppSlot: 1 | 2 = claimantSlot === 1 ? 2 : 1;
    const oppClaim = oppSlot === 1 ? p1Claim : p2Claim;
    const oppSeenMs = oppSlot === 1 ? p1SeenMs : p2SeenMs;
    const disputeStartedMs = koClaims.disputeStartedAt?.toMillis?.() ?? 0;

    const postClaimActive =
      oppClaim === "ALIVE" ||
      (disputeStartedMs > 0 && oppSeenMs >= disputeStartedMs + 1_500);

    const claimantUid = claimantSlot === 1 ? p1Uid : p2Uid;
    const respondentUid = oppSlot === 1 ? p1Uid : p2Uid;

    if (postClaimActive) {
      settleMatchInTx({
        tx,
        matchId,
        match,
        reads,
        winnerUid: null,
        finishReason: "disputed",
        p1RoundWins: match.p1RoundWins,
        p2RoundWins: match.p2RoundWins,
        roundNumber: match.roundNumber,
        lastRoundOutcome: null,
        serverNowMs,
        disputeContext: {
          subType:
            oppClaim === "ALIVE"
              ? "CLAIMANT_VS_ACTIVE_ALIVE_OPP"
              : "UNCORROBORATED_CLAIMANT_SILENT_OPP",
          claimantUid,
          respondentUid,
        },
      });
      return { action: "disputed_settled" };
    }

    // Silent respondent: DO NOT settle 'disputed' before disconnect threshold!
    const disconnectTargetMs = oppSeenMs + thresh;
    const nextKoEpoch = currentKoEpoch + 1;
    const nextTaskKey = buildDisputeTaskKey(
      matchId,
      match.roundNumber,
      nextKoEpoch
    );
    const nextDeadlineAt = computeNextDeadlineTimestamp(match, {
      disputeDeadlineMs: null,
      awaitingDisconnectMs: disconnectTargetMs,
      p1LastSeenMs: p1SeenMs,
      p2LastSeenMs: p2SeenMs,
    });

    tx.set(
      matchRef,
      {
        koEpoch: nextKoEpoch,
        koClaims: {
          ...koClaims,
          koEpoch: nextKoEpoch,
          phase: "AWAITING_DISCONNECT_OR_ACK",
          disputeDeadlineAt: null,
          disputeTaskKey: nextTaskKey,
          dispatchStatus: "PENDING_ENQUEUE",
        },
        nextDeadlineAt,
        updatedAt: FieldValue.serverTimestamp(),
      },
      { merge: true }
    );

    return {
      action: "deferred_to_disconnect",
      deferredTask: {
        payload: {
          matchId,
          round: match.roundNumber,
          koEpoch: nextKoEpoch,
          kind: "dispute",
        },
        taskKey: nextTaskKey,
        scheduleMs: disconnectTargetMs,
      },
    };
  }

  // Refresh nextDeadlineAt if it lapsed because of direct client slot p*LastSeenAt syncs
  const existingNextMs = match.nextDeadlineAt?.toMillis?.() ?? null;
  if (existingNextMs != null && existingNextMs <= serverNowMs) {
    const refreshed = computeNextDeadlineTimestamp(match, {
      p1LastSeenMs: p1SeenMs,
      p2LastSeenMs: p2SeenMs,
    });
    if (refreshed != null && refreshed.toMillis() > existingNextMs) {
      tx.set(
        matchRef,
        {
          nextDeadlineAt: refreshed,
          updatedAt: FieldValue.serverTimestamp(),
        },
        { merge: true }
      );
      return { action: "refreshed_deadline" };
    }
  }

  return { action: "noop" };
}
