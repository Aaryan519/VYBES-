import * as admin from "firebase-admin";

admin.initializeApp();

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
