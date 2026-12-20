import { FieldValue } from "firebase-admin/firestore";
import { onCall } from "firebase-functions/v2/https";
import { getDb, callableOptions } from "../config/firebase.js";
import { DEFAULT_UNLOCKED_ANIMALS, isValidAnimalId } from "../config/catalog.js";
import { requireAuthUid, logAppCheckTelemetry } from "../utils/errors.js";
import {
  assertAnimalId,
  normalizeAndValidateDisplayName,
  sanitizeDisplayName,
} from "../utils/validation.js";
import { HttpsError } from "firebase-functions/v2/https";

export async function ensureProfileForUid(
  uid: string,
  authDisplayName?: unknown
): Promise<{
  created: boolean;
  profile: Record<string, any>;
}> {
  const db = getDb();
  const userRef = db.collection("users").doc(uid);
  const lbRef = db.collection("leaderboard").doc(uid);
  const presRef = db.collection("presence").doc(uid);

  const fallbackName = sanitizeDisplayName(authDisplayName, "ApexFighter");

  return db.runTransaction(async (tx) => {
    const [userSnap, lbSnap, presSnap] = await Promise.all([
      tx.get(userRef),
      tx.get(lbRef),
      tx.get(presRef),
    ]);

    if (userSnap.exists) {
      const existing = userSnap.data() ?? {};
      const unlocked = Array.isArray(existing.unlockedAnimals)
        ? existing.unlockedAnimals.filter((id: unknown) => isValidAnimalId(id))
        : [];
      const safeAnimal =
        isValidAnimalId(existing.selectedAnimal) &&
        (unlocked.length === 0 || unlocked.includes(existing.selectedAnimal))
          ? existing.selectedAnimal
          : "LION";
      if (!lbSnap.exists) {
        tx.set(lbRef, {
          userId: uid,
          displayName: sanitizeDisplayName(existing.displayName, fallbackName),
          favoriteAnimal: safeAnimal,
          rankPoints: Number(existing.rankPoints ?? 1000),
          wins: Number(existing.wins ?? 0),
          losses: Number(existing.losses ?? 0),
          level: Number(existing.level ?? 1),
          updatedAt: FieldValue.serverTimestamp(),
        });
      }
      if (!presSnap.exists) {
        tx.set(presRef, {
          userId: uid,
          displayName: sanitizeDisplayName(existing.displayName, fallbackName),
          animalId: safeAnimal,
          rankPoints: Number(existing.rankPoints ?? 1000),
          level: Number(existing.level ?? 1),
          status: "online",
          lobbyVisible: true,
          currentMatchId: null,
          updatedAt: FieldValue.serverTimestamp(),
        });
      }
      return {
        created: false,
        profile: { id: uid, ...existing },
      };
    }

    const initialProfile = {
      userId: uid,
      displayName: fallbackName,
      coins: 300,
      xp: 0,
      level: 1,
      rankPoints: 1000,
      wins: 0,
      losses: 0,
      selectedAnimal: "LION",
      unlockedAnimals: [...DEFAULT_UNLOCKED_ANIMALS],
      animalUpgrades: {},
      createdAt: FieldValue.serverTimestamp(),
      updatedAt: FieldValue.serverTimestamp(),
    };

    tx.set(userRef, initialProfile);
    tx.set(lbRef, {
      userId: uid,
      displayName: fallbackName,
      favoriteAnimal: "LION",
      rankPoints: 1000,
      wins: 0,
      losses: 0,
      level: 1,
      updatedAt: FieldValue.serverTimestamp(),
    });
    tx.set(presRef, {
      userId: uid,
      displayName: fallbackName,
      animalId: "LION",
      rankPoints: 1000,
      level: 1,
      status: "online",
      lobbyVisible: true,
      currentMatchId: null,
      updatedAt: FieldValue.serverTimestamp(),
    });

    return {
      created: true,
      profile: {
        id: uid,
        userId: uid,
        displayName: fallbackName,
        coins: 300,
        xp: 0,
        level: 1,
        rankPoints: 1000,
        wins: 0,
        losses: 0,
        selectedAnimal: "LION",
        unlockedAnimals: [...DEFAULT_UNLOCKED_ANIMALS],
        animalUpgrades: {},
      },
    };
  });
}

export async function updateProfileCustomizationForUid(
  uid: string,
  input: { displayName?: unknown; selectedAnimal?: unknown }
): Promise<{ displayName: string; selectedAnimal: string }> {
  const hasName = input?.displayName !== undefined && input?.displayName !== null;
  const hasAnimal =
    input?.selectedAnimal !== undefined && input?.selectedAnimal !== null;

  if (!hasName && !hasAnimal) {
    throw new HttpsError(
      "invalid-argument",
      "Provide displayName and/or selectedAnimal."
    );
  }

  const nextName = hasName
    ? normalizeAndValidateDisplayName(input.displayName)
    : undefined;
  const nextAnimal = hasAnimal ? assertAnimalId(input.selectedAnimal) : undefined;

  const db = getDb();
  const userRef = db.collection("users").doc(uid);
  const lbRef = db.collection("leaderboard").doc(uid);
  const presRef = db.collection("presence").doc(uid);

  return db.runTransaction(async (tx) => {
    const [userSnap, presSnap] = await Promise.all([
      tx.get(userRef),
      tx.get(presRef),
    ]);

    if (!userSnap.exists) {
      throw new HttpsError("not-found", "User profile not initialized.");
    }

    const user = userSnap.data() ?? {};
    const unlocked: string[] = Array.isArray(user.unlockedAnimals)
      ? user.unlockedAnimals
      : [...DEFAULT_UNLOCKED_ANIMALS];

    if (nextAnimal && !unlocked.includes(nextAnimal)) {
      throw new HttpsError(
        "failed-precondition",
        "Cannot select a locked animal."
      );
    }

    const resolvedName = nextName ?? String(user.displayName ?? "ApexFighter");
    const resolvedAnimal =
      nextAnimal ?? String(user.selectedAnimal ?? "LION");

    tx.set(
      userRef,
      {
        displayName: resolvedName,
        selectedAnimal: resolvedAnimal,
        updatedAt: FieldValue.serverTimestamp(),
      },
      { merge: true }
    );

    tx.set(
      lbRef,
      {
        userId: uid,
        displayName: resolvedName,
        favoriteAnimal: resolvedAnimal,
        rankPoints: Number(user.rankPoints ?? 1000),
        wins: Number(user.wins ?? 0),
        losses: Number(user.losses ?? 0),
        level: Number(user.level ?? 1),
        updatedAt: FieldValue.serverTimestamp(),
      },
      { merge: true }
    );

    if (presSnap.exists) {
      tx.set(
        presRef,
        {
          displayName: resolvedName,
          animalId: resolvedAnimal,
          updatedAt: FieldValue.serverTimestamp(),
        },
        { merge: true }
      );
    }

    return {
      displayName: resolvedName,
      selectedAnimal: resolvedAnimal,
    };
  });
}

export const aboEnsureProfile = onCall(callableOptions(), async (request) => {
  logAppCheckTelemetry("aboEnsureProfile", request);
  const uid = requireAuthUid(request);
  return ensureProfileForUid(uid, request.auth?.token?.name);
});

export const aboUpdateProfileCustomization = onCall(
  callableOptions(),
  async (request) => {
    logAppCheckTelemetry("aboUpdateProfileCustomization", request);
    const uid = requireAuthUid(request);
    const data = (request.data ?? {}) as Record<string, unknown>;
    return updateProfileCustomizationForUid(uid, {
      displayName: data.displayName,
      selectedAnimal: data.selectedAnimal,
    });
  }
);
