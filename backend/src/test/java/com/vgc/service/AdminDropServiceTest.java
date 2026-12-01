package com.vgc.service;

import com.vgc.entity.DropReasonType;
import com.vgc.entity.DropTransaction;
import com.vgc.entity.User;
import com.vgc.repository.DropTransactionRepository;
import com.vgc.repository.UserRepository;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.web.server.ResponseStatusException;

import java.util.Optional;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

/**
 * AdminDropService 회수/조정의 잔액 하한 0 테스트 (Mockito + 메모리 잔고).
 * 잔액이 모자라면 잔액만큼만 회수하고, 원장에는 실제 적용량만 남겨 SUM(원장) == 잔고를 유지한다.
 */
class AdminDropServiceTest {

    private UserRepository userRepository;
    private DropTransactionRepository txRepository;
    private AdminDropService service;

    private int balance;   // users.total_drops
    private int earned;
    private int ledgerOthers;   // 대상 거래 외 원장 합

    @BeforeEach
    void setUp() {
        userRepository = mock(UserRepository.class);
        txRepository = mock(DropTransactionRepository.class);
        service = new AdminDropService(txRepository, userRepository, mock(NotificationService.class),
                mock(ActivityLogService.class));
        when(userRepository.findTotalDrops(anyLong())).thenAnswer(i -> balance);
        // 실제 JPQL 과 같은 하한: total/earned 모두 0 미만 금지
        when(userRepository.adjustDropsClamped(anyLong(), anyInt(), anyInt())).thenAnswer(i -> {
            balance = Math.max(0, balance + i.<Integer>getArgument(1));
            earned = Math.max(0, earned + i.<Integer>getArgument(2));
            return 1;
        });
        when(userRepository.lockRowById(anyLong())).thenReturn(Optional.of(1L));
    }

    private DropTransaction tx(int amount) {
        User u = new User();
        u.setId(1L);
        u.setNickname("u1");
        DropTransaction t = new DropTransaction();
        t.setUser(u);
        t.setAmount(amount);
        t.setReasonType(DropReasonType.EVENT_REWARD);
        when(txRepository.findById(7L)).thenReturn(Optional.of(t));
        return t;
    }

    private User admin() {
        User a = new User();
        a.setNickname("gm");
        return a;
    }

    @Test
    void revoke_enoughBalance_deletesRow() {
        balance = 100; earned = 100;
        DropTransaction t = tx(40);
        service.revoke(7L, admin());
        assertEquals(60, balance);
        verify(txRepository).delete(t);
    }

    @Test
    void revoke_partialBalance_clampsAtZero_keepsResidualRow() {
        balance = 30; earned = 100;   // 40 지급 후 10 사용
        DropTransaction t = tx(40);
        service.revoke(7L, admin());
        assertEquals(0, balance);
        verify(txRepository, never()).delete(any(DropTransaction.class));
        assertEquals(10, t.getAmount());   // 이미 쓴 몫만 원장에 남는다 → 원장 합 10 + 나머지 == 잔고(0) + 10 쓴 몫
        verify(txRepository).save(t);
    }

    @Test
    void revoke_zeroBalance_rejectedWith400() {
        balance = 0; earned = 100;
        tx(40);
        ResponseStatusException e = assertThrows(ResponseStatusException.class, () -> service.revoke(7L, admin()));
        assertEquals(400, e.getStatusCode().value());
        assertEquals(0, balance);
        verify(txRepository, never()).delete(any(DropTransaction.class));
    }

    @Test
    void revoke_negativeRow_restoresBalance() {
        balance = 10; earned = 10;
        DropTransaction t = tx(-25);   // 차감 이력 복원
        service.revoke(7L, admin());
        assertEquals(35, balance);
        verify(txRepository).delete(t);
    }

    @Test
    void adjust_decreaseBeyondBalance_isClampedAndLedgerMatchesApplied() {
        balance = 15; earned = 100;
        DropTransaction t = tx(50);
        service.adjust(7L, 0, admin());   // 50 → 0 요청이지만 잔액 15 뿐
        assertEquals(0, balance);
        assertEquals(35, t.getAmount());  // 50 - 15 실제 적용
    }

    @Test
    void adjust_increase_unclamped() {
        balance = 15; earned = 15;
        DropTransaction t = tx(10);
        service.adjust(7L, 30, admin());
        assertEquals(35, balance);
        assertEquals(30, t.getAmount());
    }
}
