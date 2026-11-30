package com.vgc.service.timeroom.wishai;

import com.vgc.entity.User;
import com.vgc.entity.timeroom.TimeRoomWish;
import com.vgc.entity.timeroom.WishAiStatus;
import com.vgc.repository.UserRepository;
import com.vgc.repository.timeroom.TimeRoomWishRepository;
import com.vgc.service.timeroom.TimeRoomScoreService;
import jakarta.annotation.PreDestroy;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.data.domain.PageRequest;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.event.TransactionPhase;
import org.springframework.transaction.event.TransactionalEventListener;
import org.springframework.transaction.support.TransactionTemplate;

import java.time.LocalDateTime;
import java.time.ZoneId;
import java.util.List;
import java.util.concurrent.ArrayBlockingQueue;
import java.util.concurrent.ThreadPoolExecutor;
import java.util.concurrent.TimeUnit;
import java.util.function.Consumer;

/**
 * 시간의 방 덕담 AI 채점.
 * 흐름: 덕담 저장(PENDING) → 커밋 후 큐 등록 → 선점(GRADING) → 게이트웨이 호출(트랜잭션 밖) → DONE/FAILED 저장 + 점수 재계산.
 * 게이트웨이 호출 동안 DB 트랜잭션을 잡지 않는다. 짧은 트랜잭션(TransactionTemplate)만 사용.
 * 사용자 행 잠금(users) 을 덕담 행 갱신보다 먼저 잡는다 (TimeRoomWishService.sendWish 와 같은 순서).
 */
@Service
public class WishAiGradingService {
    private static final Logger log = LoggerFactory.getLogger(WishAiGradingService.class);
    private static final ZoneId SEOUL = ZoneId.of("Asia/Seoul");
    private static final String QUEST_KEY = "GOOD_WORDS";

    private final TimeRoomWishRepository wishRepository;
    private final UserRepository userRepository;
    private final TimeRoomScoreService scoreService;
    private final LlmGatewayClient gateway;
    private final WishAiPromptBuilder promptBuilder;
    private final TransactionTemplate tx;
    private final TransactionTemplate readTx;
    private final boolean enabled;
    private final String model;
    private final int maxAttempts;

    /** 전용 채점 풀: 스레드 2, 큐 200. 큐가 꽉 차면 버리고 스케줄러가 나중에 회수. */
    private final ThreadPoolExecutor executor = new ThreadPoolExecutor(
            2, 2, 60L, TimeUnit.SECONDS,
            new ArrayBlockingQueue<>(200),
            r -> {
                Thread t = new Thread(r, "wish-ai-grader");
                t.setDaemon(true);
                return t;
            },
            (r, ex) -> log.warn("wish-ai 채점 큐 가득참, 스케줄러가 회수 예정"));

    public WishAiGradingService(
            TimeRoomWishRepository wishRepository,
            UserRepository userRepository,
            TimeRoomScoreService scoreService,
            LlmGatewayClient gateway,
            WishAiPromptBuilder promptBuilder,
            PlatformTransactionManager txManager,
            @Value("${wish.ai.enabled:false}") boolean enabled,
            @Value("${wish.ai.model}") String model,
            @Value("${wish.ai.max-attempts:3}") int maxAttempts) {
        this.wishRepository = wishRepository;
        this.userRepository = userRepository;
        this.scoreService = scoreService;
        this.gateway = gateway;
        this.promptBuilder = promptBuilder;
        this.tx = new TransactionTemplate(txManager);
        this.readTx = new TransactionTemplate(txManager);
        this.readTx.setReadOnly(true);
        this.enabled = enabled;
        this.model = model;
        this.maxAttempts = maxAttempts;
    }

    public boolean isEnabled() {
        return enabled;
    }

    /** 덕담 커밋 후 채점 큐 등록. 덕담 저장 트랜잭션이 롤백되면 호출되지 않는다. */
    @TransactionalEventListener(phase = TransactionPhase.AFTER_COMMIT)
    public void onWishCreated(WishCreatedEvent event) {
        requestGrading(event.wishId());
    }

    /** 비동기 채점 예약. disabled 면 no-op. */
    public void requestGrading(Long wishId) {
        if (!enabled) {
            return;
        }
        executor.execute(() -> {
            try {
                gradeNow(wishId);
            } catch (RuntimeException e) {
                log.error("wish-ai 채점 예외: wishId={}, type={}", wishId, e.getClass().getSimpleName());
            }
        });
    }

    /**
     * 동기 채점 (테스트·비동기 작업 본체).
     * 선점 실패 시 아무것도 하지 않는다. 실패하면 FAILED (aiAttempts 유지).
     */
    public void gradeNow(Long wishId) {
        if (!enabled) {
            return;
        }
        Integer claimed = tx.execute(s -> wishRepository.claimForGrading(wishId, nowKst()));
        if (claimed == null || claimed != 1) {
            log.debug("wish-ai 선점 실패, 건너뜀: wishId={}", wishId);
            return;
        }

        try {
            String prompt = readTx.execute(s -> buildPrompt(wishId));
            String text = gateway.invoke(prompt, "wish-" + wishId);
            WishAiVerdict verdict = WishAiResponseParser.parse(text);
            int bonus = WishAiScoring.bonusOf(verdict);
            String detail = verdict.toJson(model, WishAiPromptBuilder.PROMPT_VERSION);
            LocalDateTime now = nowKst();
            updateAndRecompute(wishId, w -> {
                w.setAiStatus(WishAiStatus.DONE);
                w.setAiBonus(bonus);
                w.setAiDetail(detail);
                w.setAiGradedAt(now);
            });
            log.info("wish-ai 채점 완료: wishId={}, bonus={}", wishId, bonus);
        } catch (LlmGatewayException e) {
            log.warn("wish-ai 게이트웨이 실패: wishId={}, errorType={}, status={}",
                    wishId, e.getErrorType(), e.getHttpStatus());
            markFailed(wishId);
        } catch (RuntimeException e) {
            log.warn("wish-ai 채점 실패: wishId={}, type={}", wishId, e.getClass().getSimpleName());
            markFailed(wishId);
        }
    }

    /** 재채점: FAILED/DONE 등을 PENDING 으로 되돌리고 큐 등록. GRADING 중이면 무시. */
    public void regrade(Long wishId) {
        Owner owner = tx.execute(s -> {
            TimeRoomWish w = wishRepository.findById(wishId).orElse(null);
            if (w == null) {
                return null;
            }
            Long eventId = w.getEventId();
            Long fromUserId = w.getFromUser().getId();
            Long toUserId = w.getToUser().getId();
            lockUsersInIdOrder(fromUserId, toUserId);
            if (wishRepository.resetToPending(wishId) != 1) {
                return null;
            }
            return new Owner(eventId, fromUserId, toUserId);
        });
        if (owner == null) {
            log.info("wish-ai 재채점 대상 아님(없음 또는 채점 중): wishId={}", wishId);
            return;
        }
        // 상태 변경 후 점수 재계산은 새 트랜잭션에서 (1차 트랜잭션의 stale 엔티티 방지)
        tx.executeWithoutResult(s -> recomputePair(owner.eventId(), owner.fromUserId(), owner.toUserId()));
        requestGrading(wishId);
    }

    /** 이벤트 내 미채점(NULL/PENDING/FAILED) 덕담 전부 큐 등록. 개수 반환. */
    public int regradeOutstanding(Long eventId) {
        List<Long> ids = wishRepository.findOutstandingIdsByEventId(eventId);
        ids.forEach(this::requestGrading);
        return ids.size();
    }

    /**
     * 관리자 수동 가산 설정. null 이면 해제. 0~50 아니면 IllegalArgumentException.
     */
    public void setOverride(Long wishId, Integer bonus) {
        if (bonus != null && (bonus < 0 || bonus > WishAiScoring.MAX_BONUS)) {
            throw new IllegalArgumentException("override bonus must be 0-" + WishAiScoring.MAX_BONUS + " or null");
        }
        if (!updateAndRecompute(wishId, w -> w.setAiOverrideBonus(bonus))) {
            throw new IllegalArgumentException("Wish not found");
        }
    }

    /**
     * 사용자 한 명의 GOOD_WORDS 점수를 다시 계산해 덮어쓴다 (보낸 덕담 points 합 + 받은 덕담 가산, 상한 없음).
     * 사용자 행 잠금을 먼저 잡는다. 덕담 하나가 바뀌면 보낸 사람과 받는 사람 둘 다 다시 계산해야 하므로
     * 보통은 {@link #recomputePair} 를 쓴다.
     */
    @Transactional
    public void recomputeScore(Long eventId, Long userId) {
        userRepository.lockRowById(userId);
        User user = userRepository.findById(userId).orElse(null);
        if (user == null) {
            return;
        }
        List<TimeRoomWish> sent = wishRepository.findByEventIdAndFromUserIdOrderByCreatedAtAsc(eventId, userId);
        List<TimeRoomWish> received = wishRepository.findByEventIdAndToUserId(eventId, userId);
        int score = WishAiScoring.questScore(sent, received);
        scoreService.setScoreUncapped(eventId, user, QUEST_KEY, score, nowKst());
    }

    /** 보낸 사람·받는 사람 행을 id 오름차순으로 잠그고 두 사람 점수를 모두 다시 계산한다. */
    @Transactional
    public void recomputePair(Long eventId, Long fromUserId, Long toUserId) {
        lockUsersInIdOrder(fromUserId, toUserId);
        recomputeScore(eventId, fromUserId);
        if (toUserId != null && !toUserId.equals(fromUserId)) {
            recomputeScore(eventId, toUserId);
        }
    }

    /** 데드락 방지: 두 사용자 행을 id 오름차순으로 FOR UPDATE (TimeRoomWishService.sendWish 와 같은 순서). */
    private void lockUsersInIdOrder(Long a, Long b) {
        if (b == null || b.equals(a)) {
            userRepository.lockRowById(a);
            return;
        }
        userRepository.lockRowById(Math.min(a, b));
        userRepository.lockRowById(Math.max(a, b));
    }

    /** 스케줄러: 밀린 채점 대상 회수. enabled 일 때만. */
    @Scheduled(fixedDelay = 60000, initialDelay = 30000)
    public void sweepPending() {
        if (!enabled) {
            return;
        }
        LocalDateTime now = nowKst();
        List<Long> ids = wishRepository.findIdsToGrade(
                now.minusMinutes(2), now.minusMinutes(10), maxAttempts, PageRequest.of(0, 10));
        ids.forEach(this::requestGrading);
    }

    @PreDestroy
    public void shutdown() {
        executor.shutdown();
    }

    /** 읽기 트랜잭션: 덕담과 같은 보낸 사람의 앞선 덕담으로 프롬프트 생성. */
    private String buildPrompt(Long wishId) {
        TimeRoomWish target = wishRepository.findById(wishId)
                .orElseThrow(() -> new IllegalStateException("wish not found"));
        List<TimeRoomWish> previous = wishRepository
                .findByEventIdAndFromUserIdOrderByCreatedAtAsc(target.getEventId(), target.getFromUser().getId())
                .stream()
                .filter(w -> w.getId() < wishId)
                .toList();
        return promptBuilder.build(target, previous);
    }

    /**
     * 덕담 갱신 + 점수 재계산을 한 트랜잭션에서. 보낸·받는 사람 행 잠금(id 순) → 덕담 갱신 → 두 사람 재계산.
     * @return 덕담이 존재하면 true
     */
    private boolean updateAndRecompute(Long wishId, Consumer<TimeRoomWish> mutator) {
        Boolean found = tx.execute(s -> {
            TimeRoomWish w = wishRepository.findById(wishId).orElse(null);
            if (w == null) {
                return false;
            }
            Long eventId = w.getEventId();
            Long fromUserId = w.getFromUser().getId();
            Long toUserId = w.getToUser() == null ? null : w.getToUser().getId();
            lockUsersInIdOrder(fromUserId, toUserId);
            mutator.accept(w);
            wishRepository.save(w);
            recomputePair(eventId, fromUserId, toUserId);
            return true;
        });
        return Boolean.TRUE.equals(found);
    }

    private void markFailed(Long wishId) {
        try {
            updateAndRecompute(wishId, w -> w.setAiStatus(WishAiStatus.FAILED));
        } catch (RuntimeException e) {
            log.error("wish-ai FAILED 기록 실패: wishId={}, type={}", wishId, e.getClass().getSimpleName());
        }
    }

    private static LocalDateTime nowKst() {
        return LocalDateTime.now(SEOUL);
    }

    private record Owner(Long eventId, Long fromUserId, Long toUserId) {
    }
}
