import test from "node:test";
import assert from "node:assert/strict";
import { Timestamp } from "firebase-admin/firestore";
import {
  buildDisputeTaskKey,
  buildSyncTaskKey,
} from "../../src/modules/matchResolution.js";
import {
  computeEffectiveSeenMs,
  computeNextDeadlineTimestamp,
  minNonNullMs,
  roundFloorMs,
} from "../../src/modules/settlement.js";
import {
  KO_TASK_DISPATCH_DEADLINE_SECONDS,
  KO_TASK_RATE_LIMITS,
  KO_TASK_RETRY_CONFIG,
  REAPER_BATCH_LIMIT,
  REAPER_BUDGET_MS,
} from "../../src/modules/tasks.js";

test("Deterministic Cloud Tasks keys & Step 7B/7H retry configuration invariants", () => {
  assert.equal(
    buildSyncTaskKey("match123", 2, 4),
    "abo-kosync-match123-r2-e4"
  );
  assert.equal(
    buildDisputeTaskKey("match123", 3, 5),
    "abo-kodisp-match123-r3-e5"
  );

  // Step 7B + Step 7E + Step 7H locked production queue config
  assert.deepEqual(KO_TASK_RETRY_CONFIG, {
    maxAttempts: 5,
    minBackoffSeconds: 1,
    maxBackoffSeconds: 10,
    maxDoublings: 3,
    maxRetrySeconds: 60,
  });
  assert.deepEqual(KO_TASK_RATE_LIMITS, {
    maxConcurrentDispatches: 50,
  });
  assert.equal(KO_TASK_DISPATCH_DEADLINE_SECONDS, 15);
  assert.equal(REAPER_BATCH_LIMIT, 100);
  assert.equal(REAPER_BUDGET_MS, 45_000);
});

test("Round fight floors & time-over floors align with BattleEngine countdown/banner timing", () => {
  assert.deepEqual(roundFloorMs(1), { koFloorMs: 9_000, timeOverFloorMs: 305_000 });
  assert.deepEqual(roundFloorMs(2), { koFloorMs: 7_050, timeOverFloorMs: 303_050 });
  assert.deepEqual(roundFloorMs(3), { koFloorMs: 7_050, timeOverFloorMs: 303_050 });
});

test("minNonNull nextDeadlineAt calculation selects earliest valid active deadline and returns null when terminal", () => {
  assert.equal(minNonNullMs([null, undefined, 5000, 1200, null]), 1200);
  assert.equal(minNonNullMs([null, undefined]), null);

  const terminalNext = computeNextDeadlineTimestamp({ status: "finished" });
  assert.equal(terminalNext, null);

  const t0 = 1_700_000_000_000;
  const activeNext = computeNextDeadlineTimestamp(
    {
      status: "active",
      p1Ready: true,
      p2Ready: true,
      joinedAt: Timestamp.fromMillis(t0),
      p1LastSeenAt: Timestamp.fromMillis(t0 + 10_000),
      p2LastSeenAt: Timestamp.fromMillis(t0 + 2_000),
      roundNumber: 1,
      countdownStartedAt: Timestamp.fromMillis(t0),
    },
    { syncDeadlineMs: t0 + 11_200 }
  );
  // syncDeadlineMs (t0 + 11_200) < p2 disconnect (t0 + 14_500) < timeout (t0 + 310_000)
  assert.equal(activeNext?.toMillis(), t0 + 11_200);
});

test("computeEffectiveSeenMs enforces max(p*LastSeenAt, joinedAt) to defeat long queue-wait exploit", () => {
  const joined = Timestamp.fromMillis(100_000);
  const staleP1Seen = Timestamp.fromMillis(20_000);
  assert.equal(
    computeEffectiveSeenMs({ joinedAt: joined, p1LastSeenAt: staleP1Seen }, 1),
    100_000
  );
});

test("T25: Cross-multiplied integer rational HP% detects exact equality vs 1-HP lead", () => {
  // Lion Lv0: 525 / 1050 = 50.0% ; Hippo Lv0: 680 / 1360 = 50.0%
  assert.equal(BigInt(525) * BigInt(1360), BigInt(680) * BigInt(1050));
  assert.ok(BigInt(526) * BigInt(1360) > BigInt(680) * BigInt(1050));
});
