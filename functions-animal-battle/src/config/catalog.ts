export const ANIMAL_IDS = [
  "LION",
  "TIGER",
  "ELEPHANT",
  "GRIZZLY_BEAR",
  "GORILLA",
  "CROCODILE",
  "WOLF",
  "BLACK_PANTHER",
  "HIPPOPOTAMUS",
  "RHINOCEROS",
] as const;

export type AnimalId = (typeof ANIMAL_IDS)[number];

export const ARENA_STAGES = [
  "SAVANNA",
  "JUNGLE",
  "ICE",
  "VOLCANO",
  "DESERT",
  "ISLAND",
] as const;

export type ArenaStage = (typeof ARENA_STAGES)[number];

export const DEFAULT_UNLOCKED_ANIMALS: readonly AnimalId[] = [
  "LION",
  "TIGER",
  "WOLF",
];

export interface AnimalSpec {
  id: AnimalId;
  baseHp: number;
  baseAttack: number;
  baseDefense: number;
  baseSpeed: number;
  unlockCost: number;
}

export const ANIMAL_CATALOG: Record<AnimalId, AnimalSpec> = {
  LION: { id: "LION", baseHp: 1050, baseAttack: 92, baseDefense: 78, baseSpeed: 82, unlockCost: 0 },
  TIGER: { id: "TIGER", baseHp: 980, baseAttack: 98, baseDefense: 68, baseSpeed: 94, unlockCost: 0 },
  ELEPHANT: { id: "ELEPHANT", baseHp: 1320, baseAttack: 104, baseDefense: 98, baseSpeed: 54, unlockCost: 250 },
  GRIZZLY_BEAR: { id: "GRIZZLY_BEAR", baseHp: 1220, baseAttack: 102, baseDefense: 88, baseSpeed: 66, unlockCost: 200 },
  GORILLA: { id: "GORILLA", baseHp: 1180, baseAttack: 100, baseDefense: 86, baseSpeed: 74, unlockCost: 300 },
  CROCODILE: { id: "CROCODILE", baseHp: 1120, baseAttack: 94, baseDefense: 90, baseSpeed: 68, unlockCost: 300 },
  WOLF: { id: "WOLF", baseHp: 960, baseAttack: 90, baseDefense: 72, baseSpeed: 96, unlockCost: 0 },
  BLACK_PANTHER: { id: "BLACK_PANTHER", baseHp: 920, baseAttack: 96, baseDefense: 64, baseSpeed: 104, unlockCost: 400 },
  HIPPOPOTAMUS: { id: "HIPPOPOTAMUS", baseHp: 1360, baseAttack: 95, baseDefense: 102, baseSpeed: 52, unlockCost: 350 },
  RHINOCEROS: { id: "RHINOCEROS", baseHp: 1260, baseAttack: 106, baseDefense: 96, baseSpeed: 70, unlockCost: 450 },
};

export const UPGRADE_STATS = ["hp", "atk", "def", "spd"] as const;
export type UpgradeStatKey = (typeof UPGRADE_STATS)[number];

export interface UpgradeSnapshot {
  hp: number;
  atk: number;
  def: number;
  spd: number;
}

export interface FighterSnapshot {
  animalId: AnimalId;
  level: number;
  upgrades: UpgradeSnapshot;
  maxHp: number;
  corruptedAnimal: boolean;
  outOfBoundsUpgrades: string[];
}

export const MAX_UPGRADE_LEVEL = 10;
export const MAX_PLAYER_LEVEL = 200;
export const HP_PER_UPGRADE_LEVEL = 85;

export function upgradeCost(currentLevel: number): number {
  return 80 + currentLevel * 65;
}

export function xpNeededForLevel(level: number): number {
  return 120 + (level - 1) * 75;
}

export function computeLevelAndXp(
  currentLevel: number,
  currentXp: number,
  earnedXp: number
): { level: number; xp: number } {
  let level = Math.max(1, Math.min(MAX_PLAYER_LEVEL, Math.trunc(currentLevel || 1)));
  let xp = Math.max(0, Math.trunc(currentXp || 0)) + Math.max(0, Math.trunc(earnedXp || 0));

  while (level < MAX_PLAYER_LEVEL) {
    const needed = xpNeededForLevel(level);
    if (xp < needed) break;
    xp -= needed;
    level += 1;
  }
  return { level, xp };
}

export function isValidAnimalId(val: unknown): val is AnimalId {
  return typeof val === "string" && (ANIMAL_IDS as readonly string[]).includes(val);
}

export function isValidArenaStage(val: unknown): val is ArenaStage {
  return typeof val === "string" && (ARENA_STAGES as readonly string[]).includes(val);
}

/**
 * Option 6B Server Fighter Snapshot Resolver:
 * - ONLINE_RANKED ('ranked'): unconditionally normalized to 0 upgrades & baseHp.
 * - ONLINE_CASUAL ('casual') & PRIVATE_ROOM ('private'): reads & clamps users/{uid}.animalUpgrades [0..10].
 */
export function resolveServerFighterSnapshot(
  userData: Record<string, any> | undefined,
  wireMode: "ranked" | "casual" | "private"
): FighterSnapshot {
  let corruptedAnimal = false;
  const rawUnlocked = Array.isArray(userData?.unlockedAnimals)
    ? userData!.unlockedAnimals.filter(isValidAnimalId)
    : [];
  const unlocked = rawUnlocked.length > 0 ? rawUnlocked : [...DEFAULT_UNLOCKED_ANIMALS];

  let animalId: AnimalId;
  if (isValidAnimalId(userData?.selectedAnimal) && unlocked.includes(userData!.selectedAnimal)) {
    animalId = userData!.selectedAnimal;
  } else {
    animalId = unlocked[0] ?? "LION";
    corruptedAnimal = true;
  }

  const level = Math.max(
    1,
    Math.min(MAX_PLAYER_LEVEL, Math.trunc(Number(userData?.level ?? 1) || 1))
  );
  const spec = ANIMAL_CATALOG[animalId];
  const outOfBoundsUpgrades: string[] = [];

  if (wireMode === "ranked") {
    return {
      animalId,
      level,
      upgrades: { hp: 0, atk: 0, def: 0, spd: 0 },
      maxHp: spec.baseHp,
      corruptedAnimal,
      outOfBoundsUpgrades,
    };
  }

  const upgradesMap: Record<string, unknown> =
    userData?.animalUpgrades && typeof userData.animalUpgrades === "object"
      ? userData.animalUpgrades
      : {};

  const resolved: UpgradeSnapshot = { hp: 0, atk: 0, def: 0, spd: 0 };
  for (const statKey of UPGRADE_STATS) {
    const mapKey = `${animalId}_${statKey}`;
    const raw = upgradesMap[mapKey];
    if (raw === undefined || raw === null) {
      resolved[statKey] = 0;
      continue;
    }
    if (typeof raw !== "number" || !Number.isFinite(raw)) {
      resolved[statKey] = 0;
      outOfBoundsUpgrades.push(`${mapKey}=invalid`);
      continue;
    }
    const clamped = Math.min(MAX_UPGRADE_LEVEL, Math.max(0, Math.trunc(raw)));
    if (clamped !== raw) {
      outOfBoundsUpgrades.push(`${mapKey}=${raw}->${clamped}`);
    }
    resolved[statKey] = clamped;
  }

  const maxHp = spec.baseHp + resolved.hp * HP_PER_UPGRADE_LEVEL;
  return {
    animalId,
    level,
    upgrades: resolved,
    maxHp,
    corruptedAnimal,
    outOfBoundsUpgrades,
  };
}

export type WireMatchMode = "ranked" | "casual" | "private";

export function wireModeToGameMode(
  wireMode: string
): "ONLINE_RANKED" | "ONLINE_CASUAL" | "PRIVATE_ROOM" {
  switch (wireMode) {
    case "ranked":
      return "ONLINE_RANKED";
    case "private":
      return "PRIVATE_ROOM";
    case "casual":
    default:
      return "ONLINE_CASUAL";
  }
}

export interface PayoutSpec {
  winnerCoins: number;
  winnerXp: number;
  loserCoins: number;
  loserXp: number;
  drawCoins: number;
  drawXp: number;
}

export const ONLINE_PAYOUTS: Record<WireMatchMode, PayoutSpec> = {
  ranked: {
    winnerCoins: 180,
    winnerXp: 160,
    loserCoins: 65,
    loserXp: 65,
    drawCoins: 75,
    drawXp: 75,
  },
  casual: {
    winnerCoins: 130,
    winnerXp: 120,
    loserCoins: 50,
    loserXp: 50,
    drawCoins: 55,
    drawXp: 55,
  },
  private: {
    winnerCoins: 90,
    winnerXp: 80,
    loserCoins: 35,
    loserXp: 35,
    drawCoins: 40,
    drawXp: 40,
  },
};

export const AI_PAYOUT = {
  winCoins: 110,
  winXp: 95,
  lossCoins: 35,
  lossXp: 40,
  dailyMaxRewardedMatches: 10,
  dailyMaxCoins: 1100,
  cooldownMs: 25_000,
} as const;

export function computeEloDelta(
  winnerRank: number,
  loserRank: number,
  winnerTotalRankedMatches: number
): number {
  const safeWinner = Math.max(0, Math.trunc(winnerRank));
  const safeLoser = Math.max(0, Math.trunc(loserRank));
  const expectedWinner =
    1 / (1 + Math.pow(10, (safeLoser - safeWinner) / 400));
  const kFactor = winnerTotalRankedMatches < 10 ? 40 : 32;
  const raw = Math.round(kFactor * (1 - expectedWinner));
  return Math.max(8, Math.min(45, raw));
}
