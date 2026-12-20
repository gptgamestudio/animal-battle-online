import { setGlobalOptions } from "firebase-functions/v2";
import { onCall } from "firebase-functions/v2/https";
import { onDocumentUpdated } from "firebase-functions/v2/firestore";
import {
  DB_ID,
  FUNCTIONS_REGION,
  callableOptions,
} from "./config/firebase.js";
import { requireAuthUid, logAppCheckTelemetry } from "./utils/errors.js";
import { fetchModerationStatusForUid } from "./modules/anticheat.js";
import { settleMatchIfFinishedIdempotent } from "./modules/settlement.js";

setGlobalOptions({
  region: FUNCTIONS_REGION,
  maxInstances: 15,
  concurrency: 40,
});

// Profile & Economy
export {
  aboEnsureProfile,
  aboUpdateProfileCustomization,
} from "./modules/profile.js";
export {
  aboUnlockAnimal,
  aboUpgradeAnimalStat,
  aboRecordAiBattle,
} from "./modules/economy.js";

// Matchmaking & Private Rooms / Invites
export {
  aboFindOrCreatePublicMatch,
  aboCancelWaitingMatch,
} from "./modules/matchmaking.js";
export {
  aboCreatePrivateRoom,
  aboJoinPrivateRoomByCode,
  aboSendChallengeInvite,
  aboRespondToChallengeInvite,
} from "./modules/rooms.js";

// Active Match Lifecycle & Authority
export {
  aboGetActiveMatch,
  aboAcquireMatchSessionEpoch,
  aboMarkPlayerReady,
  aboHeartbeat,
  aboReportRoundKo,
  aboClaimTimeOver,
  aboClaimOpponentDisconnect,
  aboForfeitMatch,
} from "./modules/matchLifecycle.js";

// Cloud Tasks Workers & Scheduled Reaper
export {
  aboResolveKoSyncTask,
  aboResolveKoDisputeTask,
  aboSweepOverdueDeadlines,
} from "./modules/tasks.js";

// Moderation & Account Deletion
export const aboGetModerationStatus = onCall(
  callableOptions(),
  async (request) => {
    logAppCheckTelemetry("aboGetModerationStatus", request);
    const uid = requireAuthUid(request);
    return fetchModerationStatusForUid(uid);
  }
);

export { aboDeleteUserAccount } from "./modules/accountDeletion.js";

// Idempotent Settlement Backup Trigger (Strictly Scoped to DB_ID)
export const aboOnMatchUpdatedFallback = onDocumentUpdated(
  {
    document: "matches/{matchId}",
    database: DB_ID,
    region: FUNCTIONS_REGION,
    maxInstances: 15,
    timeoutSeconds: 60,
    memory: "256MiB",
  },
  async (event) => {
    const after = event.data?.after.data();
    if (!after || after.status !== "finished" || after.settledAt != null) {
      return;
    }
    await settleMatchIfFinishedIdempotent(event.params.matchId);
  }
);
