import { getApp, getApps, initializeApp } from "firebase-admin/app";
import { Firestore, getFirestore } from "firebase-admin/firestore";
import { getAuth, Auth } from "firebase-admin/auth";
import type { CallableOptions } from "firebase-functions/v2/https";

export const DB_ID =
  "ai-studio-android-animalba-e59b50fb-cbd6-46f4-b271-21c7a7ee0462";

export const FUNCTIONS_REGION =
  process.env.ABO_FUNCTIONS_REGION?.trim() || "asia-east1";

export function isAppCheckEnforced(): boolean {
  return process.env.ABO_ENFORCE_APP_CHECK === "true";
}

export function isEpochInSyncEnforced(): boolean {
  return process.env.ABO_ENFORCE_EPOCH_IN_SYNC === "true";
}

export function shouldDeleteAuthUser(): boolean {
  return process.env.ABO_DELETE_AUTH_USER === "true";
}

let cachedDb: Firestore | null = null;

export function getFirebaseApp() {
  return getApps().length > 0 ? getApp() : initializeApp();
}

export function getDb(): Firestore {
  const app = getFirebaseApp();
  if (!cachedDb) {
    cachedDb = getFirestore(app, DB_ID);
  }
  return cachedDb;
}

export function resetCachedDbForTests(): void {
  cachedDb = null;
}

export function getAuthClient(): Auth {
  return getAuth(getFirebaseApp());
}

export function callableOptions(opts?: {
  consumeAppCheckToken?: boolean;
  timeoutSeconds?: number;
  memory?: "256MiB" | "512MiB";
}): CallableOptions {
  const enforce = isAppCheckEnforced();
  return {
    region: FUNCTIONS_REGION,
    maxInstances: 15,
    concurrency: 40,
    timeoutSeconds: opts?.timeoutSeconds ?? 30,
    memory: opts?.memory ?? "256MiB",
    enforceAppCheck: enforce,
    ...(enforce && opts?.consumeAppCheckToken
      ? { consumeAppCheckToken: true }
      : {}),
  };
}
