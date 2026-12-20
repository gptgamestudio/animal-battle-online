import { randomInt } from "node:crypto";
import { FieldValue, Timestamp } from "firebase-admin/firestore";
import { HttpsError, onCall } from "firebase-functions/v2/https";
import {
  getDb,
  callableOptions,
  isEpochInSyncEnforced,
} from "../config/firebase.js";
import { resolveServerFighterSnapshot } from "../config/catalog.js";
import type { MatchDocument } from "../types.js";
import { requireAuthUid, logAppCheckTelemetry } from "../utils/errors.js";
import {
  assertArenaStage,
  assertValidDocId,
  normalizeRoomCode,
  sanitizeDisplayName,
  sha256Hex,
} from "../utils/validation.js";

// Ambiguity-free 32-character alphabet (no 0/O, 1/I/L)
const ROOM_ALPHABET = "23456789ABCDEFGHJKMNPQRSTUVWXYZ";
const ROOM_CODE_LENGTH = 8;
const ROOM_TTL_MS = 15 * 60 * 1000;
const CREATE_WINDOW_MS = 10 * 60 * 1000;
const MAX_ROOMS_PER_10M = 6;
const JOIN_FAIL_BURST_WINDOW_MS = 60 * 1000;
const JOIN_FAIL_BURST_MAX = 5;
const JOIN_FAIL_COOLDOWN_WINDOW_MS = 30 * 60 * 1000;
const JOIN_FAIL_COOLDOWN_THRESHOLD = 12;
const JOIN_COOLDOWN_DURATION_MS = 15 * 60 * 1000;

function generateRoomCode(): string {
  let out = "";
  for (let i = 0; i < ROOM_CODE_LENGTH; i++) {
    out += ROOM_ALPHABET[randomInt(ROOM_ALPHABET.length)];
  }
  return out;
}

export async function createPrivateRoomForUid(
  uid: string,
  input: { stage?: unknown; invitedUid?: unknown },
  fallbackDisplayName?: unknown
): Promise<{ matchId: string; roomCode: string }> {
  const stage = assertArenaStage(input.stage);
  const invitedUid =
    typeof input.invitedUid === "string" && input.invitedUid.length > 0
      ? assertValidDocId(input.invitedUid, "invitedUid")
      : null;

  if (invitedUid && invitedUid === uid) {
    throw new HttpsError("invalid-argument", "Cannot invite yourself.");
  }

  const db = getDb();

  // Check active or stale waiting matches outside TX
  const [activeSnap, waitingSnap] = await Promise.all([
    db
      .collection("matches")
      .where("memberUids", "array-contains", uid)
      .where("status", "==", "active")
      .limit(5)
      .get(),
    db
      .collection("matches")
      .where("memberUids", "array-contains", uid)
      .where("status", "==", "waiting")
      .limit(5)
      .get(),
  ]);

  if (!activeSnap.empty) {
    throw new HttpsError(
      "failed-precondition",
      "You are already in an active battle."
    );
  }

  const roomCode = generateRoomCode();
  const codeHash = sha256Hex(roomCode);
  const userRef = db.collection("users").doc(uid);
  const presRef = db.collection("presence").doc(uid);
  const rateRef = db.collection("rateLimits").doc(uid);
  const matchRef = db.collection("matches").doc();
  const lookupRef = db.collection("privateRoomLookup").doc(codeHash);

  const staleWaitRefs = waitingSnap.docs.map((d) => d.ref);

  await db.runTransaction(async (tx) => {
    const staleSnaps = await Promise.all(staleWaitRefs.map((r) => tx.get(r)));
    const [userSnap, presSnap, rateSnap] = await Promise.all([
      tx.get(userRef),
      tx.get(presRef),
      tx.get(rateRef),
    ]);

    let presMatchSnap: FirebaseFirestore.DocumentSnapshot | null = null;
    if (
      presSnap.exists &&
      presSnap.data()?.status === "in_battle" &&
      typeof presSnap.data()?.currentMatchId === "string"
    ) {
      presMatchSnap = await tx.get(
        db.collection("matches").doc(presSnap.data()!.currentMatchId)
      );
    }

    if (!userSnap.exists) {
      throw new HttpsError("not-found", "User profile not found.");
    }
    if (presMatchSnap?.exists && presMatchSnap.data()?.status === "active") {
      throw new HttpsError(
        "failed-precondition",
        "You are already in an active battle."
      );
    }

    const nowMs = Timestamp.now().toMillis();
    const rateData = rateSnap.exists ? rateSnap.data() ?? {} : {};
    const prevCreates: number[] = Array.isArray(rateData.roomCreateTimestampsMs)
      ? rateData.roomCreateTimestampsMs.filter(
          (t: unknown) => typeof t === "number" && nowMs - t <= CREATE_WINDOW_MS
        )
      : [];

    if (prevCreates.length >= MAX_ROOMS_PER_10M) {
      throw new HttpsError(
        "resource-exhausted",
        "Too many private rooms created recently. Please wait a few minutes."
      );
    }

    // Abandon caller's own stale waiting rooms inside TX
    for (const stale of staleSnaps) {
      if (stale.exists && stale.data()?.status === "waiting") {
        tx.set(
          stale.ref,
          {
            status: "abandoned",
            nextDeadlineAt: null,
            updatedAt: FieldValue.serverTimestamp(),
          },
          { merge: true }
        );
        const oldCode = stale.data()?.roomCode;
        if (typeof oldCode === "string" && oldCode.length > 0) {
          tx.delete(db.collection("privateRoomLookup").doc(sha256Hex(oldCode)));
        }
      }
    }

    const userData = userSnap.data() ?? {};
    const callerName = sanitizeDisplayName(
      userData.displayName ?? fallbackDisplayName,
      "Fighter"
    );
    const snapshot = resolveServerFighterSnapshot(userData, "private");
    const enforceEpoch = isEpochInSyncEnforced();

    tx.set(matchRef, {
      schemaVersion: 2,
      mode: "private",
      roomCode,
      ...(invitedUid ? { invitedUid } : {}),
      stage,
      player1Uid: uid,
      player1Name: callerName,
      player1Animal: snapshot.animalId,
      player1Level: snapshot.level,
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

    tx.set(lookupRef, {
      matchId: matchRef.id,
      player1Uid: uid,
      invitedUid: invitedUid ?? null,
      expiresAtMs: nowMs + ROOM_TTL_MS,
      createdAt: FieldValue.serverTimestamp(),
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
        currentMatchId: matchRef.id,
        updatedAt: FieldValue.serverTimestamp(),
      },
      { merge: true }
    );

    tx.set(
      rateRef,
      {
        roomCreateTimestampsMs: [...prevCreates, nowMs],
        updatedAt: FieldValue.serverTimestamp(),
      },
      { merge: true }
    );
  });

  return { matchId: matchRef.id, roomCode };
}

export async function joinPrivateRoomByCodeForUid(
  uid: string,
  rawCode: unknown,
  fallbackDisplayName?: unknown
): Promise<{ matchId: string }> {
  const code = normalizeRoomCode(rawCode);
  const db = getDb();
  const rateRef = db.collection("rateLimits").doc(uid);
  const userRef = db.collection("users").doc(uid);
  const presRef = db.collection("presence").doc(uid);

  const codeValidFormat = /^[A-Z0-9]{4,12}$/.test(code);
  const codeHash = codeValidFormat ? sha256Hex(code) : "INVALID_CODE";
  const lookupRef = db.collection("privateRoomLookup").doc(codeHash);

  const result = await db.runTransaction(async (tx) => {
    const [rateSnap, userSnap, presSnap, lookupSnap] = await Promise.all([
      tx.get(rateRef),
      tx.get(userRef),
      tx.get(presRef),
      codeValidFormat ? tx.get(lookupRef) : Promise.resolve(null),
    ]);

    const nowMs = Timestamp.now().toMillis();
    const rateData = rateSnap.exists ? rateSnap.data() ?? {} : {};
    const cooldownUntilMs =
      typeof rateData.joinCooldownUntilMs === "number"
        ? rateData.joinCooldownUntilMs
        : 0;

    if (cooldownUntilMs > nowMs) {
      throw new HttpsError(
        "resource-exhausted",
        "Too many failed room code attempts. Please wait before trying again."
      );
    }

    const failTimestamps30m: number[] = Array.isArray(
      rateData.joinFailTimestampsMs
    )
      ? rateData.joinFailTimestampsMs.filter(
          (t: unknown) =>
            typeof t === "number" && nowMs - t <= JOIN_FAIL_COOLDOWN_WINDOW_MS
        )
      : [];
    const recentFails60s = failTimestamps30m.filter(
      (t) => nowMs - t <= JOIN_FAIL_BURST_WINDOW_MS
    );

    if (recentFails60s.length >= JOIN_FAIL_BURST_MAX) {
      throw new HttpsError(
        "resource-exhausted",
        "Too many room code attempts. Please wait 60 seconds."
      );
    }

    const recordFailureAndFail = (reasonMsg = "Invalid or expired room code.") => {
      const updatedFails = [...failTimestamps30m, nowMs];
      const nextCooldown =
        updatedFails.length >= JOIN_FAIL_COOLDOWN_THRESHOLD
          ? nowMs + JOIN_COOLDOWN_DURATION_MS
          : cooldownUntilMs;
      tx.set(
        rateRef,
        {
          joinFailTimestampsMs: updatedFails,
          joinCooldownUntilMs: nextCooldown,
          updatedAt: FieldValue.serverTimestamp(),
        },
        { merge: true }
      );
      return { ok: false as const, errorCode: "not-found" as const, msg: reasonMsg };
    };

    if (!codeValidFormat || !lookupSnap || !lookupSnap.exists) {
      return recordFailureAndFail();
    }

    const lookupData = lookupSnap.data() ?? {};
    const matchId = lookupData.matchId;
    if (
      typeof matchId !== "string" ||
      (typeof lookupData.expiresAtMs === "number" &&
        nowMs > lookupData.expiresAtMs)
    ) {
      return recordFailureAndFail();
    }

    const matchRef = db.collection("matches").doc(matchId);
    const matchSnap = await tx.get(matchRef);

    let presMatchSnap: FirebaseFirestore.DocumentSnapshot | null = null;
    if (
      presSnap.exists &&
      presSnap.data()?.status === "in_battle" &&
      typeof presSnap.data()?.currentMatchId === "string"
    ) {
      presMatchSnap = await tx.get(
        db.collection("matches").doc(presSnap.data()!.currentMatchId)
      );
    }

    if (!userSnap.exists) {
      throw new HttpsError("not-found", "User profile not found.");
    }
    if (presMatchSnap?.exists && presMatchSnap.data()?.status === "active") {
      throw new HttpsError(
        "failed-precondition",
        "You are already in an active battle."
      );
    }

    if (!matchSnap.exists) {
      tx.delete(lookupRef);
      return recordFailureAndFail();
    }

    const match = matchSnap.data() as MatchDocument;
    if (
      match.status !== "waiting" ||
      match.mode !== "private" ||
      !Array.isArray(match.memberUids) ||
      match.memberUids.length !== 1 ||
      match.player1Uid === uid ||
      (match.invitedUid != null && match.invitedUid !== uid)
    ) {
      return recordFailureAndFail();
    }

    const userData = userSnap.data() ?? {};
    const callerName = sanitizeDisplayName(
      userData.displayName ?? fallbackDisplayName,
      "Fighter"
    );
    const snapshot = resolveServerFighterSnapshot(userData, "private");
    const enforceEpoch = isEpochInSyncEnforced();

    tx.set(
      matchRef,
      {
        schemaVersion: 2,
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
        enforceEpochInSync: enforceEpoch,
        memberUids: [match.player1Uid, uid],
        status: "active",
        joinedAt: FieldValue.serverTimestamp(),
        p1LastSeenAt: FieldValue.serverTimestamp(),
        p2LastSeenAt: FieldValue.serverTimestamp(),
        koEpoch: 1,
        koClaims: null,
        nextDeadlineAt: null,
        updatedAt: FieldValue.serverTimestamp(),
      },
      { merge: true }
    );

    tx.delete(lookupRef);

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
        currentMatchId: matchId,
        updatedAt: FieldValue.serverTimestamp(),
      },
      { merge: true }
    );

    return { ok: true as const, matchId };
  });

  if (!result.ok) {
    throw new HttpsError(result.errorCode, result.msg);
  }
  return { matchId: result.matchId };
}

export async function sendChallengeInviteForUid(
  uid: string,
  input: { targetUid?: unknown; stage?: unknown },
  fallbackDisplayName?: unknown
): Promise<{ inviteId: string; matchId: string }> {
  const targetUid = assertValidDocId(input.targetUid, "targetUid");
  if (targetUid === uid) {
    throw new HttpsError("invalid-argument", "Cannot invite yourself.");
  }
  const stage = assertArenaStage(input.stage);
  const db = getDb();

  const fromUserRef = db.collection("users").doc(uid);
  const toUserRef = db.collection("users").doc(targetUid);
  const toPresRef = db.collection("presence").doc(targetUid);
  const inviteRef = db.collection("invites").doc();

  // Pre-validate sender/target availability BEFORE allocating a private room
  const [preFromSnap, preToSnap, preToPresSnap] = await Promise.all([
    fromUserRef.get(),
    toUserRef.get(),
    toPresRef.get(),
  ]);
  if (!preFromSnap.exists || !preToSnap.exists) {
    throw new HttpsError("not-found", "Target player not found.");
  }
  if (preToPresSnap.exists && preToPresSnap.data()?.status === "in_battle") {
    throw new HttpsError(
      "failed-precondition",
      "Target player is currently in battle."
    );
  }

  const { matchId, roomCode } = await createPrivateRoomForUid(
    uid,
    { stage, invitedUid: targetUid },
    fallbackDisplayName
  );

  try {
    await db.runTransaction(async (tx) => {
      const [fromUserSnap, toUserSnap, toPresSnap] = await Promise.all([
        tx.get(fromUserRef),
        tx.get(toUserRef),
        tx.get(toPresRef),
      ]);

      if (!fromUserSnap.exists || !toUserSnap.exists) {
        throw new HttpsError("not-found", "Target player not found.");
      }
      if (toPresSnap.exists && toPresSnap.data()?.status === "in_battle") {
        throw new HttpsError(
          "failed-precondition",
          "Target player is currently in battle."
        );
      }

      const fromUser = fromUserSnap.data() ?? {};
      const toUser = toUserSnap.data() ?? {};

      tx.set(inviteRef, {
        fromUid: uid,
        fromName: sanitizeDisplayName(
          fromUser.displayName ?? fallbackDisplayName,
          "Fighter"
        ),
        fromAnimal: String(fromUser.selectedAnimal ?? "LION"),
        fromRank: Number(fromUser.rankPoints ?? 1000),
        toUid: targetUid,
        toName: sanitizeDisplayName(toUser.displayName, "Fighter"),
        stage,
        mode: "private",
        matchId,
        roomCodeHash: sha256Hex(roomCode),
        status: "pending",
        createdAt: FieldValue.serverTimestamp(),
        updatedAt: FieldValue.serverTimestamp(),
      });
    });
  } catch (err) {
    // Roll back allocated room/lookup/presence on concurrent race failure
    const roomRef = db.collection("matches").doc(matchId);
    const lookupRef = db.collection("privateRoomLookup").doc(sha256Hex(roomCode));
    const fromPresRef = db.collection("presence").doc(uid);
    await db.runTransaction(async (tx) => {
      const [roomSnap, presSnap] = await Promise.all([
        tx.get(roomRef),
        tx.get(fromPresRef),
      ]);
      if (roomSnap.exists && roomSnap.data()?.status === "waiting") {
        tx.set(
          roomRef,
          {
            status: "abandoned",
            nextDeadlineAt: null,
            updatedAt: FieldValue.serverTimestamp(),
          },
          { merge: true }
        );
      }
      tx.delete(lookupRef);
      if (presSnap.exists && presSnap.data()?.currentMatchId === matchId) {
        tx.set(
          fromPresRef,
          {
            status: "online",
            lobbyVisible: true,
            currentMatchId: null,
            updatedAt: FieldValue.serverTimestamp(),
          },
          { merge: true }
        );
      }
    }).catch(() => undefined);
    throw err;
  }

  return { inviteId: inviteRef.id, matchId };
}

export async function respondToChallengeInviteForUid(
  uid: string,
  input: { inviteId?: unknown; accept?: unknown },
  fallbackDisplayName?: unknown
): Promise<{ status: "accepted" | "declined"; matchId: string }> {
  const inviteId = assertValidDocId(input.inviteId, "inviteId");
  const accept = Boolean(input.accept);
  const db = getDb();

  const inviteRef = db.collection("invites").doc(inviteId);
  const userRef = db.collection("users").doc(uid);
  const presRef = db.collection("presence").doc(uid);

  return db.runTransaction(async (tx) => {
    const [inviteSnap, userSnap, presSnap] = await Promise.all([
      tx.get(inviteRef),
      tx.get(userRef),
      tx.get(presRef),
    ]);

    if (!inviteSnap.exists) {
      throw new HttpsError("not-found", "Invite not found.");
    }
    const invite = inviteSnap.data() ?? {};
    if (invite.toUid !== uid) {
      throw new HttpsError(
        "permission-denied",
        "Only the invite recipient can respond."
      );
    }
    if (invite.status !== "pending") {
      throw new HttpsError(
        "failed-precondition",
        "Invite has already been handled."
      );
    }

    const matchId = String(invite.matchId ?? "");
    const matchRef = db.collection("matches").doc(matchId);
    const matchSnap = await tx.get(matchRef);

    let presMatchSnap: FirebaseFirestore.DocumentSnapshot | null = null;
    if (
      presSnap.exists &&
      presSnap.data()?.status === "in_battle" &&
      typeof presSnap.data()?.currentMatchId === "string"
    ) {
      presMatchSnap = await tx.get(
        db.collection("matches").doc(presSnap.data()!.currentMatchId)
      );
    }

    if (!accept) {
      tx.set(
        inviteRef,
        {
          status: "declined",
          updatedAt: FieldValue.serverTimestamp(),
        },
        { merge: true }
      );
      if (matchSnap.exists && matchSnap.data()?.status === "waiting") {
        tx.set(
          matchRef,
          {
            status: "abandoned",
            nextDeadlineAt: null,
            updatedAt: FieldValue.serverTimestamp(),
          },
          { merge: true }
        );
        const rc = matchSnap.data()?.roomCode;
        if (typeof rc === "string" && rc.length > 0) {
          tx.delete(db.collection("privateRoomLookup").doc(sha256Hex(rc)));
        }
      }
      return { status: "declined" as const, matchId };
    }

    if (!userSnap.exists) {
      throw new HttpsError("not-found", "User profile not found.");
    }
    if (presMatchSnap?.exists && presMatchSnap.data()?.status === "active") {
      throw new HttpsError(
        "failed-precondition",
        "You are already in an active battle."
      );
    }
    if (!matchSnap.exists) {
      tx.set(
        inviteRef,
        { status: "expired", updatedAt: FieldValue.serverTimestamp() },
        { merge: true }
      );
      throw new HttpsError("not-found", "Match no longer exists.");
    }

    const match = matchSnap.data() as MatchDocument;
    if (
      match.status !== "waiting" ||
      !Array.isArray(match.memberUids) ||
      match.memberUids.length !== 1 ||
      (match.invitedUid != null && match.invitedUid !== uid)
    ) {
      tx.set(
        inviteRef,
        { status: "expired", updatedAt: FieldValue.serverTimestamp() },
        { merge: true }
      );
      throw new HttpsError(
        "failed-precondition",
        "Invite match is no longer waiting."
      );
    }

    const userData = userSnap.data() ?? {};
    const callerName = sanitizeDisplayName(
      userData.displayName ?? fallbackDisplayName,
      "Fighter"
    );
    const snapshot = resolveServerFighterSnapshot(userData, "private");
    const enforceEpoch = isEpochInSyncEnforced();

    tx.set(
      inviteRef,
      {
        status: "accepted",
        updatedAt: FieldValue.serverTimestamp(),
      },
      { merge: true }
    );

    tx.set(
      matchRef,
      {
        schemaVersion: 2,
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
        enforceEpochInSync: enforceEpoch,
        memberUids: [match.player1Uid, uid],
        status: "active",
        joinedAt: FieldValue.serverTimestamp(),
        p1LastSeenAt: FieldValue.serverTimestamp(),
        p2LastSeenAt: FieldValue.serverTimestamp(),
        koEpoch: 1,
        koClaims: null,
        nextDeadlineAt: null,
        updatedAt: FieldValue.serverTimestamp(),
      },
      { merge: true }
    );

    if (typeof match.roomCode === "string" && match.roomCode.length > 0) {
      tx.delete(
        db.collection("privateRoomLookup").doc(sha256Hex(match.roomCode))
      );
    }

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
        currentMatchId: matchId,
        updatedAt: FieldValue.serverTimestamp(),
      },
      { merge: true }
    );

    return { status: "accepted" as const, matchId };
  });
}

export const aboCreatePrivateRoom = onCall(
  callableOptions({ consumeAppCheckToken: true }),
  async (request) => {
    logAppCheckTelemetry("aboCreatePrivateRoom", request);
    const uid = requireAuthUid(request);
    const data = (request.data ?? {}) as Record<string, unknown>;
    return createPrivateRoomForUid(
      uid,
      { stage: data.stage, invitedUid: data.invitedUid },
      request.auth?.token?.name
    );
  }
);

export const aboJoinPrivateRoomByCode = onCall(
  callableOptions({ consumeAppCheckToken: true }),
  async (request) => {
    logAppCheckTelemetry("aboJoinPrivateRoomByCode", request);
    const uid = requireAuthUid(request);
    const data = (request.data ?? {}) as Record<string, unknown>;
    return joinPrivateRoomByCodeForUid(
      uid,
      data.code,
      request.auth?.token?.name
    );
  }
);

export const aboSendChallengeInvite = onCall(
  callableOptions(),
  async (request) => {
    logAppCheckTelemetry("aboSendChallengeInvite", request);
    const uid = requireAuthUid(request);
    const data = (request.data ?? {}) as Record<string, unknown>;
    return sendChallengeInviteForUid(
      uid,
      { targetUid: data.targetUid, stage: data.stage },
      request.auth?.token?.name
    );
  }
);

export const aboRespondToChallengeInvite = onCall(
  callableOptions(),
  async (request) => {
    logAppCheckTelemetry("aboRespondToChallengeInvite", request);
    const uid = requireAuthUid(request);
    const data = (request.data ?? {}) as Record<string, unknown>;
    return respondToChallengeInviteForUid(
      uid,
      { inviteId: data.inviteId, accept: data.accept },
      request.auth?.token?.name
    );
  }
);
