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
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDateTime;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

/**
 * TimeRoomWishService 단위 테스트.
 * 메시지 길이 검증, 읽음 확인 기능 테스트.
 *
 * Note: 데이터베이스 필요 - dev 동시 요청 스크립트로 검증
 */
@org.junit.jupiter.api.Disabled("DB 필요: dev 환경에서 실제 호출로 검증")
@SpringBootTest
@Transactional
public class TimeRoomWishServiceTest {

    @Autowired
    private TimeRoomWishService wishService;

    @Autowired
    private UserRepository userRepository;

    @Autowired
    private EventRepository eventRepository;

    @Autowired
    private TimeRoomEntryRepository entryRepository;

    @Autowired
    private TimeRoomWishRepository wishRepository;

    private Event event;
    private User fromUser;
    private User toUser;

    @BeforeEach
    public void setUp() {
        // 이벤트 생성
        event = new Event();
        event.setTitle("Test Event");
        event.setType(EventType.TIME_ROOM);
        event.setStatus(EventStatus.ACTIVE);
        event.setStartAt(LocalDateTime.now(java.time.ZoneOffset.UTC).minusMinutes(1)); // 서비스가 KST 기준으로 시작/종료를 검사한다
        event.setEndAt(LocalDateTime.now(java.time.ZoneOffset.UTC).plusHours(1));
        event.setCreatedBy(userRepository.findAll().get(0));
        event.setCreatedAt(LocalDateTime.now());
        event.setUpdatedAt(LocalDateTime.now());
        event = eventRepository.save(event);

        // 사용자 생성
        fromUser = new User();
        fromUser.setEmail("sender@test.com");
        fromUser.setPassword("password");
        fromUser.setNickname("sender");
        fromUser.setName("송신자");
        fromUser = userRepository.save(fromUser);

        toUser = new User();
        toUser.setEmail("recipient@test.com");
        toUser.setPassword("password");
        toUser.setNickname("recipient");
        toUser.setName("수신자");
        toUser = userRepository.save(toUser);

        // 이벤트에 입장
        TimeRoomEntry senderEntry = new TimeRoomEntry(event.getId(), fromUser, LocalDateTime.now());
        entryRepository.save(senderEntry);

        TimeRoomEntry recipientEntry = new TimeRoomEntry(event.getId(), toUser, LocalDateTime.now());
        entryRepository.save(recipientEntry);
    }

    /**
     * 테스트: 메시지 길이 1자 최소 (기존 10자 제한 제거)
     */
    @Test
    public void testMessageMinimumLength() {
        // 1자 메시지는 성공
        TimeRoomWish wish = wishService.sendWish(
                event.getId(),
                fromUser.getId(),
                toUser.getId(),
                "a"
        );
        assertNotNull(wish);
        assertEquals("a", wish.getMessage());
    }

    /**
     * 테스트: 공백만 있는 경우 (trim 후 0자) - 실패
     */
    @Test
    public void testMessageBlankSpace() {
        assertThrows(IllegalArgumentException.class, () ->
                wishService.sendWish(
                        event.getId(),
                        fromUser.getId(),
                        toUser.getId(),
                        "   "
                )
        );
    }

    /**
     * 테스트: 메시지 길이 100자 최대
     */
    @Test
    public void testMessageMaximumLength() {
        User toUser2 = new User();
        toUser2.setEmail("recipient2@test.com");
        toUser2.setPassword("password");
        toUser2.setNickname("recipient2");
        toUser2.setName("수신자2");
        toUser2 = userRepository.save(toUser2);

        TimeRoomEntry entry2 = new TimeRoomEntry(event.getId(), toUser2, LocalDateTime.now());
        entryRepository.save(entry2);

        // 100자 메시지 성공
        String message100 = "a".repeat(100);
        TimeRoomWish wish = wishService.sendWish(
                event.getId(),
                fromUser.getId(),
                toUser2.getId(),
                message100
        );
        assertNotNull(wish);
        assertEquals(100, wish.getMessage().length());
    }

    /**
     * 테스트: 메시지 길이 101자 초과 - 실패
     */
    @Test
    public void testMessageTooLong() {
        String message101 = "a".repeat(101);
        assertThrows(IllegalArgumentException.class, () ->
                wishService.sendWish(
                        event.getId(),
                        fromUser.getId(),
                        toUser.getId(),
                        message101
                )
        );
    }

    /**
     * 테스트: 덕담 읽음 처리 (개별)
     */
    @Test
    public void testMarkAsRead() {
        TimeRoomWish wish = wishService.sendWish(
                event.getId(),
                fromUser.getId(),
                toUser.getId(),
                "테스트 덕담"
        );

        // 초기에는 readAt이 null
        assertNull(wish.getReadAt());

        // 받는 사람이 읽음 처리
        TimeRoomWish markedWish = wishService.markAsRead(event.getId(), wish.getId(), toUser.getId());
        assertNotNull(markedWish.getReadAt());

        // 멱등성: 다시 읽음 처리해도 같은 시간 (또는 같은 상태)
        TimeRoomWish markedAgain = wishService.markAsRead(event.getId(), wish.getId(), toUser.getId());
        assertEquals(markedWish.getReadAt(), markedAgain.getReadAt());
    }

    /**
     * 테스트: 덕담 읽음 처리 - 다른 사용자는 403
     */
    @Test
    public void testMarkAsReadUnauthorized() {
        TimeRoomWish wish = wishService.sendWish(
                event.getId(),
                fromUser.getId(),
                toUser.getId(),
                "테스트 덕담"
        );

        // 보낸 사람이 읽음 처리 시도 - 실패
        assertThrows(IllegalArgumentException.class, () ->
                wishService.markAsRead(event.getId(), wish.getId(), fromUser.getId())
        );
    }

    /**
     * 테스트: 모든 덕담 읽음 처리
     */
    @Test
    public void testMarkAllAsRead() {
        // 3명의 추가 사용자 생성
        for (int i = 0; i < 3; i++) {
            User target = new User();
            target.setEmail("target" + i + "@test.com");
            target.setPassword("password");
            target.setNickname("target" + i);
            target.setName("타겟" + i);
            target = userRepository.save(target);

            TimeRoomEntry entry = new TimeRoomEntry(event.getId(), target, LocalDateTime.now());
            entryRepository.save(entry);

            // toUser -> target에게 덕담
            wishService.sendWish(event.getId(), toUser.getId(), target.getId(), "덕담" + i);
        }

        // toUser가 받은 읽지 않은 덕담 3개
        long unreadBefore = wishService.getUnreadCount(event.getId(), toUser.getId());
        assertEquals(3, unreadBefore);

        // 모두 읽음 처리
        long updated = wishService.markAllAsRead(event.getId(), toUser.getId());
        assertEquals(3, updated);

        // 읽지 않은 덕담 0개
        long unreadAfter = wishService.getUnreadCount(event.getId(), toUser.getId());
        assertEquals(0, unreadAfter);
    }

    /**
     * 테스트: 읽지 않은 덕담 개수
     */
    @Test
    public void testGetUnreadCount() {
        // 초기: 0개
        long initialCount = wishService.getUnreadCount(event.getId(), toUser.getId());
        assertEquals(0, initialCount);

        // 덕담 1개 보내기
        TimeRoomWish wish1 = wishService.sendWish(
                event.getId(),
                fromUser.getId(),
                toUser.getId(),
                "첫 번째 덕담"
        );

        // 1개
        long count1 = wishService.getUnreadCount(event.getId(), toUser.getId());
        assertEquals(1, count1);

        // 첫 번째 덕담 읽음
        wishService.markAsRead(event.getId(), wish1.getId(), toUser.getId());

        // 0개
        long count2 = wishService.getUnreadCount(event.getId(), toUser.getId());
        assertEquals(0, count2);
    }

    /**
     * 테스트: 받은 덕담 조회 - 이벤트 상태와 무관하게 조회 가능
     */
    @Test
    public void testGetReceivedWishesAnyStatus() {
        TimeRoomWish wish = wishService.sendWish(
                event.getId(),
                fromUser.getId(),
                toUser.getId(),
                "테스트 덕담"
        );

        // ACTIVE 상태에서 조회 가능
        List<TimeRoomWish> wishes1 = wishService.getReceivedWishes(event.getId(), toUser.getId());
        assertEquals(1, wishes1.size());

        // 이벤트 상태를 ENDED로 변경
        event.setStatus(EventStatus.ENDED);
        eventRepository.save(event);

        // ENDED 상태에서도 조회 가능
        List<TimeRoomWish> wishes2 = wishService.getReceivedWishes(event.getId(), toUser.getId());
        assertEquals(1, wishes2.size());
    }
}
