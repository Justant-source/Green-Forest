package com.vgc.service;

import com.vgc.entity.*;
import com.vgc.repository.*;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;

import com.vgc.util.AppTime;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.LocalDate;
import java.time.temporal.IsoFields;
import java.util.List;

@Service
public class DropService {

    private final DropTransactionRepository dropTransactionRepository;
    private final QuestCompletionLogRepository questCompletionLogRepository;
    private final PostTagRepository postTagRepository;
    private final UserRepository userRepository;
    private final NotificationService notificationService;
    private final PlantGrowthService plantGrowthService;
    private final ActivityLogService activityLogService;

    public DropService(DropTransactionRepository dropTransactionRepository,
                       QuestCompletionLogRepository questCompletionLogRepository,
                       PostTagRepository postTagRepository,
                       UserRepository userRepository,
                       NotificationService notificationService,
                       PlantGrowthService plantGrowthService,
                       ActivityLogService activityLogService) {
        this.dropTransactionRepository = dropTransactionRepository;
        this.questCompletionLogRepository = questCompletionLogRepository;
        this.postTagRepository = postTagRepository;
        this.userRepository = userRepository;
        this.notificationService = notificationService;
        this.plantGrowthService = plantGrowthService;
        this.activityLogService = activityLogService;
    }

    /**
     * 게시글 작성 시 물방울 자동 지급 (핵심 로직)
     * @return 지급된 물방울 총량
     */
    @Transactional
    public int awardDropsForPost(User author, Post post, String category, List<User> taggedUsers) {
        int totalAwarded = 0;
        BigDecimal multiplier = author.getExpMultiplier() != null
                ? author.getExpMultiplier() : BigDecimal.ONE;

        switch (category) {
            case "긍정문구" -> {
                totalAwarded += awardDailyQuest(author, post, multiplier);
            }
            case "동료칭찬" -> {
                totalAwarded += awardWeeklyQuest(author, post, multiplier);
            }
        }

        // 태깅 보너스 처리
        if (taggedUsers != null && !taggedUsers.isEmpty()) {
            totalAwarded += awardTagBonuses(author, post, taggedUsers);
        }

        return totalAwarded;
    }

    /**
     * 긍정 문구 — 1일 1회, 10 물방울
     */
    private int awardDailyQuest(User author, Post post, BigDecimal multiplier) {
        String periodKey = AppTime.todayKst().toString(); // YYYY-MM-DD (KST)

        if (questCompletionLogRepository.existsByUserIdAndQuestTypeAndCategoryAndPeriodKey(
                author.getId(), QuestCompletionLog.TYPE_DAILY, "긍정문구", periodKey)) {
            return 0; // 이미 오늘 지급됨
        }

        int baseDrops = 10;
        int finalDrops = applyMultiplier(baseDrops, multiplier);

        // 중복 방지 로그 저장 (UNIQUE KEY로 동시성 방어)
        QuestCompletionLog log = new QuestCompletionLog();
        log.setUser(author);
        log.setQuestType(QuestCompletionLog.TYPE_DAILY);
        log.setCategory("긍정문구");
        log.setPeriodKey(periodKey);
        log.setPostId(post.getId());
        questCompletionLogRepository.save(log);

        recordTransaction(author, finalDrops, DropReasonType.DAILY_QUEST,
                "긍정 문구 작성 보상", post.getId());

        notificationService.createNotification(author, NotificationType.DROP_AWARD,
                "물방울 획득!", "긍정 문구 작성으로 💧" + finalDrops + " 물방울을 획득했어요!",
                post.getId());

        return finalDrops;
    }

    /**
     * 동료 칭찬 — 주 1회, 30 물방울
     */
    private int awardWeeklyQuest(User author, Post post, BigDecimal multiplier) {
        LocalDate now = AppTime.todayKst();
        int weekNumber = now.get(IsoFields.WEEK_OF_WEEK_BASED_YEAR);
        int weekYear = now.get(IsoFields.WEEK_BASED_YEAR);
        String periodKey = String.format("%d-W%02d", weekYear, weekNumber);

        if (questCompletionLogRepository.existsByUserIdAndQuestTypeAndCategoryAndPeriodKey(
                author.getId(), QuestCompletionLog.TYPE_WEEKLY, "동료칭찬", periodKey)) {
            return 0;
        }

        int baseDrops = 30;
        int finalDrops = applyMultiplier(baseDrops, multiplier);

        QuestCompletionLog log = new QuestCompletionLog();
        log.setUser(author);
        log.setQuestType(QuestCompletionLog.TYPE_WEEKLY);
        log.setCategory("동료칭찬");
        log.setPeriodKey(periodKey);
        log.setPostId(post.getId());
        questCompletionLogRepository.save(log);

        recordTransaction(author, finalDrops, DropReasonType.WEEKLY_QUEST,
                "동료 칭찬 작성 보상", post.getId());

        notificationService.createNotification(author, NotificationType.DROP_AWARD,
                "물방울 획득!", "동료 칭찬 작성으로 💧" + finalDrops + " 물방울을 획득했어요!",
                post.getId());

        return finalDrops;
    }

    /**
     * 동료 칭찬 주 1회 여부 확인 (PostService에서 사전 검증용)
     */
    public boolean hasPraisedThisWeek(Long userId) {
        LocalDate now = AppTime.todayKst();
        String periodKey = String.format("%d-W%02d",
                now.get(IsoFields.WEEK_BASED_YEAR),
                now.get(IsoFields.WEEK_OF_WEEK_BASED_YEAR));
        return questCompletionLogRepository.existsByUserIdAndQuestTypeAndCategoryAndPeriodKey(
                userId, QuestCompletionLog.TYPE_WEEKLY, "동료칭찬", periodKey);
    }

    /**
     * 태깅 보너스 — 1~2명: 각 30 물방울 / 3명 이상: 각 20 물방울 (동료칭찬 전용)
     */
    private int awardTagBonuses(User author, Post post, List<User> taggedUsers) {
        int totalTagBonus = 0;
        long validCount = taggedUsers.stream()
                .filter(u -> !u.getId().equals(author.getId()))
                .filter(u -> !postTagRepository.existsByPostIdAndTaggedUserId(post.getId(), u.getId()))
                .count();
        int tagDrops = validCount <= 2 ? 30 : 20;

        for (User taggedUser : taggedUsers) {
            if (taggedUser.getId().equals(author.getId())) {
                continue;
            }

            if (postTagRepository.existsByPostIdAndTaggedUserId(post.getId(), taggedUser.getId())) {
                continue;
            }

            PostTag postTag = new PostTag();
            postTag.setPost(post);
            postTag.setTaggedUser(taggedUser);
            postTagRepository.save(postTag);

            recordTransaction(taggedUser, tagDrops, DropReasonType.TAG_BONUS,
                    author.getNickname() + "님이 태깅|postId=" + post.getId(), post.getId());

            notificationService.createNotification(taggedUser, NotificationType.TAG,
                    "태깅되었어요!",
                    (post.isAnonymous() ? "익명의 그린메이커" : author.getNickname())
                            + "님이 회원님을 태깅했어요! 💧" + tagDrops + " 물방울 획득!",
                    post.getId());

            plantGrowthService.onPraiseReceived(taggedUser.getId(), post.getId());
            totalTagBonus += tagDrops;
        }

        return totalTagBonus;
    }

    /**
     * 태그 취소 — 태깅된 사람에게 준 TAG_BONUS를 회수하고 PostTag 삭제
     */
    @Transactional
    public void revokeTagBonus(User taggedUser, Post post) {
        List<DropTransaction> txList = dropTransactionRepository
                .findByUserIdAndReasonTypeAndRelatedPostId(taggedUser.getId(), DropReasonType.TAG_BONUS, post.getId());
        int totalRevoke = txList.stream().mapToInt(DropTransaction::getAmount).sum();
        if (totalRevoke > 0) {
            // 잔액이 모자라면 잔액만큼만 회수(0 클램프)하고 원장에도 실제 회수량을 기록한다
            recordClampedRevoke(taggedUser, totalRevoke, DropReasonType.TAG_BONUS,
                    "태그 취소 환수|postId=" + post.getId(), post.getId());
        }
        postTagRepository.findByPostId(post.getId()).stream()
                .filter(pt -> pt.getTaggedUser().getId().equals(taggedUser.getId()))
                .forEach(postTagRepository::delete);
        plantGrowthService.onPraiseRevoked(taggedUser.getId(), post.getId());
    }

    /**
     * 태그 추가 — 수정 시 새로 추가된 태그에 물방울 지급
     */
    @Transactional
    public void awardNewTagBonus(User author, Post post, User taggedUser) {
        if (taggedUser.getId().equals(author.getId())) return;
        if (postTagRepository.existsByPostIdAndTaggedUserId(post.getId(), taggedUser.getId())) return;

        PostTag postTag = new PostTag();
        postTag.setPost(post);
        postTag.setTaggedUser(taggedUser);
        postTagRepository.save(postTag);

        int tagDrops = dropTransactionRepository
                .findFirstByReasonTypeAndRelatedPostIdAndAmountGreaterThanOrderByCreatedAtAsc(
                        DropReasonType.TAG_BONUS, post.getId(), 0)
                .map(DropTransaction::getAmount)
                .orElse(30);

        recordTransaction(taggedUser, tagDrops, DropReasonType.TAG_BONUS,
                author.getNickname() + "님이 태깅|postId=" + post.getId(), post.getId());

        notificationService.createNotification(taggedUser, NotificationType.TAG,
                "태깅되었어요!",
                (post.isAnonymous() ? "익명의 그린메이커" : author.getNickname())
                        + "님이 회원님을 태깅했어요! 💧" + tagDrops + " 물방울 획득!",
                post.getId());

        plantGrowthService.onPraiseReceived(taggedUser.getId(), post.getId());
    }

    /**
     * 좋아요 보너스 — 좋아요 누른 사람에게 2 물방울 (글당 1회)
     */
    @Transactional
    public void awardDropsForLike(User liker, Post post) {
        // 사용자 행 잠금으로 동일 유저의 병렬 요청을 직렬화한 뒤, 잠금 읽기(최신 커밋 반영)로 중복 확인.
        // (REPEATABLE READ 에서는 일반 SELECT 가 오래된 스냅샷을 볼 수 있어 잠금 읽기를 쓴다)
        userRepository.lockRowById(liker.getId());
        if (!dropTransactionRepository.lockIdsByUserAndReasonAndPost(
                liker.getId(), DropReasonType.LIKE_BONUS.name(), post.getId()).isEmpty()) {
            return;
        }

        int drops = 2;
        recordTransaction(liker, drops, DropReasonType.LIKE_BONUS,
                "좋아요 보너스", post.getId());

        notificationService.createNotification(liker, NotificationType.DROP_AWARD,
                "물방울 획득!", "좋아요를 눌러 💧" + drops + " 물방울을 획득했어요!",
                post.getId());
    }

    /**
     * 댓글 보너스 — 댓글 작성자에게 5 물방울 (글당 최대 5회)
     */
    @Transactional
    public void awardDropsForComment(User commenter, Post post) {
        // 사용자 행 잠금 + 잠금 읽기로 병렬 댓글의 초과 지급을 막는다 (좋아요 보너스와 동일 방식)
        userRepository.lockRowById(commenter.getId());
        int count = dropTransactionRepository.lockIdsByUserAndReasonAndPost(
                commenter.getId(), DropReasonType.COMMENT_BONUS.name(), post.getId()).size();
        if (count >= 5) {
            return;
        }

        int drops = 5;
        recordTransaction(commenter, drops, DropReasonType.COMMENT_BONUS,
                "댓글 보너스", post.getId());

        notificationService.createNotification(commenter, NotificationType.DROP_AWARD,
                "물방울 획득!", "댓글을 달아 💧" + drops + " 물방울을 획득했어요!",
                post.getId());
    }

    /**
     * GM 수동 지급/차감
     */
    @Transactional
    public void gmManualAward(User admin, User target, int amount, String reason) {
        if (!"ADMIN".equals(admin.getRole())) {
            throw new RuntimeException("관리자 권한이 필요합니다.");
        }

        if (amount >= 0) {
            recordTransaction(target, amount, DropReasonType.GM_AWARD, reason, null);
        } else {
            // 보유량보다 많이 차감할 수 없다: 원자적 조건부 UPDATE 로 거부(400), 원장 행 없음
            recordSpend(target, -amount, DropReasonType.GM_DEDUCT, reason,
                    "보유 물방울보다 많이 차감할 수 없어요.");
        }

        String title = amount >= 0 ? "물방울 지급" : "물방울 차감";
        String body = "게임 마스터가 💧" + Math.abs(amount) + " 물방울을 "
                + (amount >= 0 ? "지급" : "차감") + "했어요. 사유: " + reason;
        notificationService.createNotification(target, NotificationType.DROP_AWARD,
                title, body, null);
    }

    /**
     * 물방울 선물 (유저 → 유저)
     */
    @Transactional
    public void giftDrops(User sender, User receiver, int amount) {
        if (amount <= 0) {
            throw new RuntimeException("선물할 물방울은 1 이상이어야 합니다.");
        }

        // 교착 방지: 두 사용자 행을 id 오름차순으로 잠근다
        userRepository.lockRowById(Math.min(sender.getId(), receiver.getId()));
        userRepository.lockRowById(Math.max(sender.getId(), receiver.getId()));

        // 잔액 확인은 오래된 엔티티가 아니라 원자적 조건부 차감으로 한다
        recordSpend(sender, amount, DropReasonType.GIFT_SENT,
                receiver.getNickname() + "님에게 선물", "물방울이 부족합니다.");
        recordTransaction(receiver, amount, DropReasonType.GIFT_RECEIVED,
                sender.getNickname() + "님이 선물", null);

        activityLogService.logDropGift(sender.getId(), sender.getNickname(), receiver.getId(), receiver.getNickname(), amount);

        notificationService.createNotification(receiver, NotificationType.DROP_AWARD,
                "물방울 선물 도착!",
                sender.getNickname() + "님이 💧" + amount + " 물방울을 선물했어요!",
                null);
    }

    /**
     * 물방울 거래 기록 + 잔고 갱신 (무조건 적용). 지급(양수) 전용 — 음수는 recordSpend/recordClampedRevoke 로 하한 0 을 지킨다(users CHECK total_drops >= 0).
     * 잔고는 SQL 원자 증감(addDrops)으로만 바꾼다. 엔티티 setter + save 는 동시 요청의 갱신을 덮어쓰므로 쓰지 않는다.
     */
    private void recordTransaction(User user, int amount, DropReasonType reasonType,
                                   String detail, Long postId) {
        saveLedger(user, amount, reasonType, detail, postId);
        userRepository.addDrops(user.getId(), amount, amount > 0 ? amount : 0);
        syncBalance(user);
    }

    /**
     * 잔액이 충분할 때만 차감 + 거래 기록. 부족하면 insufficientMessage 로 400.
     * 차감은 조건부 UPDATE(원자적)이므로 동시 요청이 이중 차감/음수 잔액을 만들 수 없다.
     */
    private void recordSpend(User user, int amount, DropReasonType reasonType,
                             String detail, String insufficientMessage) {
        if (userRepository.deductDrops(user.getId(), amount) == 0) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, insufficientMessage);
        }
        saveLedger(user, -amount, reasonType, detail, null);
        syncBalance(user);
    }

    /**
     * 회수(양수 amount)를 잔액 0 까지만 적용하고, 원장에는 실제로 회수한 만큼만 기록한다 (SUM(원장) == 잔고 유지).
     * 사용자 행을 잠근 뒤 잔액을 읽으므로 그 사이 다른 요청이 잔액을 바꿀 수 없다. earned_drops 는 건드리지 않는다.
     * @return 실제 회수량 (잔액 0 이면 0, 원장 행도 만들지 않는다)
     */
    private int recordClampedRevoke(User user, int amount, DropReasonType reasonType,
                                    String detail, Long postId) {
        userRepository.lockRowById(user.getId());
        Integer balance = userRepository.findTotalDrops(user.getId());
        int taken = Math.min(amount, Math.max(balance == null ? 0 : balance, 0));
        if (taken <= 0) {
            return 0;
        }
        userRepository.deductDrops(user.getId(), taken);
        saveLedger(user, -taken, reasonType, detail, postId);
        syncBalance(user);
        return taken;
    }

    private void saveLedger(User user, int amount, DropReasonType reasonType,
                            String detail, Long postId) {
        DropTransaction tx = new DropTransaction();
        tx.setUser(user);
        tx.setAmount(amount);
        tx.setReasonType(reasonType);
        tx.setReasonDetail(detail);
        tx.setRelatedPostId(postId);
        dropTransactionRepository.save(tx);
    }

    /**
     * 호출자가 들고 있는 User 객체의 잔고 필드를 DB 값으로 맞춘다 (컨트롤러가 sender.getTotalDrops() 를 응답에 쓴다).
     * 값은 방금 실행한 UPDATE 가 잡은 행 잠금 아래서 읽은 최신값이므로, 이 엔티티가 영속 상태라 flush 되더라도
     * DB 값과 같은 값을 쓸 뿐이라 안전하다(트랜잭션 종료까지 다른 요청이 이 행을 바꿀 수 없음).
     */
    private void syncBalance(User user) {
        Integer total = userRepository.findTotalDrops(user.getId());
        Integer earned = userRepository.findEarnedDrops(user.getId());
        if (total != null) user.setTotalDrops(total);
        if (earned != null) user.setEarnedDrops(earned);
    }

    /**
     * 난이도 가중치 적용 (반올림하여 정수)
     */
    private int applyMultiplier(int baseDrops, BigDecimal multiplier) {
        return new BigDecimal(baseDrops)
                .multiply(multiplier)
                .setScale(0, RoundingMode.HALF_UP)
                .intValue();
    }

    @Transactional
    public void awardAttendance(User user) {
        recordTransaction(user, 10, DropReasonType.ATTENDANCE, "출석 보상", null);
    }

    /**
     * 퀘스트 이벤트(사진 빙고 등) 보상 지급
     */
    @Transactional
    public void awardEventReward(User user, int amount, String memo) {
        if (amount <= 0) return;
        recordTransaction(user, amount, DropReasonType.EVENT_REWARD, memo, null);
    }

    @Transactional
    public void deductForGacha(User user, int amount, String prizeName, Long drawId, boolean isWinner) {
        String result = isWinner ? "당첨" : "꽝";
        // 조건부 원자 차감 — 동시 뽑기 이중 차감 방지. 부족하면 400 (호출 트랜잭션 전체 롤백)
        recordSpend(user, amount, DropReasonType.GACHA_BET,
                "뽑기[" + prizeName + "] " + result + "|drawId=" + drawId,
                "물방울이 부족합니다 (" + amount + " 필요)");
    }

    /**
     * 시간의 방 물방울 차감 (동시성 보장).
     * 조건: 잔액이 충분해야 함. 부족시 RuntimeException.
     * 차감과 거래기록을 한 트랜잭션에서 처리.
     */
    /**
     * 시간의 방 물방울 차감. 원자적 조건부 UPDATE 로 이중 차감·음수 잔액을 막는다.
     * @return 차감 후 잔액, 잔액 부족이면 -1
     */
    @Transactional
    public int deductForTimeRoom(Long userId, int amount, String memo) {
        if (amount <= 0) {
            throw new IllegalArgumentException("차감 금액은 1 이상이어야 합니다.");
        }
        if (userRepository.deductDrops(userId, amount) == 0) {
            return -1;
        }
        DropTransaction tx = new DropTransaction();
        tx.setUser(userRepository.getReferenceById(userId));
        tx.setAmount(-amount);
        tx.setReasonType(DropReasonType.TIME_ROOM_SPEND);
        tx.setReasonDetail(memo);
        dropTransactionRepository.save(tx);
        return userRepository.findTotalDrops(userId);
    }
}
