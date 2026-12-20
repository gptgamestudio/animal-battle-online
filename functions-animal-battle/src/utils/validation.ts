import { createHash } from "node:crypto";
import { HttpsError } from "firebase-functions/v2/https";
import {
  AnimalId,
  ArenaStage,
  isValidAnimalId,
  isValidArenaStage,
  UPGRADE_STATS,
  UpgradeStatKey,
} from "../config/catalog.js";

const VALID_ID_REGEX = /^[a-zA-Z0-9_-]{1,128}$/;

export function assertValidDocId(value: unknown, fieldName = "id"): string {
  if (typeof value !== "string" || !VALID_ID_REGEX.test(value)) {
    throw new HttpsError("invalid-argument", `Invalid ${fieldName}.`);
  }
  return value;
}

export function assertAnimalId(value: unknown): AnimalId {
  if (!isValidAnimalId(value)) {
    throw new HttpsError("invalid-argument", "Invalid animalId.");
  }
  return value;
}

export function assertArenaStage(value: unknown): ArenaStage {
  if (!isValidArenaStage(value)) {
    throw new HttpsError("invalid-argument", "Invalid stage.");
  }
  return value;
}

export function assertUpgradeStat(value: unknown): UpgradeStatKey {
  if (
    typeof value !== "string" ||
    !(UPGRADE_STATS as readonly string[]).includes(value)
  ) {
    throw new HttpsError("invalid-argument", "Invalid statKey.");
  }
  return value as UpgradeStatKey;
}

export function assertPublicMatchMode(value: unknown): "ranked" | "casual" {
  if (value !== "ranked" && value !== "casual") {
    throw new HttpsError(
      "invalid-argument",
      "Public match mode must be 'ranked' or 'casual'."
    );
  }
  return value;
}

function stripControlChars(input: string): string {
  let out = "";
  for (let i = 0; i < input.length; i++) {
    const code = input.charCodeAt(i);
    if (code >= 0x20 && code !== 0x7f) {
      out += input[i];
    }
  }
  return out;
}

export function sanitizeDisplayName(
  raw: unknown,
  fallback = "ApexFighter"
): string {
  if (typeof raw !== "string") return fallback;
  const cleaned = stripControlChars(raw).trim().slice(0, 36);
  return cleaned.length > 0 ? cleaned : fallback;
}

export function normalizeAndValidateDisplayName(raw: unknown): string {
  if (typeof raw !== "string") {
    throw new HttpsError("invalid-argument", "displayName must be a string.");
  }
  const cleaned = stripControlChars(raw).trim();
  if (cleaned.length < 1 || cleaned.length > 36) {
    throw new HttpsError(
      "invalid-argument",
      "displayName must be 1 to 36 characters."
    );
  }
  return cleaned;
}

export function normalizeRoomCode(raw: unknown): string {
  if (typeof raw !== "string") return "";
  return raw.replace(/\s+/g, "").toUpperCase();
}

export function sha256Hex(input: string): string {
  return createHash("sha256").update(input, "utf8").digest("hex");
}

export function pairKey(uidA: string, uidB: string): string {
  return uidA < uidB ? `${uidA}_${uidB}` : `${uidB}_${uidA}`;
}
