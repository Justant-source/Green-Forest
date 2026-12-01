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
import org.springframework.boot.test.autoconfigure.orm.jpa.DataJpaTest;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.atomic.AtomicInteger;

import static org.junit.jupiter.api.Assertions.*;

/**
 * TimeRoomWishService 동시성 테스트.
 * 5명 한도 초과 시 정확히 5명만 기록되는지 검증.
 */
@org.junit.jupiter.api.Disabled("DB 필요: dev 동시 요청 스크립트로 검증")
@SpringBootTest
@Transactional
public class TimeRoomWishServiceConcurrencyTest {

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

    @Autowired
    private TimeRoomScoreService scoreService;

    private Event event;
    private User fromUser;
    private User[] toUsers;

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

        // 사용자 생성 (1명 송신자 + 6명 수신자)
        fromUser = new User();
        fromUser.setEmail("sender@test.com");
        fromUser.setPassword("password");
        fromUser.setNickname("sender");
        fromUser.setName("송신자");
        fromUser = userRepository.save(fromUser);

        toUsers = new User[6];
        for (int i = 0; i < 6; i++) {
            User user = new User();
            user.setEmail("recipient" + i + "@test.com");
            user.setPassword("password");
            user.setNickname("recipient" + i);
            user.setName("수신자" + i);
            toUsers[i] = userRepository.save(user);
        }

        // 모두 이벤트에 입장
        TimeRoomEntry senderEntry = new TimeRoomEntry(event.getId(), fromUser, LocalDateTime.now());
        entryRepository.save(senderEntry);

        for (int i = 0; i < 6; i++) {
            TimeRoomEntry entry = new TimeRoomEntry(event.getId(), toUsers[i], LocalDateTime.now());
            entryRepository.save(entry);
        }
    }

    /**
     * 테스트: 6명에게 동시 덕담 전송 시 정확히 5명만 성공해야 함.
     */
    @Test
    public void testConcurrentWishSendLimit() throws InterruptedException {
        int threadCount = 6;
        CountDownLatch startLatch = new CountDownLatch(1);
        CountDownLatch endLatch = new CountDownLatch(threadCount);
        AtomicInteger successCount = new AtomicInteger(0);
        AtomicInteger failureCount = new AtomicInteger(0);
        List<Exception> exceptions = new ArrayList<>();

        // 6개의 스레드로 동시 전송 시작
        for (int i = 0; i < threadCount; i++) {
            final int targetIndex = i;
            new Thread(() -> {
                try {
                    startLatch.await(); // 모든 스레드 준비 대기
                    wishService.sendWish(
                            event.getId(),
                            fromUser.getId(),
                            toUsers[targetIndex].getId(),
                            "덕담 메시지입니다! 화이팅!!!! 화이팅!!!!"
                    );
                    successCount.incrementAndGet();
                } catch (IllegalArgumentException e) {
                    failureCount.incrementAndGet();
                    exceptions.add(e);
                } catch (Exception e) {
                    failureCount.incrementAndGet();
                    exceptions.add(e);
                } finally {
                    endLatch.countDown();
                }
            }).start();
        }

        // 모든 스레드 동시 시작
        startLatch.countDown();

        // 모든 스레드 완료 대기
        endLatch.await();

        // 검증
        long actualWishCount = wishRepository.countByEventIdAndFromUserId(event.getId(), fromUser.getId());

        // 최대 5명만 성공해야 함
        assertEquals(5, actualWishCount, "정확히 5명에게만 덕담이 전송되어야 함");

        // 성공 + 실패 = 6
        assertEquals(6, successCount.get() + failureCount.get(), "총 요청 수는 6개여야 함");

        // 최소 1개 이상 실패해야 함 (5명 초과)
        assertTrue(failureCount.get() > 0, "5명 초과 요청은 실패해야 함");

        System.out.println("성공: " + successCount.get() + ", 실패: " + failureCount.get());
        for (Exception e : exceptions) {
            System.out.println("예외: " + e.getMessage());
        }
    }

    /**
     * 테스트: 같은 사람에게 중복 전송은 멱등 처리되어야 함.
     */
    @Test
    public void testIdempotentDuplicateSend() {
        String message = "첫 번째 덕담 메시지";

        // 첫 번째 전송
        TimeRoomWish wish1 = wishService.sendWish(
                event.getId(),
                fromUser.getId(),
                toUsers[0].getId(),
                message
        );

        // 중복 전송
        TimeRoomWish wish2 = wishService.sendWish(
                event.getId(),
                fromUser.getId(),
                toUsers[0].getId(),
                "다른 메시지"
        );

        // 같은 ID여야 함 (멱등)
        assertEquals(wish1.getId(), wish2.getId(), "중복 요청은 같은 ID를 반환해야 함");

        // 데이터베이스에 1개만 저장되어야 함
        long wishCount = wishRepository.countByEventIdAndFromUserId(event.getId(), fromUser.getId());
        assertEquals(1, wishCount, "중복 요청은 1번만 저장되어야 함");
    }
}
