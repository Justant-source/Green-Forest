package com.vgc.service.timeroom;

import com.vgc.entity.User;
import com.vgc.entity.event.Event;
import com.vgc.entity.event.EventStatus;
import com.vgc.entity.event.EventType;
import com.vgc.entity.timeroom.TimeRoomEntry;
import com.vgc.entity.timeroom.TimeRoomWish;
import com.vgc.repository.UserRepository;
import com.vgc.repository.event.EventRepository;
import com.vgc.repository.timeroom.TimeRoomEntryRepository;
import com.vgc.repository.timeroom.TimeRoomWishRepository;
import com.vgc.entity.timeroom.WishAiStatus;
import com.vgc.service.timeroom.wishai.WishAiScoring;
import com.vgc.service.timeroom.wishai.WishCreatedEvent;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Optional;

@Service
public class TimeRoomWishService {
    private static final int MAX_TARGETS = 5;

    private final TimeRoomWishRepository wishRepository;
    private final TimeRoomEntryRepository entryRepository;
    private final EventRepository eventRepository;
    private final UserRepository userRepository;
    private final TimeRoomScoreService scoreService;
    private final ApplicationEventPublisher eventPublisher;

    public TimeRoomWishService(
            TimeRoomWishRepository wishRepository,
            TimeRoomEntryRepository entryRepository,
            EventRepository eventRepository,
            UserRepository userRepository,
            TimeRoomScoreService scoreService,
            ApplicationEventPublisher eventPublisher) {
        this.wishRepository = wishRepository;
        this.entryRepository = entryRepository;
        this.eventRepository = eventRepository;
        this.userRepository = userRepository;
        this.scoreService = scoreService;
        this.eventPublisher = eventPublisher;
    }

    /**
     * 덕담을 보낸다. 중복 요청 시 "already sent"로 멱등 처리.
     * 5명 한도를 초과하려면 DataIntegrityViolationException으로 실패.
     * 동시 요청 시 from_user 행 락으로 직렬화.
     */
    @Transactional(isolation = org.springframework.transaction.annotation.Isolation.READ_COMMITTED)
    public TimeRoomWish sendWish(Long eventId, Long fromUserId, Long toUserId, String message) {
        // 0. 사용자 행 잠금을 첫 문장으로(직렬화). 이후 읽기는 락 획득 뒤 커밋된 데이터를 본다.
        userRepository.lockRowById(fromUserId)
                .orElseThrow(() -> new IllegalArgumentException("From user not found"));

        // 1. 이벤트 검증
        Event event = eventRepository.findById(eventId)
                .orElseThrow(() -> new IllegalArgumentException("Event not found"));

        if (event.getType() != EventType.TIME_ROOM) {
            throw new IllegalArgumentException("Event is not TIME_ROOM type");
        }
        if (event.getStatus() != EventStatus.ACTIVE) {
            throw new IllegalArgumentException("Event is not ACTIVE");
        }

        // 1.5. from_user 로드 (락은 0단계에서 확보)
        User fromUser = userRepository.findById(fromUserId)
                .orElseThrow(() -> new IllegalArgumentException("From user not found"));

        // 1.6. GOOD_WORDS 퀘스트 오픈 검증 (어드민은 제외)
        checkGoodWordsOpen(event, fromUser);

        // 3. 기본 사용자 정보 조회
        User toUser = userRepository.findById(toUserId)
                .orElseThrow(() -> new IllegalArgumentException("To user not found"));

        if (fromUserId.equals(toUserId)) {
            throw new IllegalArgumentException("Cannot send wish to self");
        }

        TimeRoomEntry fromEntry = entryRepository.findByEventIdAndUserId(eventId, fromUserId)
                .orElseThrow(() -> new IllegalArgumentException("From user has not entered event"));
        TimeRoomEntry toEntry = entryRepository.findByEventIdAndUserId(eventId, toUserId)
                .orElseThrow(() -> new IllegalArgumentException("To user has not entered event"));

        // 4. 메시지 검증 (공백 제외 1-200자, 공백 trim 후)
        String trimmedMessage = message == null ? "" : message.trim();
        if (trimmedMessage.length() < 1 || trimmedMessage.length() > 200) {
            throw new IllegalArgumentException("Message must be 1-200 characters after trimming");
        }

        // 5. 이미 보낸 덕담 확인 (중복 체크)
        Optional<TimeRoomWish> existing = wishRepository.findByEventIdAndFromUserIdAndToUserId(eventId, fromUserId, toUserId);
        if (existing.isPresent()) {
            // 멱등 처리: 이미 보낸 것 반환
            return existing.get();
        }

        // 6. 5명 한도 체크 (from_user 락 내에서 수행)
        long currentCount = wishRepository.countByEventIdAndFromUserId(eventId, fromUserId);

        if (currentCount >= MAX_TARGETS) {
            throw new IllegalArgumentException("Cannot send wishes to more than " + MAX_TARGETS + " people");
        }

        // 7. 덕담 저장 및 점수 반영 (from_user 락 내에서 보호)
        LocalDateTime now = LocalDateTime.now(java.time.ZoneId.of("Asia/Seoul"));
        TimeRoomWish wish = new TimeRoomWish(eventId, fromUser, toUser, trimmedMessage, now);
        wish.setAiStatus(WishAiStatus.PENDING);

        try {
            wish = wishRepository.save(wish);

            // 점수 재계산: 보낸 덕담 전체의 points 합 (AI 가산은 채점 전이라 기본 150씩, 최대 1000). 덮어쓰기.
            List<TimeRoomWish> mine = wishRepository.findByEventIdAndFromUserIdOrderByCreatedAtAsc(eventId, fromUserId);
            int score = WishAiScoring.questScore(mine);
            scoreService.setScore(eventId, fromUser, "GOOD_WORDS", score, now);

            // 커밋 후 AI 채점 큐 등록 (WishAiGradingService 리스너)
            eventPublisher.publishEvent(new WishCreatedEvent(wish.getId()));

            return wish;
        } catch (DataIntegrityViolationException e) {
            // 동시 요청으로 unique constraint 위반 시 멱등 처리
            // 여기서 count를 다시 확인하고 이미 5명 이상이면 에러 반환
            long finalCount = wishRepository.countByEventIdAndFromUserId(eventId, fromUserId);
            if (finalCount >= MAX_TARGETS) {
                throw new IllegalArgumentException("Cannot send wishes to more than " + MAX_TARGETS + " people");
            }

            existing = wishRepository.findByEventIdAndFromUserIdAndToUserId(eventId, fromUserId, toUserId);
            if (existing.isPresent()) {
                return existing.get();
            }
            throw e;
        }
    }

    /**
     * 내가 보낸 덕담 목록을 반환한다.
     */
    @Transactional(readOnly = true)
    public List<TimeRoomWish> getMyWishes(Long eventId, Long fromUserId) {
        return wishRepository.findByEventIdAndFromUserId(eventId, fromUserId);
    }

    /**
     * 내가 받은 덕담 목록을 반환한다.
     * 이벤트 상태와 무관하게(진행 중에도) 조회 가능.
     * createdAt 내림차순 정렬.
     */
    @Transactional(readOnly = true)
    public List<TimeRoomWish> getReceivedWishes(Long eventId, Long toUserId) {
        Event event = eventRepository.findById(eventId)
                .orElseThrow(() -> new IllegalArgumentException("Event not found"));

        return wishRepository.findByEventIdAndToUserId(eventId, toUserId);
    }

    /**
     * 내가 더 이상 보낼 수 없는 사람인지 확인 (이미 보냈는지).
     */
    @Transactional(readOnly = true)
    public boolean hasAlreadySent(Long eventId, Long fromUserId, Long toUserId) {
        return wishRepository.findByEventIdAndFromUserIdAndToUserId(eventId, fromUserId, toUserId).isPresent();
    }

    /**
     * 내가 보낸 덕담 수를 반환한다.
     */
    @Transactional(readOnly = true)
    public long getWishCount(Long eventId, Long fromUserId) {
        return wishRepository.countByEventIdAndFromUserId(eventId, fromUserId);
    }

    /**
     * 개별 덕담을 읽음 처리한다.
     * 받는 사람 본인만 가능.
     * 멱등: 이미 읽었으면 그대로.
     */
    @Transactional
    public TimeRoomWish markAsRead(Long eventId, Long wishId, Long toUserId) {
        TimeRoomWish wish = wishRepository.findById(wishId)
                .orElseThrow(() -> new IllegalArgumentException("Wish not found"));

        // 받는 사람 검증
        if (!wish.getToUser().getId().equals(toUserId)) {
            throw new IllegalArgumentException("Only recipient can mark as read");
        }

        // 이벤트 검증
        if (!wish.getEventId().equals(eventId)) {
            throw new IllegalArgumentException("Event mismatch");
        }

        // 이미 읽었으면 그대로 반환 (멱등)
        if (wish.getReadAt() != null) {
            return wish;
        }

        // 읽음 처리
        LocalDateTime now = LocalDateTime.now(java.time.ZoneId.of("Asia/Seoul"));
        wish.setReadAt(now);
        return wishRepository.save(wish);
    }

    /**
     * 받은 덕담을 모두 읽음 처리한다.
     * 반환: 업데이트된 개수.
     */
    @Transactional
    public long markAllAsRead(Long eventId, Long toUserId) {
        Event event = eventRepository.findById(eventId)
                .orElseThrow(() -> new IllegalArgumentException("Event not found"));

        List<TimeRoomWish> unreadWishes = wishRepository.findUnreadByEventIdAndToUserId(eventId, toUserId);

        LocalDateTime now = LocalDateTime.now(java.time.ZoneId.of("Asia/Seoul"));
        for (TimeRoomWish wish : unreadWishes) {
            wish.setReadAt(now);
        }

        wishRepository.saveAll(unreadWishes);
        return unreadWishes.size();
    }

    /**
     * 읽지 않은 덕담 개수를 반환한다.
     */
    @Transactional(readOnly = true)
    public long getUnreadCount(Long eventId, Long toUserId) {
        return wishRepository.countUnreadByEventIdAndToUserId(eventId, toUserId);
    }

    /**
     * GOOD_WORDS 퀘스트가 열려있는지 확인. 어드민은 항상 통과.
     */
    private void checkGoodWordsOpen(Event event, User user) {
        if ("ADMIN".equals(user.getRole())) {
            return;
        }
        Integer openHour = TimeRoomPolicy.QUEST_OPEN_HOURS.get("GOOD_WORDS");
        if (openHour == null) {
            return; // 오픈 시간이 없으면 항상 열림
        }
        LocalDateTime now = LocalDateTime.now(java.time.ZoneId.of("Asia/Seoul"));
        LocalDateTime openAt = TimeRoomPolicy.questOpenAt(event.getEndAt(), "GOOD_WORDS");
        if (now.isBefore(openAt)) {
            throw new IllegalArgumentException(String.format("아직 열리지 않은 퀘스트예요. %02d시에 열려요.", openHour));
        }
    }
}
