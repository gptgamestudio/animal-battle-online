import { FieldValue, Timestamp } from "firebase-admin/firestore";
import { HttpsError, onCall } from "firebase-functions/v2/https";
import { getDb, callableOptions } from "../config/firebase.js";
import {
  AI_PAYOUT,
  ANIMAL_CATALOG,
  MAX_UPGRADE_LEVEL,
  computeLevelAndXp,
  isValidAnimalId,
  upgradeCost,
} from "../config/catalog.js";
import { requireAuthUid, logAppCheckTelemetry } from "../utils/errors.js";
import {
  assertAnimalId,
  assertArenaStage,
  assertUpgradeStat,
  sanitizeDisplayName,
} from "../utils/validation.js";

function sanitizeUnlockedAnimals(raw: unknown): string[] {
  if (!Array.isArray(raw)) {
    return ["LION", "TIGER", "WOLF"];
  }
  const unique = new Set<string>();
  for (const item of raw) {
    if (isValidAnimalId(item)) {
      unique.add(item);
    }
  }
  return unique.size > 0 ? Array.from(unique) : ["LION", "TIGER", "WOLF"];
}

function readFiniteNonNegativeInt(raw: unknown, fieldName: string): number {
  if (raw === undefined || raw === null) {
    return 0;
  }
  if (typeof raw !== "number" || !Number.isFinite(raw) || raw < 0) {
    throw new HttpsError(
      "failed-precondition",
      `Account ${fieldName} integrity check failed.`
    );
  }
  return Math.trunc(raw);
}

function buildLeaderboardFallback(
  uid: string,
  user: Record<string, unknown>,
  favoriteAnimal: string,
  level: number
) {
  return {
    userId: uid,
    displayName: sanitizeDisplayName(user.displayName, "ApexFighter"),
    favoriteAnimal,
    rankPoints: Math.max(
      0,
      Math.trunc(
        typeof user.rankPoints === "number" && Number.isFinite(user.rankPoints)
          ? user.rankPoints
          : 1000
      )
    ),
    wins: Math.max(
      0,
      Math.trunc(
        typeof user.wins === "number" && Number.isFinite(user.wins)
          ? user.wins
          : 0
      )
    ),
    losses: Math.max(
      0,
      Math.trunc(
        typeof user.losses === "number" && Number.isFinite(user.losses)
          ? user.losses
          : 0
      )
    ),
    level,
    updatedAt: FieldValue.serverTimestamp(),
  };
}

export async function unlockAnimalForUid(uid: string, rawAnimalId: unknown) {
  const animalId = assertAnimalId(rawAnimalId);
  const spec = ANIMAL_CATALOG[animalId];
  const db = getDb();
  const userRef = db.collection("users").doc(uid);
  const lbRef = db.collection("leaderboard").doc(uid);
  const presRef = db.collection("presence").doc(uid);

  return db.runTransaction(async (tx) => {
    const [userSnap, lbSnap, presSnap] = await Promise.all([
      tx.get(userRef),
      tx.get(lbRef),
      tx.get(presRef),
    ]);

    if (!userSnap.exists) {
      throw new HttpsError("not-found", "User profile not found.");
    }
    const user = userSnap.data() ?? {};
    const unlocked = sanitizeUnlockedAnimals(user.unlockedAnimals);

    if (unlocked.includes(animalId)) {
      throw new HttpsError("already-exists", "Animal is already unlocked.");
    }

    const currentCoins = readFiniteNonNegativeInt(user.coins, "coins");
    if (currentCoins < spec.unlockCost) {
      throw new HttpsError("failed-precondition", "Insufficient coins.");
    }

    const nextCoins = currentCoins - spec.unlockCost;
    unlocked.push(animalId);

    tx.set(
      userRef,
      {
        coins: nextCoins,
        unlockedAnimals: unlocked,
        selectedAnimal: animalId,
        updatedAt: FieldValue.serverTimestamp(),
      },
      { merge: true }
    );

    if (lbSnap.exists) {
      tx.set(
        lbRef,
        {
          favoriteAnimal: animalId,
          updatedAt: FieldValue.serverTimestamp(),
        },
        { merge: true }
      );
    } else {
      const level = Math.max(
        1,
        Math.trunc(
          typeof user.level === "number" && Number.isFinite(user.level)
            ? user.level
            : 1
        )
      );
      tx.set(lbRef, buildLeaderboardFallback(uid, user, animalId, level));
    }

    if (presSnap.exists) {
      tx.set(
        presRef,
        {
          animalId,
          updatedAt: FieldValue.serverTimestamp(),
        },
        { merge: true }
      );
    }

    return {
      animalId,
      coins: nextCoins,
      unlockedAnimals: unlocked,
    };
  });
}

export async function upgradeAnimalStatForUid(
  uid: string,
  rawAnimalId: unknown,
  rawStatKey: unknown
) {
  const animalId = assertAnimalId(rawAnimalId);
  const statKey = assertUpgradeStat(rawStatKey);
  const db = getDb();
  const userRef = db.collection("users").doc(uid);

  return db.runTransaction(async (tx) => {
    const userSnap = await tx.get(userRef);
    if (!userSnap.exists) {
      throw new HttpsError("not-found", "User profile not found.");
    }

    const user = userSnap.data() ?? {};
    const unlocked = sanitizeUnlockedAnimals(user.unlockedAnimals);

    if (!unlocked.includes(animalId)) {
      throw new HttpsError("failed-precondition", "Animal is locked.");
    }

    const mapKey = `${animalId}_${statKey}`;
    const upgrades =
      user.animalUpgrades && typeof user.animalUpgrades === "object"
        ? { ...user.animalUpgrades }
        : {};
    const curLevel = Math.max(
      0,
      Math.trunc(
        typeof upgrades[mapKey] === "number" && Number.isFinite(upgrades[mapKey])
          ? upgrades[mapKey]
          : 0
      )
    );

    if (curLevel >= MAX_UPGRADE_LEVEL) {
      throw new HttpsError("failed-precondition", "Stat is already maxed out.");
    }

    const cost = upgradeCost(curLevel);
    const curCoins = readFiniteNonNegativeInt(user.coins, "coins");
    if (curCoins < cost) {
      throw new HttpsError("failed-precondition", "Insufficient coins.");
    }

    const nextLevel = curLevel + 1;
    const nextCoins = curCoins - cost;
    upgrades[mapKey] = nextLevel;

    tx.set(
      userRef,
      {
        coins: nextCoins,
        animalUpgrades: upgrades,
        updatedAt: FieldValue.serverTimestamp(),
      },
      { merge: true }
    );

    return {
      animalId,
      statKey,
      newLevel: nextLevel,
      cost,
      coins: nextCoins,
    };
  });
}

function utcDayKey(ms: number): string {
  return new Date(ms).toISOString().slice(0, 10);
}

export async function recordAiBattleForUid(
  uid: string,
  input: {
    playerAnimal?: unknown;
    opponentName?: unknown;
    opponentAnimal?: unknown;
    stage?: unknown;
    won?: unknown;
    roundsScore?: unknown;
    mode?: unknown;
  }
) {
  if (input.mode !== undefined && input.mode !== "VS_AI") {
    throw new HttpsError(
      "invalid-argument",
      "Only VS_AI offline battles can be recorded via aboRecordAiBattle."
    );
  }
  const playerAnimal = assertAnimalId(input.playerAnimal);
  const opponentAnimal = assertAnimalId(input.opponentAnimal);
  const stage = assertArenaStage(input.stage);
  const won = Boolean(input.won);
  const opponentName = sanitizeDisplayName(input.opponentName, "CPU");
  const roundsScore =
    input.roundsScore === undefined || input.roundsScore === null
      ? won
        ? "2-0"
        : "0-2"
      : typeof input.roundsScore === "string" &&
          /^\d{1,2}-\d{1,2}$/.test(input.roundsScore)
        ? input.roundsScore
        : (() => {
            throw new HttpsError(
              "invalid-argument",
              "Invalid roundsScore format."
            );
          })();

  const db = getDb();
  const userRef = db.collection("users").doc(uid);
  const rateRef = db.collection("rateLimits").doc(uid);
  const lbRef = db.collection("leaderboard").doc(uid);
  const battleRef = userRef.collection("battles").doc();

  return db.runTransaction(async (tx) => {
    const [userSnap, rateSnap, lbSnap] = await Promise.all([
      tx.get(userRef),
      tx.get(rateRef),
      tx.get(lbRef),
    ]);

    if (!userSnap.exists) {
      throw new HttpsError("not-found", "User profile not found.");
    }

    const user = userSnap.data() ?? {};
    const unlocked = sanitizeUnlockedAnimals(user.unlockedAnimals);

    if (!unlocked.includes(playerAnimal)) {
      throw new HttpsError("failed-precondition", "Selected animal is locked.");
    }

    const nowMs = Timestamp.now().toMillis();
    const rateData = rateSnap.exists ? rateSnap.data() ?? {} : {};
    const lastAiAtMs =
      typeof rateData.lastAiRewardAtMs === "number" &&
      Number.isFinite(rateData.lastAiRewardAtMs)
        ? rateData.lastAiRewardAtMs
        : 0;

    if (nowMs - lastAiAtMs < AI_PAYOUT.cooldownMs) {
      throw new HttpsError(
        "resource-exhausted",
        "AI match submission cooldown active."
      );
    }

    const today = utcDayKey(nowMs);
    const prevDay =
      typeof rateData.aiDayKey === "string" ? rateData.aiDayKey : "";
    const prevCount =
      prevDay === today &&
      typeof rateData.aiRewardedMatchesToday === "number" &&
      Number.isFinite(rateData.aiRewardedMatchesToday)
        ? Math.max(0, Math.trunc(rateData.aiRewardedMatchesToday))
        : 0;
    const prevCoins =
      prevDay === today &&
      typeof rateData.aiCoinsToday === "number" &&
      Number.isFinite(rateData.aiCoinsToday)
        ? Math.max(0, Math.trunc(rateData.aiCoinsToday))
        : 0;

    const withinCap =
      prevCount < AI_PAYOUT.dailyMaxRewardedMatches &&
      prevCoins < AI_PAYOUT.dailyMaxCoins;

    const baseCoins = won ? AI_PAYOUT.winCoins : AI_PAYOUT.lossCoins;
    const baseXp = won ? AI_PAYOUT.winXp : AI_PAYOUT.lossXp;

    const coinsEarned = withinCap ? baseCoins : 0;
    const xpEarned = withinCap ? baseXp : 0;

    const curCoins = readFiniteNonNegativeInt(user.coins, "coins");
    const nextCoins = curCoins + coinsEarned;
    const curLevel = Math.max(
      1,
      Math.trunc(
        typeof user.level === "number" && Number.isFinite(user.level)
          ? user.level
          : 1
      )
    );
    const curXp = readFiniteNonNegativeInt(user.xp, "xp");
    const levelXp = computeLevelAndXp(curLevel, curXp, xpEarned);

    // Offline VS_AI NEVER touches rankPoints or Ranked wins/losses on leaderboard!
    tx.set(
      userRef,
      {
        coins: nextCoins,
        xp: levelXp.xp,
        level: levelXp.level,
        updatedAt: FieldValue.serverTimestamp(),
      },
      { merge: true }
    );

    if (lbSnap.exists) {
      tx.set(
        lbRef,
        {
          level: levelXp.level,
          updatedAt: FieldValue.serverTimestamp(),
        },
        { merge: true }
      );
    } else {
      const favoriteAnimal =
        isValidAnimalId(user.selectedAnimal) &&
        unlocked.includes(user.selectedAnimal)
          ? user.selectedAnimal
          : "LION";
      tx.set(
        lbRef,
        buildLeaderboardFallback(uid, user, favoriteAnimal, levelXp.level)
      );
    }

    tx.set(battleRef, {
      playerAnimal,
      opponentName,
      opponentAnimal,
      stage,
      mode: "VS_AI",
      result: won ? "WIN" : "LOSS",
      roundsScore,
      coinsEarned,
      xpEarned,
      createdAt: FieldValue.serverTimestamp(),
    });

    tx.set(
      rateRef,
      {
        lastAiRewardAtMs: nowMs,
        aiDayKey: today,
        aiRewardedMatchesToday: withinCap ? prevCount + 1 : prevCount,
        aiCoinsToday: withinCap ? prevCoins + coinsEarned : prevCoins,
        updatedAt: FieldValue.serverTimestamp(),
      },
      { merge: true }
    );

    return {
      coinsEarned,
      xpEarned,
      dailyCapReached: !withinCap,
      coins: nextCoins,
      level: levelXp.level,
      xp: levelXp.xp,
    };
  });
}

export const aboUnlockAnimal = onCall(callableOptions(), async (request) => {
  logAppCheckTelemetry("aboUnlockAnimal", request);
  const uid = requireAuthUid(request);
  const data = (request.data ?? {}) as Record<string, unknown>;
  return unlockAnimalForUid(uid, data.animalId);
});

export const aboUpgradeAnimalStat = onCall(callableOptions(), async (request) => {
  logAppCheckTelemetry("aboUpgradeAnimalStat", request);
  const uid = requireAuthUid(request);
  const data = (request.data ?? {}) as Record<string, unknown>;
  return upgradeAnimalStatForUid(uid, data.animalId, data.statKey);
});

export const aboRecordAiBattle = onCall(
  callableOptions({ consumeAppCheckToken: true }),
  async (request) => {
    logAppCheckTelemetry("aboRecordAiBattle", request);
    const uid = requireAuthUid(request);
    const data = (request.data ?? {}) as Record<string, unknown>;
    return recordAiBattleForUid(uid, {
      playerAnimal: data.playerAnimal,
      opponentName: data.opponentName,
      opponentAnimal: data.opponentAnimal,
      stage: data.stage,
      won: data.won,
      roundsScore: data.roundsScore,
      mode: data.mode,
    });
  }
);
