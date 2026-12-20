import { FieldValue, Timestamp } from "firebase-admin/firestore";
import { HttpsError, onCall } from "firebase-functions/v2/https";
import {
  getDb,
  callableOptions,
  isEpochInSyncEnforced,
} from "../config/firebase.js";
import { resolveServerFighterSnapshot } from "../config/catalog.js";
import type { MatchDocument } from "../types.js";
import { fetchModerationStatusForUid } from "./anticheat.js";
import { requireAuthUid, logAppCheckTelemetry } from "../utils/errors.js";
import {
  assertArenaStage,
  assertPublicMatchMode,
  assertValidDocId,
  sanitizeDisplayName,
} from "../utils/validation.js";

const WAITING_TTL_MS = 120_000;
const RANKED_ELO_BAND = 300;
const MAX_MATCHMAKING_OUTER_ATTEMPTS = 2;

function isWaitingMatchFresh(data: Record<string, any>, nowMs: number): boolean {
  const updatedMs = data.updatedAt?.toMillis?.() ?? 0;
  return updatedMs > 0 && nowMs - updatedMs < WAITING_TTL_MS;
}

export async function findOrCreatePublicMatchForUid(
  uid: string,
  input: {
    mode?: unknown;
    stage?: unknown;
    excludeMatchId?: unknown;
  },
  fallbackDisplayName?: unknown
): Promise<{
  matchId: string;
  role: "p1" | "p2";
  disputeNotice: boolean;
}> {
  const wireMode = assertPublicMatchMode(input.mode);
  const stage = assertArenaStage(input.stage);
  const excludeMatchId =
    typeof input.excludeMatchId === "string" && input.excludeMatchId.length > 0
      ? assertValidDocId(input.excludeMatchId, "excludeMatchId")
      : null;

  // Check Ranked moderation cooldown before touching queues
  let disputeNotice = false;
  if (wireMode === "ranked") {
    const mod = await fetchModerationStatusForUid(uid);
    if (mod.rankedRestricted && mod.cooldownUntilMs != null) {
      throw new HttpsError(
        "resource-exhausted",
        `${mod.reasonSummary} Unlocks at ${new Date(mod.cooldownUntilMs).toISOString()}. Appeal: ${mod.supportContact}`
      );
    }
    disputeNotice = mod.disputeNotice;
  }

  const db = getDb();
  const userRef = db.collection("users").doc(uid);
  const presRef = db.collection("presence").doc(uid);

  // Outer retry loop (max 2 attempts): pre-discovery runs strictly OUTSIDE tx
  for (let attempt = 0; attempt < MAX_MATCHMAKING_OUTER_ATTEMPTS; attempt++) {
    const nowMs = Timestamp.now().toMillis();

    // Outside TX: check if caller is already in an active match and collect stale waiting matches
    const [activeSnap, ownWaitingSnap, waitingSnap, userPreSnap] = await Promise.all([
      db
        .collection("matches")
        .where("memberUids", "array-contains", uid)
        .where("status", "==", "active")
        .limit(5)
        .get(),
      db
        .collection("matches")
        .where("player1Uid", "==", uid)
        .where("status", "==", "waiting")
        .limit(10)
        .get(),
      db
        .collection("matches")
        .where("status", "==", "waiting")
        .where("mode", "==", wireMode)
        .orderBy("updatedAt", "desc")
        .limit(25)
        .get(),
      userRef.get(),
    ]);

    if (!activeSnap.empty) {
      throw new HttpsError(
        "failed-precondition",
        "You are already in an active match."
      );
    }

    const callerRank = Number(userPreSnap.data()?.rankPoints ?? 1000);

    // Filter eligible schemaVersion === 2 waiting candidates (Blocker B Canary isolation)
    const eligibleCandidates = waitingSnap.docs
      .filter((docSnap) => {
        const d = docSnap.data();
        return (
          docSnap.id !== excludeMatchId &&
          d.status === "waiting" &&
          d.mode === wireMode &&
          d.schemaVersion === 2 &&
          typeof d.p1MaxHp === "number" &&
          d.player1Uid !== uid &&
          Array.isArray(d.memberUids) &&
          d.memberUids.length === 1 &&
          isWaitingMatchFresh(d, nowMs)
        );
      })
      .sort((a, b) => {
        if (wireMode === "ranked") {
          const rankA = Number(a.data().player1RankPoints ?? 1000);
          const rankB = Number(b.data().player1RankPoints ?? 1000);
          const diffA = Math.abs(rankA - callerRank);
          const diffB = Math.abs(rankB - callerRank);
          const inBandA = diffA <= RANKED_ELO_BAND ? 0 : 1;
          const inBandB = diffB <= RANKED_ELO_BAND ? 0 : 1;
          if (inBandA !== inBandB) return inBandA - inBandB;
          if (diffA !== diffB) return diffA - diffB;
        }
        return (
          (b.data().updatedAt?.toMillis?.() ?? 0) -
          (a.data().updatedAt?.toMillis?.() ?? 0)
        );
      });

    const candidateRef = eligibleCandidates[0]?.ref ?? null;

    const ownWaitingRefs = ownWaitingSnap.docs.map((d) => d.ref);

    const txResult = await db.runTransaction(async (tx) => {
      // 1. ALL reads strictly before any write
      const ownWaitingSnaps = await Promise.all(
        ownWaitingRefs.map((r) => tx.get(r))
      );
      const userSnap = await tx.get(userRef);
      const presSnap = await tx.get(presRef);
      const candSnap = candidateRef ? await tx.get(candidateRef) : null;

      let stalePresMatchSnap: FirebaseFirestore.DocumentSnapshot | null = null;
      const presData = presSnap.exists ? presSnap.data() : undefined;
      if (
        presData?.status === "in_battle" &&
        typeof presData.currentMatchId === "string" &&
        presData.currentMatchId.length > 0
      ) {
        stalePresMatchSnap = await tx.get(
          db.collection("matches").doc(presData.currentMatchId)
        );
      }

      if (!userSnap.exists) {
        throw new HttpsError("not-found", "User profile not initialized.");
      }

      // Self-heal stale in_battle presence if match missing/finished/abandoned
      if (stalePresMatchSnap) {
        if (
          stalePresMatchSnap.exists &&
          stalePresMatchSnap.data()?.status === "active"
        ) {
          throw new HttpsError(
            "failed-precondition",
            "You are already in an active match."
          );
        }
      }

      const userData = userSnap.data() ?? {};
      const callerName = sanitizeDisplayName(
        userData.displayName ?? fallbackDisplayName,
        "Fighter"
      );
      const snapshot = resolveServerFighterSnapshot(userData, wireMode);
      const enforceEpoch = isEpochInSyncEnforced();
      const txNowMs = Timestamp.now().toMillis();

      // Abandon caller's own stale waiting matches atomically to prevent double-queueing
      for (const ownWait of ownWaitingSnaps) {
        if (
          ownWait.exists &&
          ownWait.data()?.status === "waiting" &&
          ownWait.data()?.player1Uid === uid
        ) {
          tx.set(
            ownWait.ref,
            {
              status: "abandoned",
              nextDeadlineAt: null,
              updatedAt: FieldValue.serverTimestamp(),
            },
            { merge: true }
          );
        }
      }

      // Flag any corrupted profile/out-of-bounds upgrades non-fatally
      if (snapshot.corruptedAnimal || snapshot.outOfBoundsUpgrades.length > 0) {
        tx.set(
          db.collection("anticheatFlags").doc(`profile_${uid}_${txNowMs}`),
          {
            uid,
            reason: snapshot.outOfBoundsUpgrades.length
              ? "OUT_OF_BOUNDS_UPGRADE"
              : "INVALID_SELECTED_ANIMAL",
            details: snapshot.outOfBoundsUpgrades,
            createdAt: FieldValue.serverTimestamp(),
          }
        );
      }

      // Branch A: Attempt atomic join on candidate
      if (candSnap && candSnap.exists) {
        const cand = candSnap.data() as MatchDocument;
        if (
          cand.status === "waiting" &&
          cand.mode === wireMode &&
          cand.schemaVersion === 2 &&
          typeof cand.p1MaxHp === "number" &&
          Array.isArray(cand.memberUids) &&
          cand.memberUids.length === 1 &&
          cand.player1Uid !== uid &&
          isWaitingMatchFresh(cand as Record<string, any>, txNowMs)
        ) {
          tx.set(
            candSnap.ref,
            {
              player2Uid: uid,
              player2Name: callerName,
              player2Animal: snapshot.animalId,
              player2Level: snapshot.level,
              p2Upgrades: snapshot.upgrades,
              p2MaxHp: snapshot.maxHp,
              p2Hp: snapshot.maxHp,
              p2Super: 0,
              p2Seq: 0,
              p2Epoch: 1,
              p2Ready: false,
              p1Ready: Boolean(cand.p1Ready),
              enforceEpochInSync: enforceEpoch,
              memberUids: [cand.player1Uid, uid],
              status: "active",
              joinedAt: FieldValue.serverTimestamp(),
              // CRITICAL Step 6 §7.4 fix: Refresh BOTH lastSeenAt on join!
              p1LastSeenAt: FieldValue.serverTimestamp(),
              p2LastSeenAt: FieldValue.serverTimestamp(),
              koEpoch: 1,
              koClaims: null,
              nextDeadlineAt: null,
              updatedAt: FieldValue.serverTimestamp(),
            },
            { merge: true }
          );

          tx.set(
            presRef,
            {
              userId: uid,
              displayName: callerName,
              animalId: snapshot.animalId,
              rankPoints: Number(userData.rankPoints ?? 1000),
              level: snapshot.level,
              status: "in_battle",
              lobbyVisible: false,
              currentMatchId: candSnap.id,
              updatedAt: FieldValue.serverTimestamp(),
            },
            { merge: true }
          );

          return { joined: true as const, retry: false, matchId: candSnap.id };
        }

        // Candidate was claimed concurrently — retry outer discovery loop once if attempts remain
        if (attempt < MAX_MATCHMAKING_OUTER_ATTEMPTS - 1) {
          return { joined: false as const, retry: true, matchId: "" };
        }
      }

      // Branch B: Create new waiting match
      const newMatchRef = db.collection("matches").doc();
      tx.set(newMatchRef, {
        schemaVersion: 2,
        mode: wireMode,
        stage,
        player1Uid: uid,
        player1Name: callerName,
        player1Animal: snapshot.animalId,
        player1Level: snapshot.level,
        player1RankPoints: Number(userData.rankPoints ?? 1000),
        p1Upgrades: snapshot.upgrades,
        p1MaxHp: snapshot.maxHp,
        p1Hp: snapshot.maxHp,
        p1Super: 0,
        p1Seq: 0,
        p1Epoch: 1,
        p1Action: "IDLE",
        p1X: 220,
        p1Y: 0,
        p1Ready: false,
        p2Seq: 0,
        p2Epoch: 1,
        p2Action: "IDLE",
        p2X: 780,
        p2Y: 0,
        p2Hp: snapshot.maxHp,
        p2Super: 0,
        p2Ready: false,
        enforceEpochInSync: enforceEpoch,
        memberUids: [uid],
        status: "waiting",
        roundNumber: 1,
        p1RoundWins: 0,
        p2RoundWins: 0,
        koEpoch: 1,
        koClaims: null,
        nextDeadlineAt: null,
        p1LastSeenAt: FieldValue.serverTimestamp(),
        createdAt: FieldValue.serverTimestamp(),
        updatedAt: FieldValue.serverTimestamp(),
      });

      tx.set(
        presRef,
        {
          userId: uid,
          displayName: callerName,
          animalId: snapshot.animalId,
          rankPoints: Number(userData.rankPoints ?? 1000),
          level: snapshot.level,
          status: "in_battle",
          lobbyVisible: false,
          currentMatchId: newMatchRef.id,
          updatedAt: FieldValue.serverTimestamp(),
        },
        { merge: true }
      );

      return { joined: false as const, retry: false, matchId: newMatchRef.id };
    });

    if (txResult.retry) {
      continue;
    }

    return {
      matchId: txResult.matchId,
      role: txResult.joined ? "p2" : "p1",
      disputeNotice,
    };
  }

  throw new HttpsError("aborted", "Matchmaking contention; please retry.");
}

export async function cancelWaitingMatchForUid(
  uid: string,
  rawMatchId: unknown
): Promise<{ cancelled: boolean }> {
  const matchId = assertValidDocId(rawMatchId, "matchId");
  const db = getDb();
  const matchRef = db.collection("matches").doc(matchId);
  const presRef = db.collection("presence").doc(uid);

  return db.runTransaction(async (tx) => {
    const [matchSnap, presSnap] = await Promise.all([
      tx.get(matchRef),
      tx.get(presRef),
    ]);

    if (!matchSnap.exists) {
      return { cancelled: false };
    }
    const match = matchSnap.data() as MatchDocument;
    if (match.player1Uid !== uid) {
      throw new HttpsError("permission-denied", "Only host can cancel match.");
    }
    if (match.status !== "waiting") {
      return { cancelled: false };
    }

    tx.set(
      matchRef,
      {
        status: "abandoned",
        nextDeadlineAt: null,
        updatedAt: FieldValue.serverTimestamp(),
      },
      { merge: true }
    );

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

    return { cancelled: true };
  });
}

export const aboFindOrCreatePublicMatch = onCall(
  callableOptions(),
  async (request) => {
    logAppCheckTelemetry("aboFindOrCreatePublicMatch", request);
    const uid = requireAuthUid(request);
    const data = (request.data ?? {}) as Record<string, unknown>;
    return findOrCreatePublicMatchForUid(
      uid,
      {
        mode: data.mode,
        stage: data.stage,
        excludeMatchId: data.excludeMatchId,
      },
      request.auth?.token?.name
    );
  }
);

export const aboCancelWaitingMatch = onCall(
  callableOptions(),
  async (request) => {
    logAppCheckTelemetry("aboCancelWaitingMatch", request);
    const uid = requireAuthUid(request);
    const data = (request.data ?? {}) as Record<string, unknown>;
    return cancelWaitingMatchForUid(uid, data.matchId);
  }
);
