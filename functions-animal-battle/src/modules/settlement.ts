import {
  FieldValue,
  Timestamp,
  Transaction,
} from "firebase-admin/firestore";
import { getDb } from "../config/firebase.js";
import {
  ANIMAL_CATALOG,
  computeLevelAndXp,
  isValidAnimalId,
  wireModeToGameMode,
  type WireMatchMode,
} from "../config/catalog.js";
import type {
  FinishReasonValue,
  MatchDocument,
  RoundHistoryItem,
  RoundOutcomeValue,
} from "../types.js";
import {
  computeServerRewards,
  evaluatePairwiseCollusion,
  updateRestrictionDocForRankedMatch,
  writeForensicDisputeFlagTx,
  writePairCooldownTx,
  type DisputeSubType,
} from "./anticheat.js";
import { sha256Hex, pairKey } from "../utils/validation.js";
import { logStructuredError } from "../utils/errors.js";

export type RoundWinnerInput = "p1" | "p2" | "tie";

export interface RoundTransitionResult {
  nextRoundNumber: number;
  nextP1RoundWins: number;
  nextP2RoundWins: number;
  terminal: boolean;
  winnerUid: string | null;
  finishReason: FinishReasonValue | null;
  lastRoundOutcome: RoundOutcomeValue;
  historyEntry: RoundHistoryItem;
}

/**
 * Canonical 24-row state machine (T01-T24 in Step 6 §1.2):
 * Decouples round-level `lastRoundOutcome` from match-level `finishReason`.
 */
export function computeRoundTransitionOutcome(params: {
  roundNumber: number;
  p1RoundWins: number;
  p2RoundWins: number;
  p1Uid: string;
  p2Uid: string;
  roundWinner: RoundWinnerInput;
  cause: "ko" | "time_over";
}): RoundTransitionResult {
  const {
    roundNumber,
    p1RoundWins,
    p2RoundWins,
    p1Uid,
    p2Uid,
    roundWinner,
    cause,
  } = params;

  const lastRoundOutcome: RoundOutcomeValue =
    cause === "ko"
      ? roundWinner === "p1"
        ? "p1_ko"
        : roundWinner === "p2"
          ? "p2_ko"
          : "double_ko"
      : roundWinner === "p1"
        ? "p1_time_over"
        : roundWinner === "p2"
          ? "p2_time_over"
          : "time_over_tie";

  const nextP1RoundWins =
    roundWinner === "p1" ? Math.min(2, p1RoundWins + 1) : p1RoundWins;
  const nextP2RoundWins =
    roundWinner === "p2" ? Math.min(2, p2RoundWins + 1) : p2RoundWins;

  const historyEntry: RoundHistoryItem = {
    round: roundNumber,
    outcome: lastRoundOutcome,
    p1Score: nextP1RoundWins,
    p2Score: nextP2RoundWins,
  };

  if (nextP1RoundWins >= 2) {
    return {
      nextRoundNumber: roundNumber,
      nextP1RoundWins,
      nextP2RoundWins,
      terminal: true,
      winnerUid: p1Uid,
      finishReason: cause,
      lastRoundOutcome,
      historyEntry,
    };
  }

  if (nextP2RoundWins >= 2) {
    return {
      nextRoundNumber: roundNumber,
      nextP1RoundWins,
      nextP2RoundWins,
      terminal: true,
      winnerUid: p2Uid,
      finishReason: cause,
      lastRoundOutcome,
      historyEntry,
    };
  }

  if (roundNumber >= 3) {
    if (nextP1RoundWins > nextP2RoundWins) {
      return {
        nextRoundNumber: 3,
        nextP1RoundWins,
        nextP2RoundWins,
        terminal: true,
        winnerUid: p1Uid,
        finishReason: cause,
        lastRoundOutcome,
        historyEntry,
      };
    }
    if (nextP2RoundWins > nextP1RoundWins) {
      return {
        nextRoundNumber: 3,
        nextP1RoundWins,
        nextP2RoundWins,
        terminal: true,
        winnerUid: p2Uid,
        finishReason: cause,
        lastRoundOutcome,
        historyEntry,
      };
    }
    return {
      nextRoundNumber: 3,
      nextP1RoundWins,
      nextP2RoundWins,
      terminal: true,
      winnerUid: null,
      finishReason: "draw",
      lastRoundOutcome,
      historyEntry,
    };
  }

  return {
    nextRoundNumber: roundNumber + 1,
    nextP1RoundWins,
    nextP2RoundWins,
    terminal: false,
    winnerUid: null,
    finishReason: null,
    lastRoundOutcome,
    historyEntry,
  };
}

export function computeEffectiveSeenMs(
  match: Partial<MatchDocument>,
  slot: 1 | 2
): number {
  const joinedMs = match.joinedAt?.toMillis?.() ?? 0;
  const seenMs =
    slot === 1
      ? match.p1LastSeenAt?.toMillis?.() ?? 0
      : match.p2LastSeenAt?.toMillis?.() ?? 0;
  return Math.max(seenMs, joinedMs);
}

export function disconnectThresholdMs(match: Partial<MatchDocument>): number {
  return match.p1Ready && match.p2Ready ? 12_500 : 18_500;
}

export function roundFloorMs(roundNumber: number): {
  koFloorMs: number;
  timeOverFloorMs: number;
} {
  if (roundNumber === 1) {
    return { koFloorMs: 9_000, timeOverFloorMs: 305_000 };
  }
  return { koFloorMs: 7_050, timeOverFloorMs: 303_050 };
}

export function getRoundAnchorMs(
  match: Partial<MatchDocument>,
  roundNumber: number
): number | null {
  if (roundNumber === 1) {
    return (
      match.countdownStartedAt?.toMillis?.() ??
      match.round1StartedAt?.toMillis?.() ??
      null
    );
  }
  if (roundNumber === 2) {
    return match.round2StartedAt?.toMillis?.() ?? null;
  }
  if (roundNumber === 3) {
    return match.round3StartedAt?.toMillis?.() ?? null;
  }
  return null;
}

export function minNonNullMs(candidates: Array<number | null | undefined>): number | null {
  let min: number | null = null;
  for (const val of candidates) {
    if (typeof val === "number" && Number.isFinite(val)) {
      if (min === null || val < min) {
        min = val;
      }
    }
  }
  return min;
}

export function computeNextDeadlineTimestamp(
  match: Partial<MatchDocument>,
  override?: {
    syncDeadlineMs?: number | null;
    disputeDeadlineMs?: number | null;
    awaitingDisconnectMs?: number | null;
    p1LastSeenMs?: number;
    p2LastSeenMs?: number;
    roundAnchorMs?: number | null;
    roundNumber?: number;
    p1Ready?: boolean;
    p2Ready?: boolean;
  }
): Timestamp | null {
  if (match.status && match.status !== "active") {
    return null;
  }

  const p1Ready = override?.p1Ready ?? Boolean(match.p1Ready);
  const p2Ready = override?.p2Ready ?? Boolean(match.p2Ready);
  const thresh = p1Ready && p2Ready ? 12_500 : 18_500;

  const joinedMs = match.joinedAt?.toMillis?.() ?? 0;
  const p1Seen = Math.max(
    override?.p1LastSeenMs ?? match.p1LastSeenAt?.toMillis?.() ?? 0,
    joinedMs
  );
  const p2Seen = Math.max(
    override?.p2LastSeenMs ?? match.p2LastSeenAt?.toMillis?.() ?? 0,
    joinedMs
  );

  const p1DisconnectAt = p1Seen > 0 ? p1Seen + thresh : null;
  const p2DisconnectAt = p2Seen > 0 ? p2Seen + thresh : null;

  const roundNum = override?.roundNumber ?? match.roundNumber ?? 1;
  const roundAnchor =
    override?.roundAnchorMs !== undefined
      ? override.roundAnchorMs
      : getRoundAnchorMs(match, roundNum);
  const { timeOverFloorMs } = roundFloorMs(roundNum);
  const roundTimeoutTarget =
    roundAnchor != null ? roundAnchor + timeOverFloorMs + 5_000 : null;

  const syncMs =
    override?.syncDeadlineMs !== undefined
      ? override.syncDeadlineMs
      : match.koClaims?.syncDeadlineAt?.toMillis?.() ?? null;
  const dispMs =
    override?.disputeDeadlineMs !== undefined
      ? override.disputeDeadlineMs
      : match.koClaims?.disputeDeadlineAt?.toMillis?.() ?? null;
  const awaitMs =
    override?.awaitingDisconnectMs !== undefined
      ? override.awaitingDisconnectMs
      : null;

  const minMs = minNonNullMs([
    syncMs,
    dispMs,
    awaitMs,
    p1DisconnectAt,
    p2DisconnectAt,
    roundTimeoutTarget,
  ]);

  return minMs !== null ? Timestamp.fromMillis(minMs) : null;
}

export interface SettlementPreReads {
  p1UserSnap: FirebaseFirestore.DocumentSnapshot;
  p2UserSnap: FirebaseFirestore.DocumentSnapshot | null;
  p1BattleSnap: FirebaseFirestore.DocumentSnapshot;
  p2BattleSnap: FirebaseFirestore.DocumentSnapshot | null;
  p1PresenceSnap: FirebaseFirestore.DocumentSnapshot;
  p2PresenceSnap: FirebaseFirestore.DocumentSnapshot | null;
  pairSnap: FirebaseFirestore.DocumentSnapshot | null;
  p1RestrSnap: FirebaseFirestore.DocumentSnapshot;
  p2RestrSnap: FirebaseFirestore.DocumentSnapshot | null;
}

export async function readSettlementDependenciesTx(
  tx: Transaction,
  matchId: string,
  p1Uid: string,
  p2Uid: string | null | undefined
): Promise<SettlementPreReads> {
  const db = getDb();
  const p1UserRef = db.collection("users").doc(p1Uid);
  const p1BattleRef = p1UserRef.collection("battles").doc(matchId);
  const p1PresenceRef = db.collection("presence").doc(p1Uid);
  const p1RestrRef = db.collection("userRestrictions").doc(p1Uid);

  if (!p2Uid) {
    const [p1UserSnap, p1BattleSnap, p1PresenceSnap, p1RestrSnap] =
      await Promise.all([
        tx.get(p1UserRef),
        tx.get(p1BattleRef),
        tx.get(p1PresenceRef),
        tx.get(p1RestrRef),
      ]);
    return {
      p1UserSnap,
      p2UserSnap: null,
      p1BattleSnap,
      p2BattleSnap: null,
      p1PresenceSnap,
      p2PresenceSnap: null,
      pairSnap: null,
      p1RestrSnap,
      p2RestrSnap: null,
    };
  }

  const p2UserRef = db.collection("users").doc(p2Uid);
  const p2BattleRef = p2UserRef.collection("battles").doc(matchId);
  const p2PresenceRef = db.collection("presence").doc(p2Uid);
  const p2RestrRef = db.collection("userRestrictions").doc(p2Uid);
  const pairRef = db.collection("pairCooldowns").doc(pairKey(p1Uid, p2Uid));

  const [
    p1UserSnap,
    p2UserSnap,
    p1BattleSnap,
    p2BattleSnap,
    p1PresenceSnap,
    p2PresenceSnap,
    pairSnap,
    p1RestrSnap,
    p2RestrSnap,
  ] = await Promise.all([
    tx.get(p1UserRef),
    tx.get(p2UserRef),
    tx.get(p1BattleRef),
    tx.get(p2BattleRef),
    tx.get(p1PresenceRef),
    tx.get(p2PresenceRef),
    tx.get(pairRef),
    tx.get(p1RestrRef),
    tx.get(p2RestrRef),
  ]);

  return {
    p1UserSnap,
    p2UserSnap,
    p1BattleSnap,
    p2BattleSnap,
    p1PresenceSnap,
    p2PresenceSnap,
    pairSnap,
    p1RestrSnap,
    p2RestrSnap,
  };
}

export function settleMatchInTx(params: {
  tx: Transaction;
  matchId: string;
  match: MatchDocument;
  reads: SettlementPreReads;
  winnerUid: string | null;
  finishReason: FinishReasonValue;
  p1RoundWins: number;
  p2RoundWins: number;
  roundNumber: number;
  lastRoundOutcome: RoundOutcomeValue | null;
  roundHistory?: RoundHistoryItem[];
  serverNowMs: number;
  bothDisconnected?: boolean;
  disputeContext?: {
    subType: DisputeSubType;
    claimantUid: string;
    respondentUid: string;
  };
  extraMatchFields?: Record<string, unknown>;
}): { alreadySettled: boolean } {
  const {
    tx,
    matchId,
    match,
    reads,
    winnerUid,
    finishReason,
    p1RoundWins,
    p2RoundWins,
    roundNumber,
    lastRoundOutcome,
    roundHistory,
    serverNowMs,
    bothDisconnected,
    disputeContext,
    extraMatchFields,
  } = params;

  const db = getDb();
  const matchRef = db.collection("matches").doc(matchId);

  if (match.settledAt != null || reads.p1BattleSnap.exists || reads.p2BattleSnap?.exists) {
    // Ensure status/presence cleanup if somehow partially marked without settledAt
    if (match.settledAt == null) {
      tx.set(
        matchRef,
        {
          status: "finished",
          settledAt: FieldValue.serverTimestamp(),
          nextDeadlineAt: null,
          updatedAt: FieldValue.serverTimestamp(),
        },
        { merge: true }
      );
    }
    return { alreadySettled: true };
  }

  const p1Uid = match.player1Uid;
  const p2Uid = match.player2Uid;

  const p1User = reads.p1UserSnap.exists ? reads.p1UserSnap.data() ?? {} : null;
  const p2User =
    reads.p2UserSnap && reads.p2UserSnap.exists
      ? reads.p2UserSnap.data() ?? {}
      : null;

  const p1Rank = Number(p1User?.rankPoints ?? 1000);
  const p2Rank = Number(p2User?.rankPoints ?? 1000);
  const p1TotalGames =
    Number(p1User?.wins ?? 0) + Number(p1User?.losses ?? 0);
  const p2TotalGames =
    Number(p2User?.wins ?? 0) + Number(p2User?.losses ?? 0);

  const wireMode: WireMatchMode = match.mode ?? "casual";
  const collusion = evaluatePairwiseCollusion(
    reads.pairSnap?.exists ? reads.pairSnap.data() : undefined,
    wireMode,
    serverNowMs
  );

  const rewards = computeServerRewards({
    match,
    winnerUid,
    finishReason,
    p1Rank,
    p2Rank,
    p1TotalRankedMatches: p1TotalGames,
    p2TotalRankedMatches: p2TotalGames,
    collusion,
    serverNowMs,
    bothDisconnected,
  });

  const resolvedGameMode = wireModeToGameMode(wireMode);

  // Update match doc deterministically
  tx.set(
    matchRef,
    {
      status: "finished",
      roundNumber,
      p1RoundWins,
      p2RoundWins,
      winnerUid,
      finishReason,
      lastRoundOutcome,
      ...(roundHistory ? { roundHistory } : {}),
      koClaims: null,
      koEpoch: (match.koEpoch ?? 1) + 1,
      nextDeadlineAt: null,
      bothDisconnected: Boolean(bothDisconnected),
      settledAt: FieldValue.serverTimestamp(),
      settlementVersion: 2,
      serverP1Coins: rewards.p1Coins,
      serverP2Coins: rewards.p2Coins,
      serverP1Xp: rewards.p1Xp,
      serverP2Xp: rewards.p2Xp,
      serverP1RankDelta: rewards.p1RankDelta,
      serverP2RankDelta: rewards.p2RankDelta,
      collusionThrottled: rewards.collusionThrottled,
      updatedAt: FieldValue.serverTimestamp(),
      ...(extraMatchFields ?? {}),
    },
    { merge: true }
  );

  // Apply P1 progression + leaderboard + battle record
  if (p1User) {
    const p1NextCoins = Math.max(0, Number(p1User.coins ?? 0) + rewards.p1Coins);
    const p1LevelXp = computeLevelAndXp(
      Number(p1User.level ?? 1),
      Number(p1User.xp ?? 0),
      rewards.p1Xp
    );
    const p1NextRank = Math.max(0, p1Rank + rewards.p1RankDelta);
    const p1NextWins =
      Number(p1User.wins ?? 0) + (rewards.p1Result === "WIN" ? 1 : 0);
    const p1NextLosses =
      Number(p1User.losses ?? 0) + (rewards.p1Result === "LOSS" ? 1 : 0);

    const p1UserRef = db.collection("users").doc(p1Uid);
    const p1LbRef = db.collection("leaderboard").doc(p1Uid);
    const p1BattleRef = p1UserRef.collection("battles").doc(matchId);

    tx.set(
      p1UserRef,
      {
        coins: p1NextCoins,
        xp: p1LevelXp.xp,
        level: p1LevelXp.level,
        rankPoints: p1NextRank,
        wins: p1NextWins,
        losses: p1NextLosses,
        updatedAt: FieldValue.serverTimestamp(),
      },
      { merge: true }
    );

    tx.set(
      p1LbRef,
      {
        userId: p1Uid,
        displayName: String(p1User.displayName ?? match.player1Name ?? "Fighter"),
        favoriteAnimal: String(p1User.selectedAnimal ?? match.player1Animal ?? "LION"),
        rankPoints: p1NextRank,
        wins: p1NextWins,
        losses: p1NextLosses,
        level: p1LevelXp.level,
        updatedAt: FieldValue.serverTimestamp(),
      },
      { merge: true }
    );

    tx.set(p1BattleRef, {
      playerAnimal: match.player1Animal,
      opponentName: match.player2Name ?? "Opponent",
      opponentAnimal: match.player2Animal ?? "TIGER",
      stage: match.stage,
      mode: resolvedGameMode,
      result: rewards.p1Result,
      roundsScore: `${p1RoundWins}-${p2RoundWins}`,
      coinsEarned: rewards.p1Coins,
      xpEarned: rewards.p1Xp,
      createdAt: FieldValue.serverTimestamp(),
    });
  }

  // Apply P2 progression + leaderboard + battle record
  if (p2Uid && p2User) {
    const p2NextCoins = Math.max(0, Number(p2User.coins ?? 0) + rewards.p2Coins);
    const p2LevelXp = computeLevelAndXp(
      Number(p2User.level ?? 1),
      Number(p2User.xp ?? 0),
      rewards.p2Xp
    );
    const p2NextRank = Math.max(0, p2Rank + rewards.p2RankDelta);
    const p2NextWins =
      Number(p2User.wins ?? 0) + (rewards.p2Result === "WIN" ? 1 : 0);
    const p2NextLosses =
      Number(p2User.losses ?? 0) + (rewards.p2Result === "LOSS" ? 1 : 0);

    const p2UserRef = db.collection("users").doc(p2Uid);
    const p2LbRef = db.collection("leaderboard").doc(p2Uid);
    const p2BattleRef = p2UserRef.collection("battles").doc(matchId);

    tx.set(
      p2UserRef,
      {
        coins: p2NextCoins,
        xp: p2LevelXp.xp,
        level: p2LevelXp.level,
        rankPoints: p2NextRank,
        wins: p2NextWins,
        losses: p2NextLosses,
        updatedAt: FieldValue.serverTimestamp(),
      },
      { merge: true }
    );

    tx.set(
      p2LbRef,
      {
        userId: p2Uid,
        displayName: String(p2User.displayName ?? match.player2Name ?? "Fighter"),
        favoriteAnimal: String(p2User.selectedAnimal ?? match.player2Animal ?? "TIGER"),
        rankPoints: p2NextRank,
        wins: p2NextWins,
        losses: p2NextLosses,
        level: p2LevelXp.level,
        updatedAt: FieldValue.serverTimestamp(),
      },
      { merge: true }
    );

    tx.set(p2BattleRef, {
      playerAnimal: match.player2Animal ?? "TIGER",
      opponentName: match.player1Name ?? "Opponent",
      opponentAnimal: match.player1Animal,
      stage: match.stage,
      mode: resolvedGameMode,
      result: rewards.p2Result,
      roundsScore: `${p2RoundWins}-${p1RoundWins}`,
      coinsEarned: rewards.p2Coins,
      xpEarned: rewards.p2Xp,
      createdAt: FieldValue.serverTimestamp(),
    });
  }

  // Clear presence locks if still pointing to this matchId
  const p1Pres = reads.p1PresenceSnap.exists
    ? reads.p1PresenceSnap.data()
    : undefined;
  if (p1Pres && p1Pres.currentMatchId === matchId) {
    tx.set(
      db.collection("presence").doc(p1Uid),
      {
        status: "online",
        lobbyVisible: true,
        currentMatchId: null,
        rankPoints: p1User ? Math.max(0, p1Rank + rewards.p1RankDelta) : p1Pres.rankPoints,
        level: p1User
          ? computeLevelAndXp(Number(p1User.level ?? 1), Number(p1User.xp ?? 0), rewards.p1Xp).level
          : p1Pres.level,
        updatedAt: FieldValue.serverTimestamp(),
      },
      { merge: true }
    );
  }

  if (p2Uid) {
    const p2Pres =
      reads.p2PresenceSnap && reads.p2PresenceSnap.exists
        ? reads.p2PresenceSnap.data()
        : undefined;
    if (p2Pres && p2Pres.currentMatchId === matchId) {
      tx.set(
        db.collection("presence").doc(p2Uid),
        {
          status: "online",
          lobbyVisible: true,
          currentMatchId: null,
          rankPoints: p2User ? Math.max(0, p2Rank + rewards.p2RankDelta) : p2Pres.rankPoints,
          level: p2User
            ? computeLevelAndXp(Number(p2User.level ?? 1), Number(p2User.xp ?? 0), rewards.p2Xp).level
            : p2Pres.level,
          updatedAt: FieldValue.serverTimestamp(),
        },
        { merge: true }
      );
    }
  }

  // Cleanup /privateRoomLookup if roomCode present
  if (match.roomCode && typeof match.roomCode === "string") {
    const lookupRef = db
      .collection("privateRoomLookup")
      .doc(sha256Hex(match.roomCode.trim().toUpperCase()));
    tx.delete(lookupRef);
  }

  // Pairwise anti-collusion write (skip disputed / short / dual disconnect)
  if (
    p2Uid &&
    finishReason !== "disputed" &&
    !bothDisconnected &&
    !rewards.shortMatchGuarded
  ) {
    writePairCooldownTx({
      tx,
      uid1: p1Uid,
      uid2: p2Uid,
      collusion,
      lastMatchId: matchId,
    });
  }

  // Forensic dispute flags + asymmetric attribution
  if (finishReason === "disputed" && disputeContext) {
    writeForensicDisputeFlagTx({
      tx,
      matchId,
      match,
      subType: disputeContext.subType,
      claimantUid: disputeContext.claimantUid,
      respondentUid: disputeContext.respondentUid,
      serverNowMs,
    });
  }

  if (wireMode === "ranked" && p2Uid) {
    const isDisputed = finishReason === "disputed";
    const isMutual = disputeContext?.subType === "MUTUAL_VICTORY_CLAIM";
    const p1AtFullHp =
      isMutual &&
      typeof match.p1MaxHp === "number" &&
      match.p1Hp >= match.p1MaxHp;
    const p2AtFullHp =
      isMutual &&
      typeof match.p2MaxHp === "number" &&
      match.p2Hp >= match.p2MaxHp;

    updateRestrictionDocForRankedMatch({
      tx,
      uid: p1Uid,
      opponentUid: p2Uid,
      existingData: reads.p1RestrSnap.exists
        ? reads.p1RestrSnap.data()
        : undefined,
      isDisputed,
      isMutualVictoryAtFullHp: p1AtFullHp,
      serverNowMs,
      matchId,
    });
    updateRestrictionDocForRankedMatch({
      tx,
      uid: p2Uid,
      opponentUid: p1Uid,
      existingData: reads.p2RestrSnap?.exists
        ? reads.p2RestrSnap.data()
        : undefined,
      isDisputed,
      isMutualVictoryAtFullHp: p2AtFullHp,
      serverNowMs,
      matchId,
    });
  }

  return { alreadySettled: false };
}

/**
 * Transitions round or settles match cleanly.
 * Also re-evaluates disconnect immediately after Round 1->2 or 2->3 transition (Step 7C/7D invariant).
 */
export function transitionRoundOrSettleTx(params: {
  tx: Transaction;
  matchId: string;
  match: MatchDocument;
  reads: SettlementPreReads;
  roundWinner: RoundWinnerInput;
  cause: "ko" | "time_over";
  serverNowMs: number;
}): {
  settled: boolean;
  roundAdvanced: boolean;
  transition: RoundTransitionResult;
} {
  const { tx, matchId, match, reads, roundWinner, cause, serverNowMs } = params;
  const p2Uid = match.player2Uid ?? "";
  const transition = computeRoundTransitionOutcome({
    roundNumber: match.roundNumber,
    p1RoundWins: match.p1RoundWins,
    p2RoundWins: match.p2RoundWins,
    p1Uid: match.player1Uid,
    p2Uid,
    roundWinner,
    cause,
  });

  const existingHistory = Array.isArray(match.roundHistory)
    ? match.roundHistory
    : [];
  const nextHistory = [...existingHistory, transition.historyEntry];

  if (transition.terminal) {
    settleMatchInTx({
      tx,
      matchId,
      match,
      reads,
      winnerUid: transition.winnerUid,
      finishReason: transition.finishReason!,
      p1RoundWins: transition.nextP1RoundWins,
      p2RoundWins: transition.nextP2RoundWins,
      roundNumber: transition.nextRoundNumber,
      lastRoundOutcome: transition.lastRoundOutcome,
      roundHistory: nextHistory,
      serverNowMs,
    });
    return { settled: true, roundAdvanced: false, transition };
  }

  // Round advance (1->2 or 2->3)
  // Step 7C/7D Mandatory Post-Round-Transition Disconnect Re-Check:
  const thresh = disconnectThresholdMs(match);
  const p1Elapsed = serverNowMs - computeEffectiveSeenMs(match, 1);
  const p2Elapsed = serverNowMs - computeEffectiveSeenMs(match, 2);
  const p1Offline = p1Elapsed >= thresh;
  const p2Offline = p2Elapsed >= thresh;

  if (p1Offline && p2Offline) {
    settleMatchInTx({
      tx,
      matchId,
      match,
      reads,
      winnerUid: null,
      finishReason: "draw",
      p1RoundWins: transition.nextP1RoundWins,
      p2RoundWins: transition.nextP2RoundWins,
      roundNumber: transition.nextRoundNumber,
      lastRoundOutcome: "dual_disconnect",
      roundHistory: nextHistory,
      serverNowMs,
      bothDisconnected: true,
    });
    return { settled: true, roundAdvanced: false, transition };
  }

  if (p1Offline || p2Offline) {
    const disconnWinnerUid = p1Offline ? p2Uid : match.player1Uid;
    const finalP1Wins = p1Offline ? transition.nextP1RoundWins : 2;
    const finalP2Wins = p2Offline ? transition.nextP2RoundWins : 2;
    settleMatchInTx({
      tx,
      matchId,
      match,
      reads,
      winnerUid: disconnWinnerUid,
      finishReason: "disconnect",
      p1RoundWins: finalP1Wins,
      p2RoundWins: finalP2Wins,
      roundNumber: transition.nextRoundNumber,
      lastRoundOutcome: transition.lastRoundOutcome,
      roundHistory: nextHistory,
      serverNowMs,
    });
    return { settled: true, roundAdvanced: false, transition };
  }

  // Both connected -> advance round cleanly, reset HP to server maxHp, bump koEpoch
  const db = getDb();
  const matchRef = db.collection("matches").doc(matchId);
  const p1Spec =
    ANIMAL_CATALOG[
      isValidAnimalId(match.player1Animal) ? match.player1Animal : "LION"
    ];
  const p2Spec =
    ANIMAL_CATALOG[
      isValidAnimalId(match.player2Animal) ? match.player2Animal : "TIGER"
    ];

  const resetP1Hp =
    typeof match.p1MaxHp === "number" && match.p1MaxHp > 0
      ? match.p1MaxHp
      : p1Spec.baseHp;
  const resetP2Hp =
    typeof match.p2MaxHp === "number" && match.p2MaxHp > 0
      ? match.p2MaxHp
      : p2Spec.baseHp;

  const roundStartedField =
    transition.nextRoundNumber === 2 ? "round2StartedAt" : "round3StartedAt";
  const nextDeadlineAt = computeNextDeadlineTimestamp(match, {
    syncDeadlineMs: null,
    disputeDeadlineMs: null,
    awaitingDisconnectMs: null,
    roundAnchorMs: serverNowMs,
    roundNumber: transition.nextRoundNumber,
  });

  tx.set(
    matchRef,
    {
      roundNumber: transition.nextRoundNumber,
      p1RoundWins: transition.nextP1RoundWins,
      p2RoundWins: transition.nextP2RoundWins,
      p1Hp: resetP1Hp,
      p2Hp: resetP2Hp,
      p1Super: 0,
      p2Super: 0,
      koClaims: null,
      koEpoch: (match.koEpoch ?? 1) + 1,
      lastRoundOutcome: transition.lastRoundOutcome,
      roundHistory: nextHistory,
      [roundStartedField]: FieldValue.serverTimestamp(),
      nextDeadlineAt,
      updatedAt: FieldValue.serverTimestamp(),
    },
    { merge: true }
  );

  return { settled: false, roundAdvanced: true, transition };
}

/**
 * Idempotent trigger backup (called by onDocumentUpdated on matches/{matchId})
 */
export async function settleMatchIfFinishedIdempotent(
  matchId: string
): Promise<boolean> {
  const db = getDb();
  const matchRef = db.collection("matches").doc(matchId);

  try {
    return await db.runTransaction(async (tx) => {
      const matchSnap = await tx.get(matchRef);
      if (!matchSnap.exists) return false;
      const match = matchSnap.data() as MatchDocument;
      if (match.status !== "finished" || match.settledAt != null) {
        return false;
      }

      const reads = await readSettlementDependenciesTx(
        tx,
        matchId,
        match.player1Uid,
        match.player2Uid
      );
      const serverNowMs = Timestamp.now().toMillis();
      const finishReason: FinishReasonValue = match.finishReason ?? "ko";

      const result = settleMatchInTx({
        tx,
        matchId,
        match,
        reads,
        winnerUid: match.winnerUid ?? null,
        finishReason,
        p1RoundWins: match.p1RoundWins ?? 0,
        p2RoundWins: match.p2RoundWins ?? 0,
        roundNumber: match.roundNumber ?? 1,
        lastRoundOutcome: match.lastRoundOutcome ?? null,
        serverNowMs,
        bothDisconnected: Boolean(match.bothDisconnected),
      });
      return !result.alreadySettled;
    });
  } catch (err) {
    logStructuredError("ABO_SETTLE_TRIGGER_ERROR", {
      matchId,
      error: err instanceof Error ? err.message : String(err),
    });
    return false;
  }
}
