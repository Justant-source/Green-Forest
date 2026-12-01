import {
  Post, Comment, PageResponse, CategoryInfo, CategoryRequestInfo,
  User, Notification,
  LeaderboardEntry, PartyMember, DropTransaction,
  AdminUser, AdminParty, AdminStats, AdminPost, AdminPostPage,
  AttendanceCheckinInfo, TodayBoard, AttendanceMonth, AttendancePhrase,
  GachaPrizeInfo, GachaDrawResult, GachaDrawRecord, GachaRecentWin, GachaQuota, PlazaWinner,
  PlantGrowth, AdminCreatePrizeRequest, AdminUpdatePrizeRequest,
  Survey, SurveyOption, SurveyNotice, SurveyVoteDetail,
  AdminDrawHistoryPage, SecretDrawResult,
  SnackCatalogCard, SnackRequest, SupplyRequest, AdminSupplyRequest,
  SnackGroupedPending, AdminSnackCatalogItem, AdminSnackHistoryItem, CatalogSyncStatusInfo,
  RequestRejectReason, SnackSsgCategory, SnackSsgCategoryInfo,
  SnackHistoryStatusFilter, SnackBulkRequest, SnackBulkResult, SnackOrderBatch,
  SnackOrderBatchInput, SnackStockCheckResult, SnackExportStatus, SnackExportFormat,
} from "@/types";
import { getToken, logout } from "@/lib/auth";

const BASE_URL = process.env.NEXT_PUBLIC_API_BASE_URL || "http://localhost:8080/api";
export const IMAGE_BASE_URL = process.env.NEXT_PUBLIC_IMAGE_BASE_URL || "http://localhost:8080";

/**
 * 이미지 경로를 /api/media/ 경유 URL로 변환한다.
 * - 기업 프록시가 /uploads/ 를 차단해도 /api/media/ 는 허용됨
 * - 대소문자 구분 없이 파일을 찾는 FileServeController 사용
 * - size="sm" (모바일, ~400px) / "md" (PC, ~900px) 썸네일을 on-demand 요청 가능
 */
export type MediaSize = "sm" | "md";

export function toMediaUrl(path: string | null | undefined, size?: MediaSize): string {
  if (!path) return "";
  const filename = path.replace(/^\/uploads\//, "");
  const qs = size ? `?size=${size}` : "";
  return `${IMAGE_BASE_URL}/api/media/${filename}${qs}`;
}

/** srcset 에 쓰일 sm/md 두 벌의 URL 을 한 번에 얻는다. */
export function mediaSrcSet(path: string | null | undefined): { src: string; srcSet: string } | null {
  if (!path) return null;
  const sm = toMediaUrl(path, "sm");
  const md = toMediaUrl(path, "md");
  return {
    src: md,
    srcSet: `${sm} 400w, ${md} 900w`,
  };
}

function authHeaders(): HeadersInit {
  const token = getToken();
  if (token) {
    return { "Content-Type": "application/json", Authorization: `Bearer ${token}` };
  }
  return { "Content-Type": "application/json" };
}

function handleUnauthorized(res: Response): void {
  if (res.status === 401 && getToken()) {
    logout();
    window.location.href = "/login";
  }
}

// ========== 포스트 ==========

export async function getPosts(
  category?: string,
  sort?: string,
  page?: number,
  size?: number,
  status?: string
): Promise<PageResponse<Post>> {
  const params = new URLSearchParams();
  if (category) params.set("category", category);
  if (sort) params.set("sort", sort);
  if (status) params.set("status", status);
  if (page !== undefined) params.set("page", String(page));
  if (size !== undefined) params.set("size", String(size));

  const res = await fetch(`${BASE_URL}/posts?${params.toString()}`, {
    cache: "no-store",
  });
  if (!res.ok) throw new Error("Failed to fetch posts");
  return res.json();
}

export async function getPost(id: number): Promise<Post> {
  const token = getToken();
  const res = await fetch(`${BASE_URL}/posts/${id}`, {
    cache: "no-store",
    headers: token ? { Authorization: `Bearer ${token}` } : {},
  });
  if (!res.ok) throw new Error("Failed to fetch post");
  return res.json();
}

export async function createPost(formData: FormData): Promise<Post> {
  const token = getToken();
  const res = await fetch(`${BASE_URL}/posts`, {
    method: "POST",
    headers: token ? { Authorization: `Bearer ${token}` } : {},
    body: formData,
  });
  if (!res.ok) {
    handleUnauthorized(res);
    const data = await res.json().catch(() => null);
    throw new Error(data?.message || "게시글 작성에 실패했습니다.");
  }
  return res.json();
}

export async function updatePostStatus(id: number, status: string): Promise<Post> {
  const res = await fetch(`${BASE_URL}/posts/${id}/status`, {
    method: "PATCH",
    headers: { "Content-Type": "application/json", ...authHeaders() },
    body: JSON.stringify({ status }),
  });
  if (!res.ok) throw new Error("Failed to update post status");
  return res.json();
}

export async function updatePost(id: number, formData: FormData): Promise<Post> {
  const token = getToken();
  const res = await fetch(`${BASE_URL}/posts/${id}`, {
    method: "PUT",
    headers: token ? { Authorization: `Bearer ${token}` } : {},
    body: formData,
  });
  if (!res.ok) throw new Error("Failed to update post");
  return res.json();
}

export async function deletePost(id: number): Promise<void> {
  const res = await fetch(`${BASE_URL}/posts/${id}`, {
    method: "DELETE",
    headers: authHeaders(),
  });
  if (!res.ok) throw new Error("Failed to delete post");
}

export async function toggleLike(id: number): Promise<Post> {
  const res = await fetch(`${BASE_URL}/posts/${id}/like`, {
    method: "POST",
    headers: authHeaders(),
  });
  if (!res.ok) throw new Error("Failed to toggle like");
  return res.json();
}

export async function getLikeStatus(
  postId: number
): Promise<{ liked: boolean }> {
  const res = await fetch(`${BASE_URL}/posts/${postId}/like`, {
    headers: authHeaders(),
    cache: "no-store",
  });
  if (!res.ok) throw new Error("Failed to get like status");
  return res.json();
}

export async function getComments(postId: number): Promise<Comment[]> {
  const res = await fetch(`${BASE_URL}/posts/${postId}/comments`, {
    cache: "no-store",
  });
  if (!res.ok) throw new Error("Failed to fetch comments");
  return res.json();
}

export async function addComment(
  postId: number,
  content: string,
  parentId?: number
): Promise<Comment> {
  const body: { content: string; parentId?: number } = { content };
  if (parentId !== undefined) body.parentId = parentId;
  const res = await fetch(`${BASE_URL}/posts/${postId}/comments`, {
    method: "POST",
    headers: { "Content-Type": "application/json", ...authHeaders() },
    body: JSON.stringify(body),
  });
  if (!res.ok) throw new Error("Failed to add comment");
  return res.json();
}

export async function updateComment(
  postId: number,
  commentId: number,
  content: string
): Promise<Comment> {
  const res = await fetch(`${BASE_URL}/posts/${postId}/comments/${commentId}`, {
    method: "PUT",
    headers: { "Content-Type": "application/json", ...authHeaders() },
    body: JSON.stringify({ content }),
  });
  if (!res.ok) throw new Error("Failed to update comment");
  return res.json();
}

export async function deleteComment(
  postId: number,
  commentId: number
): Promise<Comment> {
  const res = await fetch(`${BASE_URL}/posts/${postId}/comments/${commentId}`, {
    method: "DELETE",
    headers: authHeaders(),
  });
  if (!res.ok) throw new Error("Failed to delete comment");
  return res.json();
}

export async function getCommentCount(
  postId: number
): Promise<number> {
  const res = await fetch(`${BASE_URL}/posts/${postId}/comments/count`, {
    cache: "no-store",
  });
  if (!res.ok) throw new Error("Failed to fetch comment count");
  const data = await res.json();
  return data.count;
}

export async function toggleBookmark(
  postId: number
): Promise<{ bookmarked: boolean }> {
  const res = await fetch(`${BASE_URL}/posts/${postId}/bookmark`, {
    method: "POST",
    headers: authHeaders(),
  });
  if (!res.ok) throw new Error("Failed to toggle bookmark");
  return res.json();
}

export async function getBookmarkStatus(
  postId: number
): Promise<{ bookmarked: boolean }> {
  const res = await fetch(`${BASE_URL}/posts/${postId}/bookmark`, {
    headers: authHeaders(),
    cache: "no-store",
  });
  if (!res.ok) throw new Error("Failed to get bookmark status");
  return res.json();
}

// ========== 프로필 ==========

export async function getMyPosts(
  page: number = 0,
  size: number = 12
): Promise<PageResponse<Post>> {
  const res = await fetch(
    `${BASE_URL}/profile/posts?page=${page}&size=${size}`,
    { headers: authHeaders(), cache: "no-store" }
  );
  if (!res.ok) throw new Error("Failed to fetch my posts");
  return res.json();
}

export async function getMyBookmarks(
  page: number = 0,
  size: number = 12
): Promise<PageResponse<Post>> {
  const res = await fetch(
    `${BASE_URL}/profile/bookmarks?page=${page}&size=${size}`,
    { headers: authHeaders(), cache: "no-store" }
  );
  if (!res.ok) throw new Error("Failed to fetch bookmarks");
  return res.json();
}

// ========== 카테고리 ==========

export async function getCategories(): Promise<CategoryInfo[]> {
  const res = await fetch(`${BASE_URL}/categories`, { cache: "no-store" });
  if (!res.ok) throw new Error("Failed to fetch categories");
  return res.json();
}

export async function requestCategory(data: {
  name: string;
}): Promise<CategoryRequestInfo> {
  const res = await fetch(`${BASE_URL}/categories/request`, {
    method: "POST",
    headers: { "Content-Type": "application/json", ...authHeaders() },
    body: JSON.stringify(data),
  });
  if (!res.ok) throw new Error("Failed to request category");
  return res.json();
}

// ========== 유저 ==========

export async function getMe(): Promise<User> {
  const res = await fetch(`${BASE_URL}/users/me`, {
    headers: authHeaders(),
    cache: "no-store",
  });
  if (!res.ok) {
    handleUnauthorized(res);
    throw new Error("Failed to fetch user");
  }
  return res.json();
}

export async function searchUsers(q: string): Promise<{ id: number; name: string; nickname: string }[]> {
  const res = await fetch(`${BASE_URL}/users/search?q=${encodeURIComponent(q)}`, {
    headers: authHeaders(),
    cache: "no-store",
  });
  if (!res.ok) return [];
  return res.json();
}

export async function getUserById(id: number): Promise<User> {
  const res = await fetch(`${BASE_URL}/users/${id}`, {
    headers: authHeaders(),
    cache: "no-store",
  });
  if (!res.ok) throw new Error("Failed to fetch user");
  return res.json();
}

export async function updateMyProfile(data: {
  nickname?: string;
  plantName?: string;
  plantType?: string;
  zipcode?: string;
  addressMain?: string;
  addressDetail?: string;
  phone?: string;
  birthMonth?: number;
  birthDay?: number;
}): Promise<User> {
  const res = await fetch(`${BASE_URL}/users/me/profile`, {
    method: "PUT",
    headers: { "Content-Type": "application/json", ...authHeaders() },
    body: JSON.stringify(data),
  });
  if (!res.ok) {
    let msg = "Failed to update profile";
    try {
      const body = await res.json();
      if (body.message) msg = body.message;
    } catch {}
    throw new Error(msg);
  }
  return res.json();
}

export async function changePassword(currentPassword: string, newPassword: string): Promise<void> {
  const res = await fetch(`${BASE_URL}/users/me/password`, {
    method: "PUT",
    headers: { "Content-Type": "application/json", ...authHeaders() },
    body: JSON.stringify({ currentPassword, newPassword }),
  });
  if (!res.ok) {
    const data = await res.json().catch(() => null);
    throw new Error(data?.message || "비밀번호 변경에 실패했습니다.");
  }
}

export async function getMyDropHistory(
  page: number = 0,
  size: number = 20
): Promise<PageResponse<DropTransaction>> {
  const res = await fetch(
    `${BASE_URL}/users/me/drops?page=${page}&size=${size}`,
    { headers: authHeaders(), cache: "no-store" }
  );
  if (!res.ok) throw new Error("Failed to fetch drop history");
  return res.json();
}

export async function giftDrops(receiverNickname: string, amount: number): Promise<{ status: string; newTotal: string }> {
  const res = await fetch(`${BASE_URL}/users/me/gift`, {
    method: "POST",
    headers: { "Content-Type": "application/json", ...authHeaders() },
    body: JSON.stringify({ receiverNickname, amount }),
  });
  if (!res.ok) throw new Error("Failed to gift drops");
  return res.json();
}

// ========== 리더보드 ==========

export async function getLeaderboard(period?: string): Promise<LeaderboardEntry[]> {
  const params = new URLSearchParams();
  if (period) params.set("period", period);
  const res = await fetch(`${BASE_URL}/leaderboard?${params.toString()}`, {
    cache: "no-store",
  });
  if (!res.ok) throw new Error("Failed to fetch leaderboard");
  return res.json();
}

export async function getPartyMembers(partyId: number, period?: string): Promise<PartyMember[]> {
  const params = new URLSearchParams();
  if (period) params.set("period", period);
  const res = await fetch(`${BASE_URL}/leaderboard/party/${partyId}?${params.toString()}`, {
    cache: "no-store",
  });
  if (!res.ok) throw new Error("Failed to fetch party members");
  return res.json();
}

// ========== 알림 ==========

export async function getNotifications(
  page: number = 0,
  size: number = 20
): Promise<PageResponse<Notification>> {
  const res = await fetch(
    `${BASE_URL}/notifications?page=${page}&size=${size}`,
    { headers: authHeaders(), cache: "no-store" }
  );
  if (!res.ok) throw new Error("Failed to fetch notifications");
  return res.json();
}

export async function getUnreadNotificationCount(): Promise<number> {
  const res = await fetch(`${BASE_URL}/notifications/unread-count`, {
    headers: authHeaders(),
    cache: "no-store",
  });
  if (!res.ok) throw new Error("Failed to fetch unread count");
  const data = await res.json();
  return data.count;
}

export async function markNotificationAsRead(id: number): Promise<void> {
  await fetch(`${BASE_URL}/notifications/${id}/read`, {
    method: "PUT",
    headers: authHeaders(),
  });
}

export async function markAllNotificationsAsRead(): Promise<void> {
  await fetch(`${BASE_URL}/notifications/read-all`, {
    method: "PUT",
    headers: authHeaders(),
  });
}

// ========== 관리자 ==========

export async function getAdminCategories(): Promise<CategoryInfo[]> {
  const res = await fetch(`${BASE_URL}/admin/categories`, {
    headers: authHeaders(),
    cache: "no-store",
  });
  if (!res.ok) throw new Error("Failed to fetch categories");
  return res.json();
}

export async function createAdminCategory(data: {
  name: string;
  label: string;
  color: string;
  hasStatus?: boolean;
}): Promise<CategoryInfo> {
  const res = await fetch(`${BASE_URL}/admin/categories`, {
    method: "POST",
    headers: { "Content-Type": "application/json", ...authHeaders() },
    body: JSON.stringify(data),
  });
  if (!res.ok) throw new Error("Failed to create category");
  return res.json();
}

export async function deleteAdminCategory(id: number): Promise<void> {
  const res = await fetch(`${BASE_URL}/admin/categories/${id}`, {
    method: "DELETE",
    headers: authHeaders(),
  });
  if (!res.ok) throw new Error("Failed to delete category");
}

export async function getPendingCategoryRequests(): Promise<CategoryRequestInfo[]> {
  const res = await fetch(`${BASE_URL}/admin/category-requests`, {
    headers: authHeaders(),
    cache: "no-store",
  });
  if (!res.ok) throw new Error("Failed to fetch category requests");
  return res.json();
}

export async function approveCategoryRequest(
  id: number,
  data: { label: string; color: string; hasStatus: boolean }
): Promise<CategoryInfo> {
  const res = await fetch(`${BASE_URL}/admin/category-requests/${id}/approve`, {
    method: "POST",
    headers: { "Content-Type": "application/json", ...authHeaders() },
    body: JSON.stringify(data),
  });
  if (!res.ok) throw new Error("Failed to approve category request");
  return res.json();
}

export async function rejectCategoryRequest(
  id: number,
  reason: string
): Promise<CategoryRequestInfo> {
  const res = await fetch(`${BASE_URL}/admin/category-requests/${id}/reject`, {
    method: "POST",
    headers: { "Content-Type": "application/json", ...authHeaders() },
    body: JSON.stringify({ reason }),
  });
  if (!res.ok) throw new Error("Failed to reject category request");
  return res.json();
}

export async function getAdminUsers(): Promise<AdminUser[]> {
  const res = await fetch(`${BASE_URL}/admin/users`, {
    headers: authHeaders(),
    cache: "no-store",
  });
  if (!res.ok) throw new Error("Failed to fetch users");
  return res.json();
}

export async function updateAdminUser(id: number, data: {
  partyId?: number | null;
  plantType?: string | null;
  nickname?: string;
  name?: string;
  email?: string;
  role?: "USER" | "ADMIN";
  birthMonth?: number | null;
  birthDay?: number | null;
}): Promise<void> {
  const res = await fetch(`${BASE_URL}/admin/users/${id}`, {
    method: "PUT",
    headers: { "Content-Type": "application/json", ...authHeaders() },
    body: JSON.stringify(data),
  });
  if (!res.ok) {
    let msg = "Failed to update user";
    try { msg = (await res.json()).message ?? msg; } catch {}
    throw new Error(msg);
  }
}

export async function deleteAdminUser(id: number): Promise<void> {
  const res = await fetch(`${BASE_URL}/admin/users/${id}`, {
    method: "DELETE",
    headers: authHeaders(),
  });
  if (!res.ok) throw new Error("Failed to delete user");
}

export async function resetAdminUserPassword(id: number): Promise<{ status: string; tempPassword: string }> {
  const res = await fetch(`${BASE_URL}/admin/users/${id}/reset-password`, {
    method: "POST",
    headers: authHeaders(),
  });
  if (!res.ok) throw new Error("Failed to reset password");
  return res.json();
}

export async function getAdminParties(): Promise<AdminParty[]> {
  const res = await fetch(`${BASE_URL}/admin/parties`, {
    headers: authHeaders(),
    cache: "no-store",
  });
  if (!res.ok) throw new Error("Failed to fetch parties");
  return res.json();
}

export async function createAdminParty(name: string): Promise<{ id: number; name: string }> {
  const res = await fetch(`${BASE_URL}/admin/parties`, {
    method: "POST",
    headers: { "Content-Type": "application/json", ...authHeaders() },
    body: JSON.stringify({ name }),
  });
  if (!res.ok) throw new Error("Failed to create party");
  return res.json();
}

export async function updateAdminParty(id: number, name: string): Promise<void> {
  const res = await fetch(`${BASE_URL}/admin/parties/${id}`, {
    method: "PUT",
    headers: { "Content-Type": "application/json", ...authHeaders() },
    body: JSON.stringify({ name }),
  });
  if (!res.ok) throw new Error("Failed to update party");
}

export async function deleteAdminParty(id: number): Promise<void> {
  const res = await fetch(`${BASE_URL}/admin/parties/${id}`, {
    method: "DELETE",
    headers: authHeaders(),
  });
  if (!res.ok) throw new Error("Failed to delete party");
}

export async function awardDrops(userId: number, amount: number, reason: string): Promise<void> {
  const res = await fetch(`${BASE_URL}/admin/drops/award`, {
    method: "POST",
    headers: { "Content-Type": "application/json", ...authHeaders() },
    body: JSON.stringify({ userId, amount, reason }),
  });
  if (!res.ok) throw new Error("Failed to award drops");
}

export async function deductDrops(userId: number, amount: number, reason: string): Promise<void> {
  const res = await fetch(`${BASE_URL}/admin/drops/deduct`, {
    method: "POST",
    headers: { "Content-Type": "application/json", ...authHeaders() },
    body: JSON.stringify({ userId, amount, reason }),
  });
  if (!res.ok) throw new Error("Failed to deduct drops");
}

export async function getAdminStats(): Promise<AdminStats> {
  const res = await fetch(`${BASE_URL}/admin/stats`, {
    headers: authHeaders(),
    cache: "no-store",
  });
  // 관리자 페이지가 403(권한 없음)을 구분해 홈으로 보낼 수 있도록 status 를 실어 보낸다
  if (!res.ok) throw Object.assign(new Error("Failed to fetch stats"), { status: res.status });
  return res.json();
}

export async function createAnnouncement(title: string, content: string): Promise<void> {
  const res = await fetch(`${BASE_URL}/admin/announcements`, {
    method: "POST",
    headers: authHeaders(),
    body: JSON.stringify({ title, content }),
  });
  if (!res.ok) throw new Error("Failed to create announcement");
}

// ===== 출석 =====
export async function checkin(body: { message?: string; phraseId?: number }): Promise<AttendanceCheckinInfo> {
  const res = await fetch(`${BASE_URL}/attendance/checkin`, {
    method: "POST",
    headers: authHeaders(),
    body: JSON.stringify(body),
  });
  if (!res.ok) throw res;
  return res.json();
}

export async function getTodayBoard(): Promise<TodayBoard> {
  const res = await fetch(`${BASE_URL}/attendance/today`, { headers: authHeaders() });
  if (!res.ok) throw res;
  return res.json();
}

export async function getMyAttendanceMonth(month?: string): Promise<AttendanceMonth> {
  const q = month ? `?month=${month}` : "";
  const res = await fetch(`${BASE_URL}/attendance/me${q}`, { headers: authHeaders() });
  if (!res.ok) throw res;
  return res.json();
}

export async function getRandomPhrases(count = 3): Promise<AttendancePhrase[]> {
  const res = await fetch(`${BASE_URL}/attendance/phrases/random?count=${count}`, { headers: authHeaders() });
  if (!res.ok) throw res;
  return res.json();
}

export async function getMyAttendanceWins(): Promise<import("@/types").MyAttendanceWin[]> {
  const res = await fetch(`${BASE_URL}/attendance/me/wins`, { headers: authHeaders() });
  if (!res.ok) throw res;
  return res.json();
}

export async function getMyPendingRewards(): Promise<{ attendance: number; gacha: number; total: number }> {
  const res = await fetch(`${BASE_URL}/attendance/me/pending-rewards`, { headers: authHeaders() });
  if (!res.ok) throw res;
  return res.json();
}

// ===== 뽑기 =====
export async function getGachaPrizes(): Promise<GachaPrizeInfo[]> {
  const res = await fetch(`${BASE_URL}/gacha/prizes`, { headers: authHeaders() });
  if (!res.ok) throw res;
  return res.json();
}

export async function drawGacha(prizeId: number): Promise<GachaDrawResult> {
  const res = await fetch(`${BASE_URL}/gacha/draw`, {
    method: "POST",
    headers: authHeaders(),
    body: JSON.stringify({ prizeId }),
  });
  if (!res.ok) throw res;
  return res.json();
}

export async function getGachaHistory(page = 0, size = 20): Promise<PageResponse<GachaDrawRecord>> {
  const res = await fetch(`${BASE_URL}/gacha/me/history?page=${page}&size=${size}`, { headers: authHeaders() });
  if (!res.ok) throw res;
  return res.json();
}

export async function getRecentGachaWins(limit = 10): Promise<GachaRecentWin[]> {
  const res = await fetch(`${BASE_URL}/gacha/recent-wins?limit=${limit}`, { headers: authHeaders() });
  if (!res.ok) throw res;
  return res.json();
}

export async function getGachaQuota(): Promise<GachaQuota> {
  const res = await fetch(`${BASE_URL}/gacha/me/quota`, { headers: authHeaders() });
  if (!res.ok) throw res;
  return res.json();
}

// ===== 광장 위너 =====
export async function getPlazaWinners(): Promise<PlazaWinner[]> {
  const res = await fetch(`${BASE_URL}/plaza/winners`, { cache: "no-store" });
  if (!res.ok) throw res;
  return res.json();
}

// ===== 식물 성장 =====
export async function getMyPlantGrowth(): Promise<PlantGrowth> {
  const res = await fetch(`${BASE_URL}/plant/me`, { headers: authHeaders() });
  if (!res.ok) throw res;
  return res.json();
}

export async function getUserPlantGrowth(userId: number): Promise<PlantGrowth> {
  const res = await fetch(`${BASE_URL}/plant/${userId}`, { headers: authHeaders() });
  if (!res.ok) throw res;
  return res.json();
}

// ===== 관리자 - 출석 =====
export async function adminGetAttendanceStats(from: string, to: string): Promise<any> {
  const res = await fetch(`${BASE_URL}/admin/attendance/stats?from=${from}&to=${to}`, { headers: authHeaders() });
  if (!res.ok) throw res;
  return res.json();
}

export async function adminGetAttendanceRanking(from: string, to: string): Promise<any> {
  const res = await fetch(`${BASE_URL}/admin/attendance/ranking?from=${from}&to=${to}`, { headers: authHeaders() });
  if (!res.ok) throw res;
  return res.json();
}

export async function adminDrawWinnerManual(date: string): Promise<any> {
  const res = await fetch(`${BASE_URL}/admin/attendance/draw-winner?date=${date}`, {
    method: "POST",
    headers: authHeaders(),
  });
  if (!res.ok) throw res;
  return res.json();
}

export async function adminGetWinners(from: string, to: string): Promise<any> {
  const res = await fetch(`${BASE_URL}/admin/attendance/winners?from=${from}&to=${to}`, { headers: authHeaders() });
  if (!res.ok) throw res;
  return res.json();
}

export async function adminListPhrases(): Promise<AttendancePhrase[]> {
  const res = await fetch(`${BASE_URL}/admin/attendance/phrases`, { headers: authHeaders() });
  if (!res.ok) throw res;
  return res.json();
}

export async function adminCreatePhrase(body: { phrase: string; category: string }): Promise<AttendancePhrase> {
  const res = await fetch(`${BASE_URL}/admin/attendance/phrases`, {
    method: "POST",
    headers: authHeaders(),
    body: JSON.stringify(body),
  });
  if (!res.ok) throw res;
  return res.json();
}

export async function adminUpdatePhrase(id: number, body: { phrase?: string; category?: string; active?: boolean }): Promise<AttendancePhrase> {
  const res = await fetch(`${BASE_URL}/admin/attendance/phrases/${id}`, {
    method: "PUT",
    headers: authHeaders(),
    body: JSON.stringify(body),
  });
  if (!res.ok) throw res;
  return res.json();
}

export async function adminDeletePhrase(id: number): Promise<void> {
  const res = await fetch(`${BASE_URL}/admin/attendance/phrases/${id}`, {
    method: "DELETE",
    headers: authHeaders(),
  });
  if (!res.ok) throw res;
}

// ===== 관리자 - 뽑기 =====
export async function adminListAllPrizes(): Promise<GachaPrizeInfo[]> {
  const res = await fetch(`${BASE_URL}/admin/gacha/prizes`, { headers: authHeaders() });
  if (!res.ok) throw res;
  return res.json();
}

export async function adminCreatePrize(body: AdminCreatePrizeRequest, imageFile?: File): Promise<GachaPrizeInfo> {
  const token = getToken();
  const fd = new FormData();
  fd.append("name", body.name);
  if (body.description) fd.append("description", body.description);
  fd.append("cashValue", String(body.cashValue));
  fd.append("totalStock", String(body.totalStock));
  fd.append("tier", body.tier);
  if (body.evMultiplier != null) fd.append("evMultiplier", String(body.evMultiplier));
  if (body.displayOrder != null) fd.append("displayOrder", String(body.displayOrder));
  if (body.guaranteed != null) fd.append("guaranteed", String(body.guaranteed));
  if (imageFile) fd.append("image", imageFile);
  const res = await fetch(`${BASE_URL}/admin/gacha/prizes`, {
    method: "POST",
    headers: token ? { Authorization: `Bearer ${token}` } : {},
    body: fd,
  });
  if (!res.ok) throw res;
  return res.json();
}

export async function adminUpdatePrize(id: number, body: AdminUpdatePrizeRequest, imageFile?: File): Promise<GachaPrizeInfo> {
  const token = getToken();
  const fd = new FormData();
  if (body.name != null) fd.append("name", body.name);
  if (body.description != null) fd.append("description", body.description);
  if (body.cashValue != null) fd.append("cashValue", String(body.cashValue));
  if (body.totalStock != null) fd.append("totalStock", String(body.totalStock));
  if (body.remainingStock != null) fd.append("remainingStock", String(body.remainingStock));
  if (body.tier != null) fd.append("tier", body.tier);
  if (body.evMultiplier != null) fd.append("evMultiplier", String(body.evMultiplier));
  if (body.active != null) fd.append("active", String(body.active));
  if (body.displayOrder != null) fd.append("displayOrder", String(body.displayOrder));
  if (body.guaranteed != null) fd.append("guaranteed", String(body.guaranteed));
  if (imageFile) fd.append("image", imageFile);
  const res = await fetch(`${BASE_URL}/admin/gacha/prizes/${id}`, {
    method: "PUT",
    headers: token ? { Authorization: `Bearer ${token}` } : {},
    body: fd,
  });
  if (!res.ok) throw res;
  return res.json();
}

export async function adminDeactivatePrize(id: number): Promise<void> {
  const res = await fetch(`${BASE_URL}/admin/gacha/prizes/${id}`, {
    method: "DELETE",
    headers: authHeaders(),
  });
  if (!res.ok) throw res;
}

export async function adminListSurveyDeliveries(
  status = "PENDING",
  surveyId?: number
): Promise<import("@/types").AdminSurveyDelivery[]> {
  const params = new URLSearchParams({ status });
  if (surveyId != null) params.set("surveyId", String(surveyId));
  const res = await fetch(`${BASE_URL}/admin/survey-deliveries?${params}`, { headers: authHeaders() });
  if (!res.ok) throw res;
  return res.json();
}

export async function adminUpdateSurveyDelivery(
  id: number,
  data: { status?: string; trackingNumber?: string; memo?: string }
): Promise<import("@/types").AdminSurveyDelivery> {
  const res = await fetch(`${BASE_URL}/admin/survey-deliveries/${id}`, {
    method: "PATCH",
    headers: { "Content-Type": "application/json", ...authHeaders() },
    body: JSON.stringify(data),
  });
  if (!res.ok) throw res;
  return res.json();
}

export async function adminListDeliveries(status = "PENDING"): Promise<import("@/types").AdminDeliveryItem[]> {
  const res = await fetch(`${BASE_URL}/admin/gacha/deliveries?status=${status}`, { headers: authHeaders() });
  if (!res.ok) throw res;
  return res.json();
}

export async function adminMarkDelivered(drawId: number, memo?: string): Promise<GachaDrawRecord> {
  const res = await fetch(`${BASE_URL}/admin/gacha/deliveries/${drawId}/deliver`, {
    method: "PATCH",
    headers: authHeaders(),
    body: JSON.stringify({ memo }),
  });
  if (!res.ok) throw res;
  return res.json();
}

export async function adminListAttendanceDeliveries(status = "PENDING"): Promise<import("@/types").AdminAttendanceDeliveryItem[]> {
  const res = await fetch(`${BASE_URL}/admin/attendance/deliveries?status=${status}`, { headers: authHeaders() });
  if (!res.ok) throw res;
  return res.json();
}

export async function adminMarkAttendanceDelivered(checkinId: number, memo?: string): Promise<import("@/types").AdminAttendanceDeliveryItem> {
  const res = await fetch(`${BASE_URL}/admin/attendance/deliveries/${checkinId}/deliver`, {
    method: "PATCH",
    headers: authHeaders(),
    body: JSON.stringify({ memo }),
  });
  if (!res.ok) throw res;
  return res.json();
}

export async function adminGetGachaStats(from: string, to: string): Promise<any> {
  const res = await fetch(`${BASE_URL}/admin/gacha/stats?from=${from}&to=${to}`, { headers: authHeaders() });
  if (!res.ok) throw res;
  return res.json();
}

export async function adminSimulateEv(prizeId: number, ev: number): Promise<any> {
  const res = await fetch(`${BASE_URL}/admin/gacha/simulate?prizeId=${prizeId}&ev=${ev}`, { headers: authHeaders() });
  if (!res.ok) throw res;
  return res.json();
}

export async function adminGetDrawHistory(params: {
  nickname?: string;
  from?: string;
  to?: string;
  prizeId?: number;
  winnerOnly?: boolean;
  page?: number;
  size?: number;
}): Promise<AdminDrawHistoryPage> {
  const q = new URLSearchParams();
  if (params.nickname) q.set("nickname", params.nickname);
  if (params.from) q.set("from", params.from);
  if (params.to) q.set("to", params.to);
  if (params.prizeId && params.prizeId > 0) q.set("prizeId", String(params.prizeId));
  if (params.winnerOnly) q.set("winnerOnly", "true");
  if (params.page !== undefined) q.set("page", String(params.page));
  if (params.size !== undefined) q.set("size", String(params.size));
  const res = await fetch(`${BASE_URL}/gacha/admin/draws?${q}`, { headers: authHeaders() });
  if (!res.ok) throw res;
  return res.json();
}

export async function adminSecretDraw(prizeId: number, candidateUserIds: number[], count: number = 1): Promise<SecretDrawResult[]> {
  const res = await fetch(`${BASE_URL}/admin/gacha/secret-draw`, {
    method: "POST",
    headers: authHeaders(),
    body: JSON.stringify({ prizeId, candidateUserIds, count }),
  });
  if (!res.ok) throw res;
  return res.json();
}

// ===== 공지사항 =====
export interface AnnouncementItem {
  id: number;
  title: string;
  content: string;
  active: boolean;
  type: "MANUAL" | "BIRTHDAY" | "EVENT";
  relatedUrl?: string | null;
  relatedLabel?: string | null;
  expiresAt?: string | null;
  createdAt: string;
}

export async function getActiveAnnouncement(): Promise<AnnouncementItem | null> {
  try {
    const res = await fetch(`${BASE_URL}/announcements/active`, { cache: "no-store" });
    if (res.status === 204) return null;
    if (!res.ok) return null;
    return res.json();
  } catch { return null; }
}

export async function getActiveAnnouncements(): Promise<AnnouncementItem[]> {
  try {
    const res = await fetch(`${BASE_URL}/announcements/active-list`, { cache: "no-store" });
    if (!res.ok) return [];
    return res.json();
  } catch { return []; }
}

export async function adminListAnnouncements(): Promise<AnnouncementItem[]> {
  const res = await fetch(`${BASE_URL}/admin/announcements`, { headers: authHeaders() });
  if (!res.ok) throw res;
  return res.json();
}

export async function adminCreateAnnouncement(title: string, content: string, options?: { type?: AnnouncementItem["type"]; relatedUrl?: string; relatedLabel?: string; expiresAt?: string }): Promise<AnnouncementItem> {
  const res = await fetch(`${BASE_URL}/admin/announcements`, {
    method: "POST",
    headers: authHeaders(),
    body: JSON.stringify({ title, content, ...options }),
  });
  if (!res.ok) throw res;
  return res.json();
}

export async function adminUpdateAnnouncement(
  id: number,
  title: string,
  content: string,
  options?: { type?: AnnouncementItem["type"]; relatedUrl?: string; relatedLabel?: string; expiresAt?: string | null }
): Promise<AnnouncementItem> {
  const res = await fetch(`${BASE_URL}/admin/announcements/${id}`, {
    method: "PUT",
    headers: authHeaders(),
    body: JSON.stringify({ title, content, ...options }),
  });
  if (!res.ok) throw res;
  return res.json();
}

export async function adminActivateAnnouncement(id: number): Promise<AnnouncementItem> {
  const res = await fetch(`${BASE_URL}/admin/announcements/${id}/activate`, {
    method: "PATCH",
    headers: authHeaders(),
  });
  if (!res.ok) throw res;
  return res.json();
}

export async function adminDeactivateAllAnnouncements(): Promise<void> {
  const res = await fetch(`${BASE_URL}/admin/announcements/deactivate-all`, {
    method: "DELETE",
    headers: authHeaders(),
  });
  if (!res.ok) throw res;
}

export async function adminDeleteAnnouncement(id: number): Promise<void> {
  const res = await fetch(`${BASE_URL}/admin/announcements/${id}`, {
    method: "DELETE",
    headers: authHeaders(),
  });
  if (!res.ok) throw res;
}

// ===== 관리자 - 생일 =====
export async function getUpcomingBirthdays(): Promise<import("@/types").UpcomingBirthday[]> {
  const res = await fetch(`${BASE_URL}/admin/birthdays/upcoming`, {
    headers: authHeaders(),
    cache: "no-store",
  });
  if (!res.ok) return [];
  return res.json();
}

export async function acknowledgeBirthday(targetUserId: number): Promise<void> {
  const res = await fetch(`${BASE_URL}/admin/birthdays/${targetUserId}/acknowledge`, {
    method: "POST",
    headers: authHeaders(),
  });
  if (!res.ok) throw res;
}

// ===== 관리자 - 가입 설정 =====
export async function getAdminRegistrationOpen(): Promise<boolean> {
  const res = await fetch(`${BASE_URL}/admin/settings/registration-open`, {
    headers: authHeaders(),
    cache: "no-store",
  });
  if (!res.ok) return true;
  const data = await res.json();
  return data.open !== false;
}

export async function setAdminRegistrationOpen(open: boolean): Promise<boolean> {
  const res = await fetch(`${BASE_URL}/admin/settings/registration-open`, {
    method: "PUT",
    headers: { "Content-Type": "application/json", ...authHeaders() },
    body: JSON.stringify({ open }),
  });
  if (!res.ok) throw new Error("Failed to update registration setting");
  const data = await res.json();
  return data.open !== false;
}

// ===== 관리자 - 게시글 =====
export async function adminListPosts(params: {
  page?: number; size?: number; category?: string; keyword?: string;
} = {}): Promise<AdminPostPage> {
  const qs = new URLSearchParams();
  if (params.page != null) qs.set("page", String(params.page));
  if (params.size != null) qs.set("size", String(params.size));
  if (params.category) qs.set("category", params.category);
  if (params.keyword) qs.set("keyword", params.keyword);
  const res = await fetch(`${BASE_URL}/admin/posts?${qs.toString()}`, {
    headers: authHeaders(),
    cache: "no-store",
  });
  if (!res.ok) throw res;
  return res.json();
}

export async function adminUpdatePost(id: number, data: {
  title?: string; content?: string; category?: string; anonymous?: boolean;
}): Promise<void> {
  const res = await fetch(`${BASE_URL}/admin/posts/${id}`, {
    method: "PUT",
    headers: { "Content-Type": "application/json", ...authHeaders() },
    body: JSON.stringify(data),
  });
  if (!res.ok) throw res;
}

export async function adminDeletePost(id: number): Promise<void> {
  const res = await fetch(`${BASE_URL}/admin/posts/${id}`, {
    method: "DELETE",
    headers: authHeaders(),
  });
  if (!res.ok) throw res;
}

// ===== 관리자 - 댓글 =====
export async function adminGetComments(postId: number): Promise<{
  id: number; content: string; authorName: string; authorId: number | null;
  parentId: number | null; deleted: boolean; createdAt: string; updatedAt: string | null;
}[]> {
  const res = await fetch(`${BASE_URL}/admin/posts/${postId}/comments`, {
    headers: authHeaders(), cache: "no-store",
  });
  if (!res.ok) throw res;
  return res.json();
}

export async function adminAddComment(postId: number, content: string, parentId?: number): Promise<{
  id: number; content: string; authorName: string; parentId: number | null; deleted: boolean; createdAt: string;
}> {
  const res = await fetch(`${BASE_URL}/admin/posts/${postId}/comments`, {
    method: "POST",
    headers: { "Content-Type": "application/json", ...authHeaders() },
    body: JSON.stringify({ content, ...(parentId != null ? { parentId } : {}) }),
  });
  if (!res.ok) throw res;
  return res.json();
}

export async function adminUpdateComment(postId: number, commentId: number, content: string): Promise<void> {
  const res = await fetch(`${BASE_URL}/admin/posts/${postId}/comments/${commentId}`, {
    method: "PUT",
    headers: { "Content-Type": "application/json", ...authHeaders() },
    body: JSON.stringify({ content }),
  });
  if (!res.ok) throw res;
}

export async function adminDeleteComment(postId: number, commentId: number): Promise<void> {
  const res = await fetch(`${BASE_URL}/admin/posts/${postId}/comments/${commentId}`, {
    method: "DELETE",
    headers: authHeaders(),
  });
  if (!res.ok) throw res;
}

// ===== 관리자 - 좋아요 =====
export async function adminGetLikeStatus(postId: number): Promise<{ liked: boolean; likeCount: number }> {
  const res = await fetch(`${BASE_URL}/admin/posts/${postId}/like`, {
    headers: authHeaders(), cache: "no-store",
  });
  if (!res.ok) throw res;
  return res.json();
}

export async function adminToggleLike(postId: number): Promise<{ liked: boolean; likeCount: number }> {
  const res = await fetch(`${BASE_URL}/admin/posts/${postId}/like`, {
    method: "POST",
    headers: authHeaders(),
  });
  if (!res.ok) throw res;
  return res.json();
}

// ========== 설문(투표) ==========

export async function createSurvey(formData: FormData): Promise<{ postId: number; surveyId: number }> {
  const token = getToken();
  const res = await fetch(`${BASE_URL}/surveys`, {
    method: "POST",
    headers: token ? { Authorization: `Bearer ${token}` } : {},
    body: formData,
  });
  if (!res.ok) {
    handleUnauthorized(res);
    const data = await res.json().catch(() => null);
    throw new Error(data?.message || "설문 생성에 실패했습니다.");
  }
  return res.json();
}

export async function getSurveyByPost(postId: number): Promise<Survey> {
  const token = getToken();
  const res = await fetch(`${BASE_URL}/surveys/by-post/${postId}`, {
    cache: "no-store",
    headers: token ? { Authorization: `Bearer ${token}` } : {},
  });
  if (!res.ok) throw new Error("설문을 불러오지 못했습니다.");
  return res.json();
}

export class ProfileIncompleteError extends Error {
  constructor(message: string) {
    super(message);
    this.name = "ProfileIncompleteError";
  }
}

export async function voteOnSurvey(
  surveyId: number,
  optionId: number,
  recipientName?: string
): Promise<void> {
  const res = await fetch(`${BASE_URL}/surveys/${surveyId}/vote`, {
    method: "POST",
    headers: { "Content-Type": "application/json", ...authHeaders() },
    body: JSON.stringify({ optionId, recipientName }),
  });
  if (!res.ok) {
    const data = await res.json().catch(() => null);
    if (data?.code === "PROFILE_INCOMPLETE") {
      throw new ProfileIncompleteError(data.message || "배송지를 등록해 주세요.");
    }
    throw new Error(data?.message || "투표에 실패했습니다.");
  }
}

export async function addSurveyOption(surveyId: number, text: string): Promise<SurveyOption> {
  const res = await fetch(`${BASE_URL}/surveys/${surveyId}/options`, {
    method: "POST",
    headers: authHeaders(),
    body: JSON.stringify({ text }),
  });
  if (!res.ok) {
    const data = await res.json().catch(() => null);
    throw new Error(data?.message || "옵션 추가에 실패했습니다.");
  }
  return res.json();
}

export async function getSurveyNotices(): Promise<SurveyNotice[]> {
  const res = await fetch(`${BASE_URL}/surveys/notices`, { cache: "no-store" });
  if (!res.ok) return [];
  return res.json();
}

export async function getSurveyVotes(surveyId: number): Promise<SurveyVoteDetail[]> {
  const res = await fetch(`${BASE_URL}/surveys/${surveyId}/votes`, {
    cache: "no-store",
    headers: authHeaders(),
  });
  if (!res.ok) throw new Error("투표 현황을 불러오지 못했습니다.");
  return res.json();
}

export async function closeSurveyByPost(postId: number): Promise<void> {
  const res = await fetch(`${BASE_URL}/surveys/close-by-post/${postId}`, {
    method: "PATCH",
    headers: authHeaders(),
  });
  if (!res.ok) {
    const msg = await res.text().catch(() => "투표 종료 실패");
    throw new Error(msg);
  }
}

export async function deleteSurveyOption(surveyId: number, optionId: number): Promise<void> {
  const res = await fetch(`${BASE_URL}/surveys/${surveyId}/options/${optionId}`, {
    method: "DELETE",
    headers: authHeaders(),
  });
  if (!res.ok) {
    const msg = await res.text().catch(() => "삭제 실패");
    throw new Error(msg);
  }
}

export async function addAdminSurveyOption(
  surveyId: number,
  text: string | null,
  image: File | null
): Promise<SurveyOption> {
  const fd = new FormData();
  if (text) fd.append("text", text);
  if (image) fd.append("image", image);
  const token = getToken();
  const res = await fetch(`${BASE_URL}/surveys/${surveyId}/admin-options`, {
    method: "POST",
    headers: token ? { Authorization: `Bearer ${token}` } : {},
    body: fd,
  });
  if (!res.ok) {
    const msg = await res.text().catch(() => "옵션 추가 실패");
    throw new Error(msg);
  }
  return res.json();
}

export async function updateSurveyMeta(surveyId: number, title: string, closesAt: string): Promise<void> {
  const res = await fetch(`${BASE_URL}/surveys/${surveyId}/meta`, {
    method: "PATCH",
    headers: authHeaders(),
    body: JSON.stringify({ title, closesAt }),
  });
  if (!res.ok) {
    const msg = await res.text().catch(() => "수정 실패");
    throw new Error(msg);
  }
}

export async function updateSurveyOption(
  surveyId: number,
  optionId: number,
  text: string | null,
  image: File | null,
  description?: string | null
): Promise<void> {
  const fd = new FormData();
  if (text !== null) fd.append("text", text);
  if (image) fd.append("image", image);
  if (description !== undefined && description !== null) fd.append("description", description);
  const token = getToken();
  const res = await fetch(`${BASE_URL}/surveys/${surveyId}/options/${optionId}`, {
    method: "PATCH",
    headers: token ? { Authorization: `Bearer ${token}` } : {},
    body: fd,
  });
  if (!res.ok) {
    const msg = await res.text().catch(() => "옵션 수정 실패");
    throw new Error(msg);
  }
}

export async function closeSurvey(surveyId: number): Promise<void> {
  const res = await fetch(`${BASE_URL}/surveys/${surveyId}/close`, {
    method: "PATCH",
    credentials: "include",
  });
  if (!res.ok) {
    const msg = await res.text().catch(() => "투표 종료 실패");
    throw new Error(msg);
  }
}

// ========== 요청 (간식 · 사무용품) ==========

export async function getSnackCategories(): Promise<SnackSsgCategoryInfo[]> {
  const res = await fetch(`${BASE_URL}/requests/snacks/categories`, {
    headers: authHeaders(),
    cache: "no-store",
  });
  if (!res.ok) {
    handleUnauthorized(res);
    throw new Error(await res.text());
  }
  return res.json();
}

export async function getSnackCatalog(params?: {
  q?: string;
  requestedOnly?: boolean;
  category?: SnackSsgCategory;
  page?: number;
  size?: number;
}): Promise<PageResponse<SnackCatalogCard>> {
  const qs = new URLSearchParams();
  if (params?.q) qs.set("q", params.q);
  if (params?.requestedOnly) qs.set("requestedOnly", "true");
  if (params?.category) qs.set("category", params.category);
  if (params?.page !== undefined) qs.set("page", String(params.page));
  if (params?.size !== undefined) qs.set("size", String(params.size));
  const res = await fetch(`${BASE_URL}/requests/snacks/catalog?${qs.toString()}`, {
    headers: authHeaders(),
    cache: "no-store",
  });
  if (!res.ok) {
    handleUnauthorized(res);
    throw new Error(await res.text());
  }
  return res.json();
}

export async function getMySnackRequests(): Promise<SnackRequest[]> {
  const res = await fetch(`${BASE_URL}/requests/snacks/mine`, {
    headers: authHeaders(),
    cache: "no-store",
  });
  if (!res.ok) {
    handleUnauthorized(res);
    throw new Error(await res.text());
  }
  return res.json();
}

export async function createSnackRequest(catalogItemId: number, quantity: number): Promise<SnackRequest> {
  const res = await fetch(`${BASE_URL}/requests/snacks`, {
    method: "POST",
    headers: authHeaders(),
    body: JSON.stringify({ catalogItemId, quantity }),
  });
  if (!res.ok) {
    handleUnauthorized(res);
    throw new Error(await res.text());
  }
  return res.json();
}

export async function updateSnackRequest(id: number, quantity: number): Promise<SnackRequest> {
  const res = await fetch(`${BASE_URL}/requests/snacks/${id}`, {
    method: "PATCH",
    headers: authHeaders(),
    body: JSON.stringify({ quantity }),
  });
  if (!res.ok) {
    handleUnauthorized(res);
    throw new Error(await res.text());
  }
  return res.json();
}

export async function cancelSnackRequest(id: number): Promise<void> {
  const res = await fetch(`${BASE_URL}/requests/snacks/${id}`, {
    method: "DELETE",
    headers: authHeaders(),
  });
  if (!res.ok) {
    handleUnauthorized(res);
    throw new Error(await res.text());
  }
}

export async function getMySupplyRequests(): Promise<SupplyRequest[]> {
  const res = await fetch(`${BASE_URL}/requests/supplies/mine`, {
    headers: authHeaders(),
    cache: "no-store",
  });
  if (!res.ok) {
    handleUnauthorized(res);
    throw new Error(await res.text());
  }
  return res.json();
}

export async function createSupplyRequest(body: {
  title: string;
  quantity: number;
  memo?: string | null;
}): Promise<SupplyRequest> {
  const res = await fetch(`${BASE_URL}/requests/supplies`, {
    method: "POST",
    headers: authHeaders(),
    body: JSON.stringify(body),
  });
  if (!res.ok) {
    handleUnauthorized(res);
    throw new Error(await res.text());
  }
  return res.json();
}

export async function updateSupplyRequest(
  id: number,
  body: { title?: string; quantity?: number; memo?: string | null }
): Promise<SupplyRequest> {
  const res = await fetch(`${BASE_URL}/requests/supplies/${id}`, {
    method: "PATCH",
    headers: authHeaders(),
    body: JSON.stringify(body),
  });
  if (!res.ok) {
    handleUnauthorized(res);
    throw new Error(await res.text());
  }
  return res.json();
}

export async function cancelSupplyRequest(id: number): Promise<void> {
  const res = await fetch(`${BASE_URL}/requests/supplies/${id}`, {
    method: "DELETE",
    headers: authHeaders(),
  });
  if (!res.ok) {
    handleUnauthorized(res);
    throw new Error(await res.text());
  }
}

export async function adminGetGroupedSnackRequests(): Promise<SnackGroupedPending[]> {
  const res = await fetch(`${BASE_URL}/admin/requests/snacks/grouped`, {
    headers: authHeaders(),
    cache: "no-store",
  });
  if (!res.ok) {
    handleUnauthorized(res);
    throw new Error(await res.text());
  }
  return res.json();
}

export async function adminListSnackHistory(
  status: SnackHistoryStatusFilter = "ALL"
): Promise<AdminSnackHistoryItem[]> {
  const qs = new URLSearchParams({ status });
  const res = await fetch(`${BASE_URL}/admin/requests/snacks/history?${qs.toString()}`, {
    headers: authHeaders(),
    cache: "no-store",
  });
  if (!res.ok) {
    handleUnauthorized(res);
    throw new Error(await res.text());
  }
  return res.json();
}

/** 서버 에러 본문 `{"message": "..."}` 이면 message 만, 아니면 본문 그대로. */
async function responseErrorText(res: Response): Promise<string> {
  const text = await res.text().catch(() => "");
  try {
    const data = JSON.parse(text);
    if (data && typeof data.message === "string" && data.message) return data.message;
  } catch {
    /* not json */
  }
  return text || `요청 실패 (${res.status})`;
}

export async function adminSetSnackDefaultOrderQty(
  catalogItemId: number,
  defaultOrderQty: number
): Promise<void> {
  const res = await fetch(
    `${BASE_URL}/admin/requests/catalog/${catalogItemId}/default-order-qty`,
    {
      method: "PATCH",
      headers: authHeaders(),
      body: JSON.stringify({ defaultOrderQty }),
    }
  );
  if (!res.ok) {
    handleUnauthorized(res);
    throw new Error(await responseErrorText(res));
  }
}

export async function adminBulkSnackRequests(body: SnackBulkRequest): Promise<SnackBulkResult> {
  const res = await fetch(`${BASE_URL}/admin/requests/snacks/bulk`, {
    method: "POST",
    headers: authHeaders(),
    body: JSON.stringify(body),
  });
  if (!res.ok) {
    handleUnauthorized(res);
    throw new Error(await responseErrorText(res));
  }
  return res.json();
}

/** memo 가 비어 있고 notify=false 면 서버가 메모를 지운다. */
export async function adminSetSnackMemo(id: number, memo: string, notify: boolean): Promise<void> {
  const res = await fetch(`${BASE_URL}/admin/requests/snacks/${id}/memo`, {
    method: "POST",
    headers: authHeaders(),
    body: JSON.stringify({ memo, notify }),
  });
  if (!res.ok) {
    handleUnauthorized(res);
    throw new Error(await responseErrorText(res));
  }
}

/** REJECTED 신청을 대기 또는 구매 완료로 되돌린다. */
export async function adminRestoreSnackRequest(
  id: number,
  target: "PENDING" | "PURCHASED",
  memo?: string
): Promise<void> {
  const res = await fetch(`${BASE_URL}/admin/requests/snacks/${id}/restore`, {
    method: "POST",
    headers: authHeaders(),
    body: JSON.stringify(memo ? { target, memo } : { target }),
  });
  if (!res.ok) {
    handleUnauthorized(res);
    throw new Error(await responseErrorText(res));
  }
}

export async function adminListSnackOrderBatches(limit = 50): Promise<SnackOrderBatch[]> {
  const res = await fetch(`${BASE_URL}/admin/requests/snacks/batches?limit=${limit}`, {
    headers: authHeaders(),
    cache: "no-store",
  });
  if (!res.ok) {
    handleUnauthorized(res);
    throw new Error(await responseErrorText(res));
  }
  return res.json();
}

export async function adminUpdateSnackOrderBatch(
  id: number,
  body: SnackOrderBatchInput
): Promise<void> {
  const res = await fetch(`${BASE_URL}/admin/requests/snacks/batches/${id}`, {
    method: "PATCH",
    headers: authHeaders(),
    body: JSON.stringify(body),
  });
  if (!res.ok) {
    handleUnauthorized(res);
    throw new Error(await responseErrorText(res));
  }
}

export async function adminCheckSnackStock(
  catalogItemIds?: number[]
): Promise<SnackStockCheckResult> {
  const res = await fetch(`${BASE_URL}/admin/requests/catalog/stock-check`, {
    method: "POST",
    headers: authHeaders(),
    body: JSON.stringify({ catalogItemIds: catalogItemIds ?? [] }),
  });
  if (!res.ok) {
    handleUnauthorized(res);
    throw new Error(await responseErrorText(res));
  }
  return res.json();
}

function filenameFromDisposition(header: string | null): string | null {
  if (!header) return null;
  const star = /filename\*=UTF-8''([^;]+)/i.exec(header);
  if (star) {
    try {
      return decodeURIComponent(star[1].trim());
    } catch {
      /* fall through */
    }
  }
  const plain = /filename="?([^";]+)"?/i.exec(header);
  return plain ? plain[1].trim() : null;
}

/** 간식 신청 내보내기. 인증 헤더가 필요해 fetch → blob → 임시 링크로 저장한다. */
export async function adminDownloadSnackExport(
  status: SnackExportStatus,
  format: SnackExportFormat
): Promise<void> {
  const qs = new URLSearchParams({ status, format });
  const res = await fetch(`${BASE_URL}/admin/requests/snacks/export?${qs.toString()}`, {
    headers: authHeaders(),
    cache: "no-store",
  });
  if (!res.ok) {
    handleUnauthorized(res);
    throw new Error(await responseErrorText(res));
  }
  const blob = await res.blob();
  const filename =
    filenameFromDisposition(res.headers.get("Content-Disposition")) ||
    `snack-requests-${status.toLowerCase()}.${format}`;
  const url = URL.createObjectURL(blob);
  const a = document.createElement("a");
  a.href = url;
  a.download = filename;
  document.body.appendChild(a);
  a.click();
  a.remove();
  setTimeout(() => URL.revokeObjectURL(url), 1000);
}

export async function adminPurchaseSnackItem(catalogItemId: number): Promise<{ updated: number }> {
  const res = await fetch(`${BASE_URL}/admin/requests/snacks/items/${catalogItemId}/purchase`, {
    method: "POST",
    headers: authHeaders(),
  });
  if (!res.ok) {
    handleUnauthorized(res);
    throw new Error(await res.text());
  }
  return res.json();
}

export async function adminPurchaseSnackRequest(id: number): Promise<void> {
  const res = await fetch(`${BASE_URL}/admin/requests/snacks/${id}/purchase`, {
    method: "POST",
    headers: authHeaders(),
  });
  if (!res.ok) {
    handleUnauthorized(res);
    throw new Error(await res.text());
  }
}

export async function adminRejectSnackItem(
  catalogItemId: number,
  reason: RequestRejectReason,
  note?: string
): Promise<{ updated: number }> {
  const res = await fetch(`${BASE_URL}/admin/requests/snacks/items/${catalogItemId}/reject`, {
    method: "POST",
    headers: authHeaders(),
    body: JSON.stringify({ reason, note }),
  });
  if (!res.ok) {
    handleUnauthorized(res);
    throw new Error(await res.text());
  }
  return res.json();
}

export async function adminRejectSnackRequest(
  id: number,
  reason: RequestRejectReason,
  note?: string
): Promise<void> {
  const res = await fetch(`${BASE_URL}/admin/requests/snacks/${id}/reject`, {
    method: "POST",
    headers: authHeaders(),
    body: JSON.stringify({ reason, note }),
  });
  if (!res.ok) {
    handleUnauthorized(res);
    throw new Error(await res.text());
  }
}

export async function adminRejectPurchasedSnackRequest(
  id: number,
  reason: RequestRejectReason,
  note?: string
): Promise<void> {
  const res = await fetch(`${BASE_URL}/admin/requests/snacks/${id}/reject-purchased`, {
    method: "POST",
    headers: authHeaders(),
    body: JSON.stringify({ reason, note }),
  });
  if (!res.ok) {
    handleUnauthorized(res);
    throw new Error(await res.text());
  }
}

export async function adminListSupplyRequests(status?: string): Promise<AdminSupplyRequest[]> {
  const qs = new URLSearchParams();
  if (status) qs.set("status", status);
  const res = await fetch(`${BASE_URL}/admin/requests/supplies?${qs.toString()}`, {
    headers: authHeaders(),
    cache: "no-store",
  });
  if (!res.ok) {
    handleUnauthorized(res);
    throw new Error(await res.text());
  }
  return res.json();
}

export async function adminListSupplyHistory(): Promise<AdminSupplyRequest[]> {
  const res = await fetch(`${BASE_URL}/admin/requests/supplies/history`, {
    headers: authHeaders(),
    cache: "no-store",
  });
  if (!res.ok) {
    handleUnauthorized(res);
    throw new Error(await res.text());
  }
  return res.json();
}

export async function adminPurchaseSupplyRequest(id: number): Promise<void> {
  const res = await fetch(`${BASE_URL}/admin/requests/supplies/${id}/purchase`, {
    method: "POST",
    headers: authHeaders(),
  });
  if (!res.ok) {
    handleUnauthorized(res);
    throw new Error(await res.text());
  }
}

export async function adminRejectSupplyRequest(
  id: number,
  reason: RequestRejectReason,
  note?: string
): Promise<void> {
  const res = await fetch(`${BASE_URL}/admin/requests/supplies/${id}/reject`, {
    method: "POST",
    headers: authHeaders(),
    body: JSON.stringify({ reason, note }),
  });
  if (!res.ok) {
    handleUnauthorized(res);
    throw new Error(await res.text());
  }
}

export async function adminListSnackCatalog(params?: {
  q?: string;
  includeUnavailable?: boolean;
  category?: SnackSsgCategory;
  page?: number;
  size?: number;
}): Promise<PageResponse<AdminSnackCatalogItem>> {
  const qs = new URLSearchParams();
  if (params?.q) qs.set("q", params.q);
  if (params?.includeUnavailable !== undefined) {
    qs.set("includeUnavailable", String(params.includeUnavailable));
  }
  if (params?.category) qs.set("category", params.category);
  if (params?.page !== undefined) qs.set("page", String(params.page));
  if (params?.size !== undefined) qs.set("size", String(params.size));
  const res = await fetch(`${BASE_URL}/admin/requests/catalog?${qs.toString()}`, {
    headers: authHeaders(),
    cache: "no-store",
  });
  if (!res.ok) {
    handleUnauthorized(res);
    throw new Error(await res.text());
  }
  return res.json();
}

export async function adminSetSnackVisibility(id: number, hiddenFromUsers: boolean): Promise<void> {
  const res = await fetch(`${BASE_URL}/admin/requests/catalog/${id}/visibility`, {
    method: "PATCH",
    headers: authHeaders(),
    body: JSON.stringify({ hiddenFromUsers }),
  });
  if (!res.ok) {
    handleUnauthorized(res);
    throw new Error(await res.text());
  }
}

export async function adminSetSnackCategoryVisibility(
  category: SnackSsgCategory,
  hiddenFromUsers: boolean
): Promise<void> {
  const res = await fetch(
    `${BASE_URL}/admin/requests/catalog/categories/${category}/visibility`,
    {
      method: "PATCH",
      headers: authHeaders(),
      body: JSON.stringify({ hiddenFromUsers }),
    }
  );
  if (!res.ok) {
    handleUnauthorized(res);
    throw new Error(await res.text());
  }
}

export async function adminSyncSnackCatalog(): Promise<unknown> {
  const res = await fetch(`${BASE_URL}/admin/requests/catalog/sync`, {
    method: "POST",
    headers: authHeaders(),
  });
  if (!res.ok) {
    handleUnauthorized(res);
    throw new Error(await res.text());
  }
  if (res.status === 204) return null;
  return res.json().catch(() => null);
}

export async function adminGetCatalogSyncStatus(): Promise<CatalogSyncStatusInfo> {
  const res = await fetch(`${BASE_URL}/admin/requests/catalog/sync/status`, {
    headers: authHeaders(),
    cache: "no-store",
  });
  if (!res.ok) {
    handleUnauthorized(res);
    throw new Error(await res.text());
  }
  return res.json();
}
