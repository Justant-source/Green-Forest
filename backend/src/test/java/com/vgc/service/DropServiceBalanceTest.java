package com.vgc.service;

import com.vgc.entity.DropReasonType;
import com.vgc.entity.DropTransaction;
import com.vgc.entity.User;
import com.vgc.repository.*;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.web.server.ResponseStatusException;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

/**
 * DropService 잔고 갱신 테스트 (Mockito + 메모리 가짜 저장소, DB 불필요).
 * 원자적 증감, 조건부 차감의 과소비 거부, 원장 합 == 잔고 불변식을 확인한다.
 */
class DropServiceBalanceTest {

    private UserRepository userRepository;
    private DropTransactionRepository txRepository;
    private DropService service;

    private final Map<Long, int[]> db = new HashMap<>();      // id -> {total, earned}
    private final List<DropTransaction> ledger = new ArrayList<>();

    @BeforeEach
    void setUp() {
        userRepository = mock(UserRepository.class);
        txRepository = mock(DropTransactionRepository.class);
        service = new DropService(txRepository, mock(QuestCompletionLogRepository.class),
                mock(PostTagRepository.class), userRepository, mock(NotificationService.class),
                mock(PlantGrowthService.class), mock(ActivityLogService.class));

        when(userRepository.addDrops(anyLong(), anyInt(), anyInt())).thenAnswer(i -> {
            int[] row = db.get(i.<Long>getArgument(0));
            row[0] += i.<Integer>getArgument(1);
            row[1] += i.<Integer>getArgument(2);
            return 1;
        });
        when(userRepository.deductDrops(anyLong(), anyInt())).thenAnswer(i -> {
            int[] row = db.get(i.<Long>getArgument(0));
            int n = i.getArgument(1);
            if (row[0] < n) return 0;
            row[0] -= n;
            return 1;
        });
        when(userRepository.findTotalDrops(anyLong())).thenAnswer(i -> db.get(i.<Long>getArgument(0))[0]);
        when(userRepository.findEarnedDrops(anyLong())).thenAnswer(i -> db.get(i.<Long>getArgument(0))[1]);
        when(txRepository.save(any(DropTransaction.class))).thenAnswer(i -> {
            DropTransaction t = i.getArgument(0);
            ledger.add(t);
            return t;
        });
    }

    private User user(long id, int total) {
        User u = new User();
        u.setId(id);
        u.setNickname("u" + id);
        u.setTotalDrops(total);
        db.put(id, new int[]{total, total});
        // 시드 잔액도 원장에 반영해 불변식(합 == 잔고)이 성립하게 한다
        DropTransaction seed = new DropTransaction();
        seed.setUser(u);
        seed.setAmount(total);
        seed.setReasonType(DropReasonType.GM_AWARD);
        ledger.add(seed);
        return u;
    }

    private int ledgerSum(long userId) {
        return ledger.stream().filter(t -> t.getUser().getId() == userId).mapToInt(DropTransaction::getAmount).sum();
    }

    @Test
    void atomicAdd_usesSqlIncrementAndSyncsEntity() {
        User u = user(1, 100);
        service.awardAttendance(u);

        verify(userRepository).addDrops(1L, 10, 10);
        verify(userRepository, never()).save(any());   // 엔티티 save 로 잔고를 덮어쓰지 않는다
        assertEquals(110, db.get(1L)[0]);
        assertEquals(110, u.getTotalDrops());           // 호출자 엔티티도 최신값
        assertEquals(ledgerSum(1), db.get(1L)[0]);
    }

    @Test
    void gmDeduct_doesNotIncreaseEarned() {
        User admin = new User();
        admin.setRole("ADMIN");
        User u = user(1, 100);
        service.gmManualAward(admin, u, -30, "회수");

        verify(userRepository).deductDrops(1L, 30);     // 조건부 원자 차감
        verify(userRepository, never()).addDrops(anyLong(), anyInt(), anyInt());
        assertEquals(70, db.get(1L)[0]);
        assertEquals(100, db.get(1L)[1]);
        assertEquals(ledgerSum(1), db.get(1L)[0]);
    }

    @Test
    void gmDeduct_overBalance_rejectedWith400_noLedgerRow_noChange() {
        User admin = new User();
        admin.setRole("ADMIN");
        User u = user(1, 20);
        int before = ledger.size();
        ResponseStatusException e = assertThrows(ResponseStatusException.class,
                () -> service.gmManualAward(admin, u, -21, "과다 차감"));
        assertEquals(400, e.getStatusCode().value());
        assertTrue(e.getReason().contains("차감할 수 없어요"));
        assertEquals(before, ledger.size());
        assertEquals(20, db.get(1L)[0]);
    }

    @Test
    void gmDeduct_exactBalance_leavesZero() {
        User admin = new User();
        admin.setRole("ADMIN");
        User u = user(1, 20);
        service.gmManualAward(admin, u, -20, "전액 차감");
        assertEquals(0, db.get(1L)[0]);
        assertEquals(ledgerSum(1), 0);
        assertEquals(DropReasonType.GM_DEDUCT, ledger.get(ledger.size() - 1).getReasonType());
    }

    @Test
    void revokeTagBonus_clampsAtZero_andLedgerRecordsActualAmount() {
        User u = user(1, 50);
        com.vgc.entity.Post post = new com.vgc.entity.Post();
        post.setId(5L);
        DropTransaction bonus = new DropTransaction();
        bonus.setUser(u);
        bonus.setAmount(80);   // 태그 보너스 80 중 일부는 이미 써서 잔액 50 뿐
        bonus.setReasonType(DropReasonType.TAG_BONUS);
        when(txRepository.findByUserIdAndReasonTypeAndRelatedPostId(1L, DropReasonType.TAG_BONUS, 5L))
                .thenReturn(List.of(bonus));

        service.revokeTagBonus(u, post);

        verify(userRepository).deductDrops(1L, 50);
        assertEquals(0, db.get(1L)[0]);
        assertEquals(-50, ledger.get(ledger.size() - 1).getAmount());
        assertEquals(ledgerSum(1), db.get(1L)[0]);
    }

    @Test
    void revokeTagBonus_zeroBalance_writesNoLedgerRow() {
        User u = user(1, 0);
        com.vgc.entity.Post post = new com.vgc.entity.Post();
        post.setId(5L);
        DropTransaction bonus = new DropTransaction();
        bonus.setUser(u);
        bonus.setAmount(30);
        when(txRepository.findByUserIdAndReasonTypeAndRelatedPostId(1L, DropReasonType.TAG_BONUS, 5L))
                .thenReturn(List.of(bonus));
        int before = ledger.size();

        service.revokeTagBonus(u, post);

        assertEquals(before, ledger.size());
        assertEquals(0, db.get(1L)[0]);
    }

    @Test
    void gacha_refusesOverdraft_noLedgerRow() {
        User u = user(1, 20);
        int before = ledger.size();
        ResponseStatusException e = assertThrows(ResponseStatusException.class,
                () -> service.deductForGacha(u, 30, "상품", 7L, false));
        assertEquals(400, e.getStatusCode().value());
        assertTrue(e.getReason().contains("물방울이 부족합니다"));
        assertEquals(before, ledger.size());
        assertEquals(20, db.get(1L)[0]);
    }

    @Test
    void gacha_secondDrawFailsWhenOnlyOneAffordable() {
        User u = user(1, 30);
        service.deductForGacha(u, 30, "상품", 1L, false);
        assertThrows(ResponseStatusException.class, () -> service.deductForGacha(u, 30, "상품", 2L, false));
        assertEquals(0, db.get(1L)[0]);
        assertEquals(ledgerSum(1), db.get(1L)[0]);
    }

    @Test
    void gift_refusesOverdraft_andLocksInAscendingIdOrder() {
        User sender = user(9, 10);
        User receiver = user(3, 0);
        assertThrows(ResponseStatusException.class, () -> service.giftDrops(sender, receiver, 50));
        assertEquals(10, db.get(9L)[0]);
        assertEquals(0, db.get(3L)[0]);

        service.giftDrops(sender, receiver, 10);
        var order = inOrder(userRepository);
        order.verify(userRepository).lockRowById(3L);
        order.verify(userRepository).lockRowById(9L);
        assertEquals(0, db.get(9L)[0]);
        assertEquals(10, db.get(3L)[0]);
        assertEquals(0, sender.getTotalDrops());
        assertEquals(ledgerSum(9), db.get(9L)[0]);
        assertEquals(ledgerSum(3), db.get(3L)[0]);
    }

    @Test
    void likeBonus_skippedWhenLockedReadFindsExisting() {
        User u = user(1, 0);
        com.vgc.entity.Post post = new com.vgc.entity.Post();
        post.setId(5L);
        when(txRepository.lockIdsByUserAndReasonAndPost(1L, "LIKE_BONUS", 5L)).thenReturn(List.of(99L));

        service.awardDropsForLike(u, post);

        verify(userRepository).lockRowById(1L);
        verify(userRepository, never()).addDrops(anyLong(), anyInt(), anyInt());
    }

    @Test
    void timeRoomDeduct_returnsMinusOneOnInsufficient() {
        user(1, 5);
        when(userRepository.getReferenceById(1L)).thenReturn(new User());
        assertEquals(-1, service.deductForTimeRoom(1L, 10, "x"));
        assertEquals(5, db.get(1L)[0]);
    }
}
