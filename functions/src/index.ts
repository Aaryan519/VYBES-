import * as admin from "firebase-admin";
import { setGlobalOptions } from "firebase-functions/v2";
import { resolveVybesFunctionsRegion } from "./guards";

admin.initializeApp();

// Never guess or hardcode an unverified production region.
// setGlobalOptions({ region }) is applied ONLY when VYBES_FUNCTIONS_REGION
// is explicitly set and validated (required by scripts/deploy_functions.sh).
const explicitRegion = resolveVybesFunctionsRegion(process.env, { required: false });
if (explicitRegion) {
  setGlobalOptions({ region: explicitRegion });
}

export {
  provisionSuperAdmin,
  createTeamInvite,
  acceptTeamInvite,
  revokeTeamInvite,
  manageTeamMember,
} from "./admin";

export {
  onNotificationCreated,
  onAnnouncementCreated,
  deleteAccountCascade,
  refreshMusicRecommendations,
  deleteMediaPrefix,
} from "./services";

export {
  onReelViewCreated,
  onReelLikeWritten,
  onPostLikeWritten,
  onPostCommentWritten,
  onReelCommentWritten,
  onPostCommentLikeWritten,
  onReelCommentLikeWritten,
  onStoryViewerCreated,
  onFollowEdgeWritten,
} from "./counters";

export {
  onStoryStickerResponseCreated,
  publishScheduledPosts,
  aggregateCreatorInsights,
  onChannelMemberWritten,
  onBroadcastMessageCreated,
} from "./phase24";

export {
  initiateCall,
  respondToCall,
  joinCall,
  leaveCall,
  endCall,
  refreshCallToken,
  cleanupStaleCalls,
} from "./calls";
