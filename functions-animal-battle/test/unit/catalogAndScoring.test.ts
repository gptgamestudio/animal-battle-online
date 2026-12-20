import test from "node:test";
import assert from "node:assert/strict";
import {
  ANIMAL_CATALOG,
  ANIMAL_IDS,
  computeEloDelta,
  computeLevelAndXp,
  resolveServerFighterSnapshot,
  upgradeCost,
  xpNeededForLevel,
} from "../../src/config/catalog.js";
import {
  computeRoundTransitionOutcome,
  type RoundWinnerInput,
} from "../../src/modules/settlement.js";
import {
  computeServerRewards,
  evaluatePairwiseCollusion,
} from "../../src/modules/anticheat.js";

test("Catalog parity: 10 animals, base stats, unlock costs, upgrade & XP formulas match GameModels.kt", () => {
  assert.equal(ANIMAL_IDS.length, 10);
  assert.equal(ANIMAL_CATALOG.LION.baseHp, 1050);
  assert.equal(ANIMAL_CATALOG.LION.baseAttack, 92);
  assert.equal(ANIMAL_CATALOG.LION.unlockCost, 0);
  assert.equal(ANIMAL_CATALOG.RHINOCEROS.baseHp, 1260);
  assert.equal(ANIMAL_CATALOG.RHINOCEROS.unlockCost, 450);
  assert.equal(ANIMAL_CATALOG.HIPPOPOTAMUS.baseHp, 1360);
  assert.equal(ANIMAL_CATALOG.BLACK_PANTHER.baseHp, 920);
  assert.equal(upgradeCost(0), 80);
  assert.equal(upgradeCost(9), 665);
  assert.equal(xpNeededForLevel(1), 120);
  assert.equal(xpNeededForLevel(5), 420);
});

test("Multi-level XP loop advances multiple levels cleanly and caps at 200", () => {
  const res = computeLevelAndXp(1, 0, 500);
  // L1->L2 costs 120 (380 left), L2->L3 costs 195 (185 left < 270) => Level 3, XP 185
  assert.equal(res.level, 3);
  assert.equal(res.xp, 185);

  const capped = computeLevelAndXp(200, 100, 50_000);
  assert.equal(capped.level, 200);
});

test("Option 6B: ranked forces 0 upgrades & baseHp, while casual/private clamp [0..10] upgrades", () => {
  const userData = {
    selectedAnimal: "LION",
    unlockedAnimals: ["LION", "TIGER", "WOLF"],
    level: 8,
    animalUpgrades: {
      LION_hp: 10,
      LION_atk: 9,
      LION_def: 8,
      LION_spd: 7,
    },
  };

  const rankedSnap = resolveServerFighterSnapshot(userData, "ranked");
  assert.deepEqual(rankedSnap.upgrades, { hp: 0, atk: 0, def: 0, spd: 0 });
  assert.equal(rankedSnap.maxHp, 1050);

  const casualSnap = resolveServerFighterSnapshot(userData, "casual");
  assert.deepEqual(casualSnap.upgrades, { hp: 10, atk: 9, def: 8, spd: 7 });
  assert.equal(casualSnap.maxHp, 1050 + 10 * 85);

  const tampered = resolveServerFighterSnapshot(
    {
      ...userData,
      animalUpgrades: {
        LION_hp: 99,
        LION_atk: -5,
        LION_def: "hacked",
        LION_spd: 4.8,
      },
    },
    "private"
  );
  assert.deepEqual(tampered.upgrades, { hp: 10, atk: 0, def: 0, spd: 4 });
  assert.equal(tampered.maxHp, 1900);
  assert.ok(tampered.outOfBoundsUpgrades.length >= 3);
});

test("Elo calculation respects placement K=40 vs K=32 and clamps [8..45]", () => {
  assert.equal(computeEloDelta(1000, 1000, 0), 20);
  assert.equal(computeEloDelta(1000, 1000, 12), 16);
  assert.equal(computeEloDelta(2500, 500, 20), 8);
  assert.equal(computeEloDelta(500, 2500, 2), 40);
  assert.equal(computeEloDelta(500, 2500, 15), 32);
});

test("Canonical 24-Row Best-of-3 Transition Matrix T01-T24", () => {
  interface Case {
    id: string;
    round: number;
    p1: number;
    p2: number;
    winner: RoundWinnerInput;
    cause: "ko" | "time_over";
    expNextRound: number;
    expP1: number;
    expP2: number;
    expTerminal: boolean;
    expWinnerUid: string | null;
    expFinish: string | null;
    expOutcome: string;
  }

  const cases: Case[] = [
    // Round 1 (3 cases)
    { id: "T01", round: 1, p1: 0, p2: 0, winner: "p1", cause: "ko", expNextRound: 2, expP1: 1, expP2: 0, expTerminal: false, expWinnerUid: null, expFinish: null, expOutcome: "p1_ko" },
    { id: "T02", round: 1, p1: 0, p2: 0, winner: "p2", cause: "time_over", expNextRound: 2, expP1: 0, expP2: 1, expTerminal: false, expWinnerUid: null, expFinish: null, expOutcome: "p2_time_over" },
    { id: "T03", round: 1, p1: 0, p2: 0, winner: "tie", cause: "ko", expNextRound: 2, expP1: 0, expP2: 0, expTerminal: false, expWinnerUid: null, expFinish: null, expOutcome: "double_ko" },

    // Round 2 (9 cases)
    { id: "T04", round: 2, p1: 1, p2: 0, winner: "p1", cause: "ko", expNextRound: 2, expP1: 2, expP2: 0, expTerminal: true, expWinnerUid: "p1", expFinish: "ko", expOutcome: "p1_ko" },
    { id: "T05", round: 2, p1: 1, p2: 0, winner: "p2", cause: "ko", expNextRound: 3, expP1: 1, expP2: 1, expTerminal: false, expWinnerUid: null, expFinish: null, expOutcome: "p2_ko" },
    { id: "T06", round: 2, p1: 1, p2: 0, winner: "tie", cause: "time_over", expNextRound: 3, expP1: 1, expP2: 0, expTerminal: false, expWinnerUid: null, expFinish: null, expOutcome: "time_over_tie" },
    { id: "T07", round: 2, p1: 0, p2: 1, winner: "p1", cause: "time_over", expNextRound: 3, expP1: 1, expP2: 1, expTerminal: false, expWinnerUid: null, expFinish: null, expOutcome: "p1_time_over" },
    { id: "T08", round: 2, p1: 0, p2: 1, winner: "p2", cause: "ko", expNextRound: 2, expP1: 0, expP2: 2, expTerminal: true, expWinnerUid: "p2", expFinish: "ko", expOutcome: "p2_ko" },
    { id: "T09", round: 2, p1: 0, p2: 1, winner: "tie", cause: "ko", expNextRound: 3, expP1: 0, expP2: 1, expTerminal: false, expWinnerUid: null, expFinish: null, expOutcome: "double_ko" },
    { id: "T10", round: 2, p1: 0, p2: 0, winner: "p1", cause: "ko", expNextRound: 3, expP1: 1, expP2: 0, expTerminal: false, expWinnerUid: null, expFinish: null, expOutcome: "p1_ko" },
    { id: "T11", round: 2, p1: 0, p2: 0, winner: "p2", cause: "ko", expNextRound: 3, expP1: 0, expP2: 1, expTerminal: false, expWinnerUid: null, expFinish: null, expOutcome: "p2_ko" },
    { id: "T12", round: 2, p1: 0, p2: 0, winner: "tie", cause: "time_over", expNextRound: 3, expP1: 0, expP2: 0, expTerminal: false, expWinnerUid: null, expFinish: null, expOutcome: "time_over_tie" },

    // Round 3 (12 cases)
    { id: "T13", round: 3, p1: 1, p2: 1, winner: "p1", cause: "ko", expNextRound: 3, expP1: 2, expP2: 1, expTerminal: true, expWinnerUid: "p1", expFinish: "ko", expOutcome: "p1_ko" },
    { id: "T14", round: 3, p1: 1, p2: 1, winner: "p2", cause: "time_over", expNextRound: 3, expP1: 1, expP2: 2, expTerminal: true, expWinnerUid: "p2", expFinish: "time_over", expOutcome: "p2_time_over" },
    { id: "T15", round: 3, p1: 1, p2: 1, winner: "tie", cause: "ko", expNextRound: 3, expP1: 1, expP2: 1, expTerminal: true, expWinnerUid: null, expFinish: "draw", expOutcome: "double_ko" },
    { id: "T16", round: 3, p1: 1, p2: 0, winner: "p1", cause: "ko", expNextRound: 3, expP1: 2, expP2: 0, expTerminal: true, expWinnerUid: "p1", expFinish: "ko", expOutcome: "p1_ko" },
    { id: "T17", round: 3, p1: 1, p2: 0, winner: "p2", cause: "ko", expNextRound: 3, expP1: 1, expP2: 1, expTerminal: true, expWinnerUid: null, expFinish: "draw", expOutcome: "p2_ko" },
    { id: "T18", round: 3, p1: 1, p2: 0, winner: "tie", cause: "ko", expNextRound: 3, expP1: 1, expP2: 0, expTerminal: true, expWinnerUid: "p1", expFinish: "ko", expOutcome: "double_ko" },
    { id: "T19", round: 3, p1: 0, p2: 1, winner: "p1", cause: "time_over", expNextRound: 3, expP1: 1, expP2: 1, expTerminal: true, expWinnerUid: null, expFinish: "draw", expOutcome: "p1_time_over" },
    { id: "T20", round: 3, p1: 0, p2: 1, winner: "p2", cause: "ko", expNextRound: 3, expP1: 0, expP2: 2, expTerminal: true, expWinnerUid: "p2", expFinish: "ko", expOutcome: "p2_ko" },
    { id: "T21", round: 3, p1: 0, p2: 1, winner: "tie", cause: "time_over", expNextRound: 3, expP1: 0, expP2: 1, expTerminal: true, expWinnerUid: "p2", expFinish: "time_over", expOutcome: "time_over_tie" },
    { id: "T22", round: 3, p1: 0, p2: 0, winner: "p1", cause: "ko", expNextRound: 3, expP1: 1, expP2: 0, expTerminal: true, expWinnerUid: "p1", expFinish: "ko", expOutcome: "p1_ko" },
    { id: "T23", round: 3, p1: 0, p2: 0, winner: "p2", cause: "time_over", expNextRound: 3, expP1: 0, expP2: 1, expTerminal: true, expWinnerUid: "p2", expFinish: "time_over", expOutcome: "p2_time_over" },
    { id: "T24", round: 3, p1: 0, p2: 0, winner: "tie", cause: "time_over", expNextRound: 3, expP1: 0, expP2: 0, expTerminal: true, expWinnerUid: null, expFinish: "draw", expOutcome: "time_over_tie" },
  ];

  assert.equal(cases.length, 24);
  for (const c of cases) {
    const out = computeRoundTransitionOutcome({
      roundNumber: c.round,
      p1RoundWins: c.p1,
      p2RoundWins: c.p2,
      p1Uid: "p1",
      p2Uid: "p2",
      roundWinner: c.winner,
      cause: c.cause,
    });
    assert.equal(out.nextRoundNumber, c.expNextRound, `${c.id} nextRound`);
    assert.equal(out.nextP1RoundWins, c.expP1, `${c.id} p1Wins`);
    assert.equal(out.nextP2RoundWins, c.expP2, `${c.id} p2Wins`);
    assert.equal(out.terminal, c.expTerminal, `${c.id} terminal`);
    assert.equal(out.winnerUid, c.expWinnerUid, `${c.id} winnerUid`);
    assert.equal(out.finishReason, c.expFinish, `${c.id} finishReason`);
    assert.equal(out.lastRoundOutcome, c.expOutcome, `${c.id} lastRoundOutcome`);
  }
});

test("Pairwise anti-collusion & short Ranked guard awards 0/50%/100% accurately", () => {
  const now = 1_700_000_000_000;
  const c1 = evaluatePairwiseCollusion(undefined, "ranked", now);
  assert.equal(c1.coinsMultiplier, 1);

  const c3 = evaluatePairwiseCollusion(
    {
      hourTimestampsMs: [now - 60_000, now - 30_000],
      dayTimestampsMs: [now - 60_000, now - 30_000],
    },
    "ranked",
    now
  );
  assert.equal(c3.coinsMultiplier, 0.5);
  assert.equal(c3.eloMultiplier, 0.5);

  const c4 = evaluatePairwiseCollusion(
    {
      hourTimestampsMs: [now - 90_000, now - 60_000, now - 30_000],
      dayTimestampsMs: [now - 90_000, now - 60_000, now - 30_000],
    },
    "ranked",
    now
  );
  assert.equal(c4.collusionThrottled, true);
  assert.equal(c4.coinsMultiplier, 0);
  assert.equal(c4.eloMultiplier, 0);

  const shortRewards = computeServerRewards({
    match: {
      mode: "ranked",
      stage: "SAVANNA",
      player1Uid: "p1",
      player1Name: "P1",
      player1Animal: "LION",
      player1Level: 1,
      player2Uid: "p2",
      player2Name: "P2",
      player2Animal: "TIGER",
      player2Level: 1,
      memberUids: ["p1", "p2"],
      status: "active",
      roundNumber: 1,
      p1RoundWins: 2,
      p2RoundWins: 0,
      p1Seq: 10,
      p1Action: "IDLE",
      p1X: 200,
      p1Y: 0,
      p1Hp: 1050,
      p1Super: 0,
      p2Seq: 10,
      p2Action: "IDLE",
      p2X: 800,
      p2Y: 0,
      p2Hp: 980,
      p2Super: 0,
      p1Ready: true,
      p2Ready: true,
      countdownStartedAt: { toMillis: () => now - 8_000 } as any,
    },
    winnerUid: "p1",
    finishReason: "forfeit",
    p1Rank: 1000,
    p2Rank: 1000,
    p1TotalRankedMatches: 0,
    p2TotalRankedMatches: 0,
    collusion: c1,
    serverNowMs: now,
  });
  assert.equal(shortRewards.shortMatchGuarded, true);
  assert.equal(shortRewards.p1Coins, 0);
  assert.equal(shortRewards.p1RankDelta, 0);
});
