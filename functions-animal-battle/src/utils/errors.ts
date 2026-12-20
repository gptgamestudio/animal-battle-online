import { HttpsError } from "firebase-functions/v2/https";
import type { CallableRequest } from "firebase-functions/v2/https";

export function requireAuthUid(request: CallableRequest<any>): string {
  const uid = request.auth?.uid;
  if (!uid || typeof uid !== "string" || uid.length > 128) {
    throw new HttpsError("unauthenticated", "Authentication required.");
  }
  return uid;
}

export function logStructuredError(
  event: string,
  payload: Record<string, unknown>
): void {
  console.error(JSON.stringify({ severity: "ERROR", event, ...payload }));
}

export function logStructuredWarning(
  event: string,
  payload: Record<string, unknown>
): void {
  console.warn(JSON.stringify({ severity: "WARNING", event, ...payload }));
}

export function logStructuredInfo(
  event: string,
  payload: Record<string, unknown>
): void {
  console.info(JSON.stringify({ severity: "INFO", event, ...payload }));
}

export function logAppCheckTelemetry(
  callableName: string,
  request: CallableRequest<any>
): void {
  const hasAppCheck = Boolean(request.app);
  if (!hasAppCheck) {
    logStructuredInfo("ABO_APP_CHECK_MISSING_TOKEN", {
      callable: callableName,
      uid: request.auth?.uid ?? null,
    });
  }
}
