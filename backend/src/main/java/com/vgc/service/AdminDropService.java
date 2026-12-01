package com.vgc.service;

import com.vgc.dto.AdminDropTransactionResponse;
import com.vgc.entity.DropReasonType;
import com.vgc.entity.DropTransaction;
import com.vgc.entity.NotificationType;
import com.vgc.entity.User;
import com.vgc.repository.DropTransactionRepository;
import com.vgc.repository.UserRepository;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Pageable;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;

import java.util.List;

/**
 * 관리자 전용 물방울 이력 조회/회수/수정.
 *
 * - 회수: 원본 row 를 삭제하고 사용자 잔고를 해당 금액만큼 역산한다. (감사 로그는 ActivityLog)
 * - 수정: 원본 row 의 amount 를 갱신하고 차액을 사용자 잔고에 반영한다.
 */
@Service
public class AdminDropService {

    private final DropTransactionRepository dropTransactionRepository;
    private final UserRepository userRepository;
    private final NotificationService notificationService;
    private final ActivityLogService activityLogService;

    public AdminDropService(DropTransactionRepository dropTransactionRepository,
                            UserRepository userRepository,
                            NotificationService notificationService,
                            ActivityLogService activityLogService) {
        this.dropTransactionRepository = dropTransactionRepository;
        this.userRepository = userRepository;
        this.notificationService = notificationService;
        this.activityLogService = activityLogService;
    }

    @Transactional(readOnly = true)
    public Page<AdminDropTransactionResponse> list(List<DropReasonType> types, int page, int size) {
        Pageable pageable = PageRequest.of(page, Math.min(size, 100));
        Page<DropTransaction> txs = (types == null || types.isEmpty())
                ? dropTransactionRepository.findAllForAdmin(pageable)
                : dropTransactionRepository.findByReasonTypesForAdmin(types, pageable);
        return txs.map(AdminDropTransactionResponse::from);
    }

    @Transactional
    public void revoke(Long transactionId, User admin) {
        DropTransaction tx = dropTransactionRepository.findById(transactionId)
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "거래를 찾을 수 없습니다."));

        User target = tx.getUser();
        int amount = tx.getAmount();

        // 잔고 역산 (사용자 행 잠금 후 잔액 확인 → 하한 0 클램프). 엔티티 setter+save 는 동시 증감을 덮어쓰므로 원자적 UPDATE 로 처리한다.
        // earned_drops 는 누적 획득분(양수만): 실제 회수한 양만큼만 차감.
        int taken = amount;
        if (amount > 0) {
            taken = clampedTake(target.getId(), amount);
            if (taken <= 0) {
                throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "회수할 물방울 잔액이 없어요.");
            }
            userRepository.adjustDropsClamped(target.getId(), -taken, -taken);
        } else {
            userRepository.adjustDropsClamped(target.getId(), -amount, 0);
        }

        // 잔액이 모자라 일부만 회수했다면 원장 행을 지우지 않고 "이미 쓴 몫"(amount - taken)만 남겨 SUM(원장) == 잔고를 지킨다
        if (amount > 0 && taken < amount) {
            tx.setAmount(amount - taken);
            dropTransactionRepository.save(tx);
        } else {
            dropTransactionRepository.delete(tx);
        }

        activityLogService.logSystemError("DROP_REVOKE",
                "admin=" + admin.getNickname() + " target=" + target.getNickname()
                        + " amount=" + amount + " taken=" + taken + " reason=" + tx.getReasonType()
                        + " detail=" + tx.getReasonDetail(), null);

        notificationService.createNotification(target, NotificationType.DROP_AWARD,
                "물방울 회수",
                "관리자 조치로 💧" + Math.abs(taken) + " 물방울이 " + (amount > 0 ? "회수" : "복원") + "되었습니다."
                        + (taken < amount ? " (잔액이 부족해 일부만 회수)" : ""),
                tx.getRelatedPostId());
    }

    /** 사용자 행을 잠그고 현재 잔액 한도 안에서 실제로 줄일 수 있는 양(0 이상, want 이하)을 돌려준다. */
    private int clampedTake(Long userId, int want) {
        userRepository.lockRowById(userId);
        Integer balance = userRepository.findTotalDrops(userId);
        return Math.min(want, Math.max(balance == null ? 0 : balance, 0));
    }

    @Transactional
    public AdminDropTransactionResponse adjust(Long transactionId, int newAmount, User admin) {
        DropTransaction tx = dropTransactionRepository.findById(transactionId)
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "거래를 찾을 수 없습니다."));

        User target = tx.getUser();
        int previous = tx.getAmount();
        int delta = newAmount - previous;
        if (delta < 0) {
            // 잔액 이하로만 줄인다(하한 0). 원장 금액도 실제 적용된 만큼만 바꿔 SUM(원장) == 잔고를 지킨다
            delta = -clampedTake(target.getId(), -delta);
            newAmount = previous + delta;
        }

        if (delta != 0) {
            // earned_drops 는 양수 누적분 — 이전 양수 기록분을 차감하고 새 양수분을 가산
            int previousPositive = Math.max(0, previous);
            int newPositive = Math.max(0, newAmount);
            int earnedDelta = newPositive - previousPositive;
            userRepository.adjustDropsClamped(target.getId(), delta, earnedDelta);
        }

        tx.setAmount(newAmount);
        dropTransactionRepository.save(tx);

        activityLogService.logSystemError("DROP_ADJUST",
                "admin=" + admin.getNickname() + " txId=" + transactionId
                        + " " + previous + " → " + newAmount, null);

        if (delta != 0) {
            notificationService.createNotification(target, NotificationType.DROP_AWARD,
                    "물방울 금액 조정",
                    "관리자 조치로 거래 금액이 " + previous + " → " + newAmount + " 로 변경되었습니다.",
                    tx.getRelatedPostId());
        }

        return AdminDropTransactionResponse.from(tx);
    }
}
