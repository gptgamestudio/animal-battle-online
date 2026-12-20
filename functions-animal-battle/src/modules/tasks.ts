import { Timestamp } from "firebase-admin/firestore";
import { getFunctions } from "firebase-admin/functions";
import { onTaskDispatched } from "firebase-functions/v2/tasks";
import { onSchedule } from "firebase-functions/v2/scheduler";
import { DB_ID, FUNCTIONS_REGION, getDb } from "../config/firebase.js";
import type { KoTaskPayload, MatchDocument } from "../types.js";
import {
  resolveMatchDeadlinesInTx,
  type DeferredEnqueueTask,
} from "./matchResolution.js";
import {
  logStructuredError,
  logStructuredInfo,
  logStructuredWarning,
} from "../utils/errors.js";

export const KO_TASK_RETRY_CONFIG = {
  maxAttempts: 5,
  minBackoffSeconds: 1,
  maxBackoffSeconds: 10,
  maxDoublings: 3,
  maxRetrySeconds: 60,
} as const;

export const KO_TASK_RATE_LIMITS = {
  maxConcurrentDispatches: 50,
} as const;

export const KO_TASK_DISPATCH_DEADLINE_SECONDS = 15;
export const REAPER_BATCH_LIMIT = 100;
export const REAPER_BUDGET_MS = 45_000;

export type TaskEnqueueFn = (
  functionName: "aboResolveKoSyncTask" | "aboResolveKoDisputeTask",
  payload: KoTaskPayload,
  options: {
    id: string;
    scheduleTime: Date;
    dispatchDeadlineSeconds: number;
  }
) => Promise<void>;

let customTaskEnqueuer: TaskEnqueueFn | null = null;

export function setTaskEnqueuerForTests(fn: TaskEnqueueFn | null): void {
  customTaskEnqueuer = fn;
}

function isAlreadyExistsError(err: unknown): boolean {
  if (!err || typeof err !== "object") return false;
  const e = err as Record<string, any>;
  return (
    e.code === 6 ||
    e.code === "ALREADY_EXISTS" ||
    e.code === "functions/task-already-exists" ||
    String(e.message ?? "").includes("ALREADY_EXISTS") ||
    String(e.message ?? "").includes("task-already-exists")
  );
}

async function defaultTaskEnqueue(
  functionName: "aboResolveKoSyncTask" | "aboResolveKoDisputeTask",
  payload: KoTaskPayload,
  options: {
    id: string;
    scheduleTime: Date;
    dispatchDeadlineSeconds: number;
  }
): Promise<void> {
  const queueName = `locations/${FUNCTIONS_REGION}/functions/${functionName}`;
  const queue = getFunctions().taskQueue(queueName);
  await queue.enqueue(payload, options);
}

function sleep(ms: number): Promise<void> {
  return new Promise((resolve) => setTimeout(resolve, ms));
}

export async function enqueueKoTask(task: DeferredEnqueueTask): Promise<boolean> {
  const functionName =
    task.payload.kind === "sync"
      ? "aboResolveKoSyncTask"
      : "aboResolveKoDisputeTask";
  const enqueuer = customTaskEnqueuer ?? defaultTaskEnqueue;
  const taskOptions = {
    id: task.taskKey,
    scheduleTime: new Date(task.scheduleMs),
    dispatchDeadlineSeconds: KO_TASK_DISPATCH_DEADLINE_SECONDS,
  };

  let lastErr: unknown = null;
  for (let attempt = 0; attempt < 2; attempt++) {
    try {
      await enqueuer(functionName, task.payload, taskOptions);
      try {
        await getDb()
          .collection("matches")
          .doc(task.payload.matchId)
          .update({
            "koClaims.dispatchStatus": "ENQUEUED",
          });
      } catch {
        // Best-effort status marker only
      }
      return true;
    } catch (err) {
      if (isAlreadyExistsError(err)) {
        return true;
      }
      lastErr = err;
      if (attempt === 0) {
        await sleep(250);
      }
    }
  }

  try {
    await getDb()
      .collection("matches")
      .doc(task.payload.matchId)
      .update({
        "koClaims.dispatchStatus": "ENQUEUE_FAILED",
      });
  } catch {
    // Match may already be settled/removed
  }

  logStructuredError("ABO_TASK_ENQUEUE_FAILED", {
    matchId: task.payload.matchId,
    round: task.payload.round,
    koEpoch: task.payload.koEpoch,
    kind: task.payload.kind,
    taskKey: task.taskKey,
    error: lastErr instanceof Error ? lastErr.message : String(lastErr),
  });
  return false;
}

export async function handleKoTaskDispatch(
  payload: KoTaskPayload,
  meta?: { retryCount?: number }
): Promise<void> {
  const matchId = payload?.matchId;
  if (!matchId || typeof matchId !== "string") {
    return;
  }

  const db = getDb();
  const matchRef = db.collection("matches").doc(matchId);

  try {
    const res = await db.runTransaction(async (tx) => {
      const snap = await tx.get(matchRef);
      if (!snap.exists) {
        return { action: "terminal" as const, deferredTask: null };
      }
      const match = snap.data() as MatchDocument;
      // Stale task epoch/round/terminal guard -> exit cleanly (200 OK)
      if (
        match.status !== "active" ||
        match.settledAt != null ||
        match.roundNumber !== payload.round ||
        (match.koEpoch ?? 1) !== payload.koEpoch
      ) {
        return { action: "terminal" as const, deferredTask: null };
      }

      const serverNowMs = Timestamp.now().toMillis();
      return resolveMatchDeadlinesInTx({
        tx,
        matchId,
        match,
        serverNowMs,
      });
    });

    if (res.deferredTask) {
      await enqueueKoTask(res.deferredTask);
    }
  } catch (err) {
    const retryCount = meta?.retryCount ?? 0;
    if (retryCount >= KO_TASK_RETRY_CONFIG.maxAttempts - 1) {
      logStructuredError("ABO_TASK_DISPATCH_EXHAUSTED", {
        matchId,
        round: payload.round,
        koEpoch: payload.koEpoch,
        kind: payload.kind,
        retryCount,
        error: err instanceof Error ? err.message : String(err),
      });
    }
    throw err;
  }
}

export async function sweepOverdueDeadlinesOnce(): Promise<{
  scanned: number;
  resolved: number;
  hitLimitOrBudget: boolean;
}> {
  const db = getDb();
  const startedAtMs = Date.now();
  const nowTs = Timestamp.now();

  const snap = await db
    .collection("matches")
    .where("status", "==", "active")
    .where("nextDeadlineAt", "<=", nowTs)
    .limit(REAPER_BATCH_LIMIT)
    .get();

  let resolved = 0;
  let hitBudget = false;
  const followUpTasks: DeferredEnqueueTask[] = [];

  for (const docSnap of snap.docs) {
    if (Date.now() - startedAtMs >= REAPER_BUDGET_MS) {
      hitBudget = true;
      break;
    }

    try {
      const outcome = await db.runTransaction(async (tx) => {
        const liveSnap = await tx.get(docSnap.ref);
        if (!liveSnap.exists) return null;
        const match = liveSnap.data() as MatchDocument;
        const serverNowMs = Timestamp.now().toMillis();
        const deadlineMs = match.nextDeadlineAt?.toMillis?.() ?? serverNowMs;
        const overdueLagMs = Math.max(0, serverNowMs - deadlineMs);

        const res = await resolveMatchDeadlinesInTx({
          tx,
          matchId: docSnap.id,
          match,
          serverNowMs,
        });
        return { res, overdueLagMs };
      });

      if (outcome && outcome.res.action !== "noop" && outcome.res.action !== "terminal") {
        resolved += 1;
        logStructuredWarning("ABO_REAPER_SETTLED_OVERDUE", {
          matchId: docSnap.id,
          action: outcome.res.action,
          overdueLagMs: outcome.overdueLagMs,
          database: DB_ID,
        });
        if (outcome.res.deferredTask) {
          followUpTasks.push(outcome.res.deferredTask);
        }
      }
    } catch (err) {
      logStructuredError("ABO_REAPER_DOC_ERROR", {
        matchId: docSnap.id,
        error: err instanceof Error ? err.message : String(err),
      });
    }
  }

  for (const task of followUpTasks) {
    await enqueueKoTask(task);
  }

  const hitLimitOrBudget = snap.size >= REAPER_BATCH_LIMIT || hitBudget;
  if (hitLimitOrBudget) {
    logStructuredWarning("ABO_REAPER_SETTLED_OVERDUE", {
      backlogOverflow: true,
      scanned: snap.size,
      resolved,
      hitBudget,
    });
  } else if (resolved > 0) {
    logStructuredInfo("ABO_REAPER_SWEEP_SUMMARY", {
      scanned: snap.size,
      resolved,
      elapsedMs: Date.now() - startedAtMs,
    });
  }

  return {
    scanned: snap.size,
    resolved,
    hitLimitOrBudget,
  };
}

export const aboResolveKoSyncTask = onTaskDispatched<KoTaskPayload>(
  {
    region: FUNCTIONS_REGION,
    retryConfig: KO_TASK_RETRY_CONFIG,
    rateLimits: KO_TASK_RATE_LIMITS,
    timeoutSeconds: 30,
    memory: "256MiB",
  },
  async (req) => {
    await handleKoTaskDispatch(req.data, { retryCount: req.retryCount });
  }
);

export const aboResolveKoDisputeTask = onTaskDispatched<KoTaskPayload>(
  {
    region: FUNCTIONS_REGION,
    retryConfig: KO_TASK_RETRY_CONFIG,
    rateLimits: KO_TASK_RATE_LIMITS,
    timeoutSeconds: 30,
    memory: "256MiB",
  },
  async (req) => {
    await handleKoTaskDispatch(req.data, { retryCount: req.retryCount });
  }
);

export const aboSweepOverdueDeadlines = onSchedule(
  {
    schedule: "every 1 minutes",
    region: FUNCTIONS_REGION,
    timeoutSeconds: 60,
    memory: "256MiB",
  },
  async () => {
    await sweepOverdueDeadlinesOnce();
  }
);
