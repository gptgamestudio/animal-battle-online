import { FieldValue, Timestamp } from "firebase-admin/firestore";
import { HttpsError, onCall } from "firebase-functions/v2/https";
import {
  getDb,
  getAuthClient,
  callableOptions,
  shouldDeleteAuthUser,
} from "../config/firebase.js";
import type { MatchDocument } from "../types.js";
import {
  readSettlementDependenciesTx,
  settleMatchInTx,
} from "./settlement.js";
import { requireAuthUid, logAppCheckTelemetry } from "../utils/errors.js";
import { sha256Hex } from "../utils/validation.js";

const REAUTH_MAX_AGE_SECONDS = 300;
const CHUNK_SIZE = 400;

async function deleteCollectionInChunks(
  colRef: FirebaseFirestore.CollectionReference
): Promise<number> {
  const db = getDb();
  let deleted = 0;
  while (true) {
    const snap = await colRef.limit(CHUNK_SIZE).get();
    if (snap.empty) break;
    const batch = db.batch();
    for (const d of snap.docs) {
      batch.delete(d.ref);
    }
    await batch.commit();
    deleted += snap.size;
    if (snap.size < CHUNK_SIZE) break;
  }
  return deleted;
}

export async function deleteUserAccountForUid(
  uid: string,
  input: {
    confirmationPhrase?: unknown;
    authTimeSeconds?: number;
  }
): Promise<{
  deleted: boolean;
  battlesDeleted: number;
  authUserDeleted: boolean;
}> {
  if (input.confirmationPhrase !== "DELETE") {
    throw new HttpsError(
      "invalid-argument",
      "Confirmation phrase must equal 'DELETE'."
    );
  }

  const nowSec = Math.floor(Timestamp.now().toMillis() / 1000);
  const authTime = input.authTimeSeconds ?? 0;
  if (!authTime || nowSec - authTime > REAUTH_MAX_AGE_SECONDS) {
    throw new HttpsError("failed-precondition", "REAUTH_REQUIRED");
  }

  const db = getDb();

  // 1. Handle caller's matches first: forfeit active matches so opponent receives fair settlement!
  const callerMatchesSnap = await db
    .collection("matches")
    .where("memberUids", "array-contains", uid)
    .get();

  for (const docSnap of callerMatchesSnap.docs) {
    const matchId = docSnap.id;
    await db.runTransaction(async (tx) => {
      const matchSnap = await tx.get(docSnap.ref);
      if (!matchSnap.exists) return;
      const match = matchSnap.data() as MatchDocument;

      if (match.status === "waiting" && match.player1Uid === uid) {
        tx.set(
          docSnap.ref,
          {
            status: "abandoned",
            nextDeadlineAt: null,
            player1Name: "Deleted Fighter",
            updatedAt: FieldValue.serverTimestamp(),
          },
          { merge: true }
        );
        if (typeof match.roomCode === "string" && match.roomCode.length > 0) {
          tx.delete(
            db.collection("privateRoomLookup").doc(sha256Hex(match.roomCode))
          );
        }
        return;
      }

      if (match.status === "active" && match.settledAt == null) {
        const reads = await readSettlementDependenciesTx(
          tx,
          matchId,
          match.player1Uid,
          match.player2Uid
        );
        const oppUid =
          match.player1Uid === uid ? match.player2Uid ?? null : match.player1Uid;
        const nextP1Wins =
          match.player1Uid === uid ? match.p1RoundWins : 2;
        const nextP2Wins =
          match.player2Uid === uid ? match.p2RoundWins : 2;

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
      }

      // Anonymize caller's displayName on retained match record
      const anonField =
        match.player1Uid === uid
          ? { player1Name: "Deleted Fighter" }
          : match.player2Uid === uid
            ? { player2Name: "Deleted Fighter" }
            : {};
      if (Object.keys(anonField).length > 0) {
        tx.set(docSnap.ref, anonField, { merge: true });
      }
    });
  }

  // 2. Delete /users/{uid}/battles/*
  const battlesDeleted = await deleteCollectionInChunks(
    db.collection("users").doc(uid).collection("battles")
  );

  // 3. Delete invites involving uid + scrub pairCooldowns referencing uid
  const [fromInvites, toInvites, pairDocs] = await Promise.all([
    db.collection("invites").where("fromUid", "==", uid).get(),
    db.collection("invites").where("toUid", "==", uid).get(),
    db.collection("pairCooldowns").where("uids", "array-contains", uid).get(),
  ]);

  const cleanupBatch = db.batch();
  for (const inv of [...fromInvites.docs, ...toInvites.docs]) {
    cleanupBatch.delete(inv.ref);
  }
  for (const pair of pairDocs.docs) {
    cleanupBatch.delete(pair.ref);
  }
  cleanupBatch.delete(db.collection("users").doc(uid));
  cleanupBatch.delete(db.collection("presence").doc(uid));
  cleanupBatch.delete(db.collection("leaderboard").doc(uid));
  cleanupBatch.delete(db.collection("rateLimits").doc(uid));
  cleanupBatch.delete(db.collection("userRestrictions").doc(uid));
  await cleanupBatch.commit();

  // 4. Shared Firebase Auth deletion gated by Decision #2 toggle
  let authUserDeleted = false;
  if (shouldDeleteAuthUser()) {
    await getAuthClient().deleteUser(uid);
    authUserDeleted = true;
  }

  return {
    deleted: true,
    battlesDeleted,
    authUserDeleted,
  };
}

export const aboDeleteUserAccount = onCall(
  callableOptions({
    consumeAppCheckToken: true,
    timeoutSeconds: 60,
    memory: "512MiB",
  }),
  async (request) => {
    logAppCheckTelemetry("aboDeleteUserAccount", request);
    const uid = requireAuthUid(request);
    const data = (request.data ?? {}) as Record<string, unknown>;
    const authTime =
      typeof request.auth?.token?.auth_time === "number"
        ? request.auth.token.auth_time
        : 0;
    return deleteUserAccountForUid(uid, {
      confirmationPhrase: data.confirmationPhrase,
      authTimeSeconds: authTime,
    });
  }
);
