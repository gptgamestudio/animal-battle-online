import {
  FieldValue,
  Timestamp,
  Transaction,
} from "firebase-admin/firestore";
import { getDb } from "../config/firebase.js";
import {
  ONLINE_PAYOUTS,
  computeEloDelta,
  type WireMatchMode,
} from "../config/catalog.js";
import type { MatchDocument } from "../types.js";
import { pairKey } from "../utils/validation.js";

const ONE_HOUR_MS = 60 * 60 * 1000;
const ONE_DAY_MS = 24 * 60 * 60 * 1000;
const SEVEN_DAYS_MS = 7 * 24 * 60 * 60 * 1000;
const FOURTEEN_DAYS_MS = 14 * 24 * 60 * 60 * 1000;

export const SHORT_RANKED_FLOOR_MS = 12_000;
export const SUPPORT_APPEAL_CONTACT = "support@animalbattle.example";

export interface CollusionMultiplierResult {
  coinsMultiplier: number;
  xpMultiplier: number;
  eloMultiplier: number;
  collusionThrottled: boolean;
  recentHourCount: number;
  recentDayCount: number;
  prunedHourTimestamps: number[];
  prunedDayTimestamps: number[];
}

export function evaluatePairwiseCollusion(
  pairData: Record<string, any> | undefined,
  wireMode: WireMatchMode,
  serverNowMs: number
): CollusionMultiplierResult {
  const rawHour: number[] = Array.isArray(pairData?.hourTimestampsMs)
    ? pairData!.hourTimestampsMs.filter(
        (n: unknown) => typeof n === "number" && Number.isFinite(n)
      )
    : [];
  const rawDay: number[] = Array.isArray(pairData?.dayTimestampsMs)
    ? pairData!.dayTimestampsMs.filter(
        (n: unknown) => typeof n === "number" && Number.isFinite(n)
      )
    : [];

  const prunedHour = rawHour.filter((t) => serverNowMs - t <= ONE_HOUR_MS);
  const prunedDay = rawDay.filter((t) => serverNowMs - t <= ONE_DAY_MS);

  // This match will become the (length + 1)-th settlement
  const hourOrdinal = prunedHour.length + 1;
  const dayOrdinal = prunedDay.length + 1;

  if (wireMode === "private") {
    return {
      coinsMultiplier: 1,
      xpMultiplier: 1,
      eloMultiplier: 0,
      collusionThrottled: false,
      recentHourCount: hourOrdinal,
      recentDayCount: dayOrdinal,
      prunedHourTimestamps: [...prunedHour, serverNowMs],
      prunedDayTimestamps: [...prunedDay, serverNowMs],
    };
  }

  if (hourOrdinal >= 4 || dayOrdinal >= 6) {
    return {
      coinsMultiplier: 0,
      xpMultiplier: 0,
      eloMultiplier: 0,
      collusionThrottled: true,
      recentHourCount: hourOrdinal,
      recentDayCount: dayOrdinal,
      prunedHourTimestamps: [...prunedHour, serverNowMs],
      prunedDayTimestamps: [...prunedDay, serverNowMs],
    };
  }

  if (hourOrdinal === 3) {
    return {
      coinsMultiplier: 0.5,
      xpMultiplier: 0.5,
      eloMultiplier: 0.5,
      collusionThrottled: false,
      recentHourCount: hourOrdinal,
      recentDayCount: dayOrdinal,
      prunedHourTimestamps: [...prunedHour, serverNowMs],
      prunedDayTimestamps: [...prunedDay, serverNowMs],
    };
  }

  return {
    coinsMultiplier: 1,
    xpMultiplier: 1,
    eloMultiplier: 1,
    collusionThrottled: false,
    recentHourCount: hourOrdinal,
    recentDayCount: dayOrdinal,
    prunedHourTimestamps: [...prunedHour, serverNowMs],
    prunedDayTimestamps: [...prunedDay, serverNowMs],
  };
}

export interface ComputedMatchRewards {
  p1Coins: number;
  p2Coins: number;
  p1Xp: number;
  p2Xp: number;
  p1RankDelta: number;
  p2RankDelta: number;
  p1Result: "WIN" | "LOSS" | "DRAW" | "DISPUTED";
  p2Result: "WIN" | "LOSS" | "DRAW" | "DISPUTED";
  collusionThrottled: boolean;
  shortMatchGuarded: boolean;
}

export function computeServerRewards(params: {
  match: MatchDocument;
  winnerUid: string | null;
  finishReason: string;
  p1Rank: number;
  p2Rank: number;
  p1TotalRankedMatches: number;
  p2TotalRankedMatches: number;
  collusion: CollusionMultiplierResult;
  serverNowMs: number;
  bothDisconnected?: boolean;
}): ComputedMatchRewards {
  const {
    match,
    winnerUid,
    finishReason,
    p1Rank,
    p2Rank,
    p1TotalRankedMatches,
    p2TotalRankedMatches,
    collusion,
    serverNowMs,
    bothDisconnected,
  } = params;

  const wireMode: WireMatchMode = match.mode ?? "casual";
  const payouts = ONLINE_PAYOUTS[wireMode] ?? ONLINE_PAYOUTS.casual;

  if (finishReason === "disputed") {
    return {
      p1Coins: 0,
      p2Coins: 0,
      p1Xp: 0,
      p2Xp: 0,
      p1RankDelta: 0,
      p2RankDelta: 0,
      p1Result: "DISPUTED",
      p2Result: "DISPUTED",
      collusionThrottled: false,
      shortMatchGuarded: false,
    };
  }

  if (bothDisconnected || match.bothDisconnected) {
    return {
      p1Coins: 0,
      p2Coins: 0,
      p1Xp: 0,
      p2Xp: 0,
      p1RankDelta: 0,
      p2RankDelta: 0,
      p1Result: "DRAW",
      p2Result: "DRAW",
      collusionThrottled: false,
      shortMatchGuarded: false,
    };
  }

  if (finishReason === "draw" || winnerUid == null) {
    return {
      p1Coins: Math.round(payouts.drawCoins * collusion.coinsMultiplier),
      p2Coins: Math.round(payouts.drawCoins * collusion.coinsMultiplier),
      p1Xp: Math.round(payouts.drawXp * collusion.xpMultiplier),
      p2Xp: Math.round(payouts.drawXp * collusion.xpMultiplier),
      p1RankDelta: 0,
      p2RankDelta: 0,
      p1Result: "DRAW",
      p2Result: "DRAW",
      collusionThrottled: collusion.collusionThrottled,
      shortMatchGuarded: false,
    };
  }

  const p1Won = winnerUid === match.player1Uid;
  const p1Result: "WIN" | "LOSS" = p1Won ? "WIN" : "LOSS";
  const p2Result: "WIN" | "LOSS" = p1Won ? "LOSS" : "WIN";

  const countdownMs = match.countdownStartedAt?.toMillis?.() ?? null;
  const matchDurationMs = countdownMs != null ? serverNowMs - countdownMs : null;
  const isShortForfeitOrDisconnect =
    (finishReason === "forfeit" || finishReason === "disconnect") &&
    (matchDurationMs == null || matchDurationMs < SHORT_RANKED_FLOOR_MS);

  if (isShortForfeitOrDisconnect) {
    return {
      p1Coins: 0,
      p2Coins: 0,
      p1Xp: 0,
      p2Xp: 0,
      p1RankDelta: 0,
      p2RankDelta: 0,
      p1Result,
      p2Result,
      collusionThrottled: collusion.collusionThrottled,
      shortMatchGuarded: true,
    };
  }

  const p1Coins = Math.round(
    (p1Won ? payouts.winnerCoins : payouts.loserCoins) * collusion.coinsMultiplier
  );
  const p2Coins = Math.round(
    (p1Won ? payouts.loserCoins : payouts.winnerCoins) * collusion.coinsMultiplier
  );
  const p1Xp = Math.round(
    (p1Won ? payouts.winnerXp : payouts.loserXp) * collusion.xpMultiplier
  );
  const p2Xp = Math.round(
    (p1Won ? payouts.loserXp : payouts.winnerXp) * collusion.xpMultiplier
  );

  let p1RankDelta = 0;
  let p2RankDelta = 0;
  if (wireMode === "ranked" && collusion.eloMultiplier > 0) {
    const winnerRank = p1Won ? p1Rank : p2Rank;
    const loserRank = p1Won ? p2Rank : p1Rank;
    const winnerGames = p1Won ? p1TotalRankedMatches : p2TotalRankedMatches;
    const baseDelta = computeEloDelta(winnerRank, loserRank, winnerGames);
    const scaledDelta =
      collusion.eloMultiplier === 1
        ? baseDelta
        : Math.max(1, Math.round(baseDelta * collusion.eloMultiplier));

    if (p1Won) {
      p1RankDelta = scaledDelta;
      p2RankDelta = -Math.min(Math.max(0, Math.trunc(p2Rank)), scaledDelta);
    } else {
      p2RankDelta = scaledDelta;
      p1RankDelta = -Math.min(Math.max(0, Math.trunc(p1Rank)), scaledDelta);
    }
  }

  return {
    p1Coins,
    p2Coins,
    p1Xp,
    p2Xp,
    p1RankDelta,
    p2RankDelta,
    p1Result,
    p2Result,
    collusionThrottled: collusion.collusionThrottled,
    shortMatchGuarded: false,
  };
}

export type DisputeSubType =
  | "UNCORROBORATED_CLAIMANT_SILENT_OPP"
  | "CLAIMANT_VS_ACTIVE_ALIVE_OPP"
  | "MUTUAL_VICTORY_CLAIM";

export function updateRestrictionDocForRankedMatch(params: {
  tx: Transaction;
  uid: string;
  opponentUid: string;
  existingData: Record<string, any> | undefined;
  isDisputed: boolean;
  isMutualVictoryAtFullHp: boolean;
  serverNowMs: number;
  matchId: string;
}): void {
  const {
    tx,
    uid,
    opponentUid,
    existingData,
    isDisputed,
    isMutualVictoryAtFullHp,
    serverNowMs,
    matchId,
  } = params;

  const db = getDb();
  const ref = db.collection("userRestrictions").doc(uid);

  const prevStats = existingData?.rankedDisputeStats ?? {};
  const rawMatchTimestamps: number[] = Array.isArray(prevStats.rankedMatchTimestampsMs)
    ? prevStats.rankedMatchTimestampsMs.filter(
        (n: unknown) => typeof n === "number" && Number.isFinite(n)
      )
    : [];
  const prunedRankedMatches = [...rawMatchTimestamps, serverNowMs].filter(
    (t) => serverNowMs - t <= SEVEN_DAYS_MS
  );

  const rawOpps: Record<string, number> =
    prevStats.distinctOpponentUids7d &&
    typeof prevStats.distinctOpponentUids7d === "object"
      ? prevStats.distinctOpponentUids7d
      : {};
  const prunedOpps: Record<string, number> = {};
  for (const [k, ts] of Object.entries(rawOpps)) {
    if (typeof ts === "number" && serverNowMs - ts <= SEVEN_DAYS_MS) {
      prunedOpps[k] = ts;
    }
  }

  const rawMutual: Record<string, number> =
    prevStats.mutualHpMaxOpponents7d &&
    typeof prevStats.mutualHpMaxOpponents7d === "object"
      ? prevStats.mutualHpMaxOpponents7d
      : {};
  const prunedMutual: Record<string, number> = {};
  for (const [k, ts] of Object.entries(rawMutual)) {
    if (typeof ts === "number" && serverNowMs - ts <= SEVEN_DAYS_MS) {
      prunedMutual[k] = ts;
    }
  }

  const rawDisputeEvents: number[] = Array.isArray(prevStats.disputeTimestampsMs)
    ? prevStats.disputeTimestampsMs.filter(
        (n: unknown) => typeof n === "number" && Number.isFinite(n)
      )
    : [];
  let prunedDisputeEvents = rawDisputeEvents.filter(
    (t) => serverNowMs - t <= SEVEN_DAYS_MS
  );

  if (isDisputed) {
    prunedOpps[opponentUid] = serverNowMs;
    prunedDisputeEvents = [...prunedDisputeEvents, serverNowMs];
    if (isMutualVictoryAtFullHp) {
      prunedMutual[opponentUid] = serverNowMs;
    }
  }

  const distinctDisputedOpponents7d = Object.keys(prunedOpps).length;
  const distinctMutualFullHp7d = Object.keys(prunedMutual).length;
  const totalRankedMatches7d = prunedRankedMatches.length;
  const disputeRate =
    totalRankedMatches7d > 0
      ? prunedDisputeEvents.length / totalRankedMatches7d
      : 0;

  let cooldownUntilMs: number | null =
    typeof existingData?.rankedCooldownUntilMs === "number"
      ? existingData.rankedCooldownUntilMs
      : null;
  let cooldownTier: number =
    typeof existingData?.cooldownTier === "number" ? existingData.cooldownTier : 0;
  let lastCooldownAppliedAtMs: number | null =
    typeof existingData?.lastCooldownAppliedAtMs === "number"
      ? existingData.lastCooldownAppliedAtMs
      : null;
  let requiresManualReview = Boolean(existingData?.requiresManualReview);
  let disputeNotice = Boolean(existingData?.disputeNotice);
  let caseReferenceId: string | null =
    typeof existingData?.caseReferenceId === "string"
      ? existingData.caseReferenceId
      : null;

  const outlierTriggered =
    isDisputed &&
    ((distinctDisputedOpponents7d >= 5 && disputeRate >= 0.3) ||
      distinctMutualFullHp7d >= 3);

  if (outlierTriggered) {
    const withinRepeatWindow =
      lastCooldownAppliedAtMs != null &&
      serverNowMs - lastCooldownAppliedAtMs <= FOURTEEN_DAYS_MS;

    if (!disputeNotice && cooldownTier === 0 && distinctDisputedOpponents7d === 5 && distinctMutualFullHp7d < 3) {
      // Level 1: Objective warning banner first before escalating
      disputeNotice = true;
      caseReferenceId = `CASE-${matchId.slice(0, 12)}`;
    } else {
      const nextTier = withinRepeatWindow ? cooldownTier + 1 : 1;
      cooldownTier = nextTier;
      lastCooldownAppliedAtMs = serverNowMs;
      disputeNotice = true;
      caseReferenceId = `CASE-${matchId.slice(0, 12)}`;
      if (nextTier === 1) {
        cooldownUntilMs = serverNowMs + 2 * ONE_HOUR_MS;
      } else if (nextTier === 2) {
        cooldownUntilMs = serverNowMs + 12 * ONE_HOUR_MS;
      } else if (nextTier === 3) {
        cooldownUntilMs = serverNowMs + 24 * ONE_HOUR_MS;
      } else {
        // Level 3: never permanent ban automatically; set 24h cap + require human review
        cooldownUntilMs = serverNowMs + 24 * ONE_HOUR_MS;
        requiresManualReview = true;
      }
    }
  }

  tx.set(
    ref,
    {
      uid,
      rankedDisputeStats: {
        rankedMatchTimestampsMs: prunedRankedMatches,
        disputeTimestampsMs: prunedDisputeEvents,
        distinctOpponentUids7d: prunedOpps,
        mutualHpMaxOpponents7d: prunedMutual,
        totalRankedMatches7d,
        distinctDisputedOpponents7d,
        disputeRate,
      },
      rankedCooldownUntilMs: cooldownUntilMs,
      cooldownTier,
      lastCooldownAppliedAtMs,
      disputeNotice,
      requiresManualReview,
      caseReferenceId,
      updatedAt: FieldValue.serverTimestamp(),
    },
    { merge: true }
  );
}

export function writeForensicDisputeFlagTx(params: {
  tx: Transaction;
  matchId: string;
  match: MatchDocument;
  subType: DisputeSubType;
  claimantUid: string;
  respondentUid: string;
  serverNowMs: number;
}): void {
  const {
    tx,
    matchId,
    match,
    subType,
    claimantUid,
    respondentUid,
    serverNowMs,
  } = params;
  const db = getDb();
  const flagRef = db.collection("anticheatFlags").doc(matchId);

  const isP1Claimant = claimantUid === match.player1Uid;
  const claimantHp = isP1Claimant ? match.p1Hp : match.p2Hp;
  const respondentHp = isP1Claimant ? match.p2Hp : match.p1Hp;
  const claimantWins = isP1Claimant ? match.p1RoundWins : match.p2RoundWins;
  const respondentWins = isP1Claimant ? match.p2RoundWins : match.p1RoundWins;
  const roundAnchorMs =
    match.roundNumber === 1
      ? match.countdownStartedAt?.toMillis?.() ?? serverNowMs
      : match.roundNumber === 2
        ? match.round2StartedAt?.toMillis?.() ?? serverNowMs
        : match.round3StartedAt?.toMillis?.() ?? serverNowMs;

  tx.set(
    flagRef,
    {
      matchId,
      mode: match.mode,
      reason:
        subType === "MUTUAL_VICTORY_CLAIM"
          ? "MUTUAL_VICTORY_CLAIM"
          : "UNCORROBORATED_KO",
      subType,
      claimantUid,
      respondentUid,
      roundNumber: match.roundNumber,
      p1RoundWins: match.p1RoundWins,
      p2RoundWins: match.p2RoundWins,
      p1Hp: match.p1Hp,
      p2Hp: match.p2Hp,
      claimantMinHpSeen: claimantHp,
      respondentLastHpSeen: respondentHp,
      roundElapsedMs: Math.max(0, serverNowMs - roundAnchorMs),
      wasRespondentTrailingOnRounds: respondentWins < claimantWins,
      createdAt: FieldValue.serverTimestamp(),
    },
    { merge: true }
  );
}

export function writePairCooldownTx(params: {
  tx: Transaction;
  uid1: string;
  uid2: string;
  collusion: CollusionMultiplierResult;
  lastMatchId: string;
}): void {
  const { tx, uid1, uid2, collusion, lastMatchId } = params;
  const db = getDb();
  const ref = db.collection("pairCooldowns").doc(pairKey(uid1, uid2));
  const sortedUids = uid1 < uid2 ? [uid1, uid2] : [uid2, uid1];

  tx.set(
    ref,
    {
      uids: sortedUids,
      hourTimestampsMs: collusion.prunedHourTimestamps,
      dayTimestampsMs: collusion.prunedDayTimestamps,
      lastMatchId,
      updatedAt: FieldValue.serverTimestamp(),
    },
    { merge: true }
  );
}

export interface ModerationStatusResponse {
  rankedRestricted: boolean;
  cooldownUntilMs: number | null;
  disputeNotice: boolean;
  caseReferenceId: string | null;
  reasonSummary: string;
  supportContact: string;
}

export async function fetchModerationStatusForUid(
  uid: string
): Promise<ModerationStatusResponse> {
  const db = getDb();
  const snap = await db.collection("userRestrictions").doc(uid).get();
  if (!snap.exists) {
    return {
      rankedRestricted: false,
      cooldownUntilMs: null,
      disputeNotice: false,
      caseReferenceId: null,
      reasonSummary: "",
      supportContact: SUPPORT_APPEAL_CONTACT,
    };
  }
  const data = snap.data() ?? {};
  const nowMs = Timestamp.now().toMillis();
  const cooldownUntilMs =
    typeof data.rankedCooldownUntilMs === "number"
      ? data.rankedCooldownUntilMs
      : null;
  const rankedRestricted =
    cooldownUntilMs != null && cooldownUntilMs > nowMs;
  const disputeNotice = Boolean(data.disputeNotice);
  const caseReferenceId =
    typeof data.caseReferenceId === "string" ? data.caseReferenceId : null;

  const reasonSummary = rankedRestricted
    ? `Ranked queue paused due to repeated match desyncs. Case Ref: ${caseReferenceId ?? "N/A"}.`
    : disputeNotice
      ? "Please verify a stable connection before entering Ranked matches."
      : "";

  return {
    rankedRestricted,
    cooldownUntilMs: rankedRestricted ? cooldownUntilMs : null,
    disputeNotice,
    caseReferenceId,
    reasonSummary,
    supportContact: SUPPORT_APPEAL_CONTACT,
  };
}
