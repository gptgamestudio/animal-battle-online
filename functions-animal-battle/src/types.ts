import type { Timestamp } from "firebase-admin/firestore";
import type { AnimalId, ArenaStage, UpgradeSnapshot, WireMatchMode } from "./config/catalog.js";

export type KoClaimValue = "SELF_KO" | "OPPONENT_KO_CLAIMED" | "ALIVE";

export type RoundOutcomeValue =
  | "p1_ko"
  | "p2_ko"
  | "double_ko"
  | "p1_time_over"
  | "p2_time_over"
  | "time_over_tie"
  | "dual_disconnect";

export type FinishReasonValue =
  | "ko"
  | "time_over"
  | "draw"
  | "forfeit"
  | "disconnect"
  | "disputed";

export type KoPhaseValue =
  | "SYNC_WINDOW"
  | "DISPUTE_WINDOW"
  | "AWAITING_DISCONNECT_OR_ACK";

export type TaskDispatchStatus =
  | "PENDING_ENQUEUE"
  | "ENQUEUED"
  | "ENQUEUE_FAILED";

export interface KoClaimsDoc {
  round: number;
  koEpoch: number;
  phase?: KoPhaseValue;
  p1Claim?: KoClaimValue;
  p1At?: Timestamp;
  p2Claim?: KoClaimValue;
  p2At?: Timestamp;
  firstClaimAt?: Timestamp;
  syncDeadlineAt?: Timestamp | null;
  disputeStartedAt?: Timestamp | null;
  disputeDeadlineAt?: Timestamp | null;
  syncTaskKey?: string | null;
  disputeTaskKey?: string | null;
  dispatchStatus?: TaskDispatchStatus;
  initiatorSlot?: 1 | 2;
}

export interface RoundHistoryItem {
  round: number;
  outcome: RoundOutcomeValue;
  p1Score: number;
  p2Score: number;
}

export interface MatchDocument {
  schemaVersion?: number;
  mode: WireMatchMode;
  roomCode?: string | null;
  invitedUid?: string | null;
  stage: ArenaStage;
  player1Uid: string;
  player1Name: string;
  player1Animal: AnimalId;
  player1Level: number;
  player2Uid?: string | null;
  player2Name?: string | null;
  player2Animal?: AnimalId | null;
  player2Level?: number | null;
  p1Upgrades?: UpgradeSnapshot;
  p2Upgrades?: UpgradeSnapshot;
  p1MaxHp?: number;
  p2MaxHp?: number;
  memberUids: string[];
  status: "waiting" | "active" | "finished" | "abandoned";
  roundNumber: number;
  p1RoundWins: number;
  p2RoundWins: number;
  p1Epoch?: number;
  p2Epoch?: number;
  enforceEpochInSync?: boolean;
  p1Seq: number;
  p1Action: string;
  p1X: number;
  p1Y: number;
  p1Hp: number;
  p1Super: number;
  p2Seq: number;
  p2Action: string;
  p2X: number;
  p2Y: number;
  p2Hp: number;
  p2Super: number;
  p1Ready: boolean;
  p2Ready: boolean;
  joinedAt?: Timestamp | null;
  countdownStartedAt?: Timestamp | null;
  round1StartedAt?: Timestamp | null;
  round2StartedAt?: Timestamp | null;
  round3StartedAt?: Timestamp | null;
  p1LastSeenAt?: Timestamp | null;
  p2LastSeenAt?: Timestamp | null;
  koEpoch?: number;
  koClaims?: KoClaimsDoc | null;
  nextDeadlineAt?: Timestamp | null;
  finishReason?: FinishReasonValue | null;
  lastRoundOutcome?: RoundOutcomeValue | null;
  roundHistory?: RoundHistoryItem[];
  winnerUid?: string | null;
  bothDisconnected?: boolean;
  settledAt?: Timestamp | null;
  settlementVersion?: number;
  serverP1Coins?: number;
  serverP2Coins?: number;
  serverP1Xp?: number;
  serverP2Xp?: number;
  serverP1RankDelta?: number;
  serverP2RankDelta?: number;
  collusionThrottled?: boolean;
  createdAt?: Timestamp;
  updatedAt?: Timestamp;
}

export interface KoTaskPayload {
  matchId: string;
  round: number;
  koEpoch: number;
  kind: "sync" | "dispute";
}
