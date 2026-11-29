package com.vgc.service.timeroom;

import com.vgc.entity.User;
import com.vgc.entity.event.Event;
import com.vgc.entity.timeroom.TimeRoomAward;
import com.vgc.entity.timeroom.TimeRoomAwardTier;
import com.vgc.entity.timeroom.TimeRoomBest;
import com.vgc.entity.timeroom.TimeRoomEntry;
import com.vgc.repository.event.EventRepository;
import com.vgc.repository.timeroom.TimeRoomAwardRepository;
import com.vgc.repository.timeroom.TimeRoomBestRepository;
import com.vgc.repository.timeroom.TimeRoomEntryRepository;
import jakarta.persistence.EntityManager;
import jakarta.persistence.LockModeType;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;

import java.time.LocalDateTime;
import java.util.*;
import java.util.stream.Collectors;

/**
 * 시간의 방 시상 산정·확정 서비스.
 * 계획서 §2 시상 규칙 구현:
 * 1. 종합 1위 → FIRST (숙박권)
 * 2. 각 퀘스트 1위(고정 순서) → SECOND (텀블러, FIRST 및 이미 SECOND 수상자 제외, 1인 1개)
 * 3. 모든 입장자 → PARTICIPANT (1·2등 포함)
 */
@Service
public class TimeRoomAwardService {

    private final EventRepository eventRepository;
    private final TimeRoomEntryRepository entryRepository;
    private final TimeRoomBestRepository bestRepository;
    private final TimeRoomAwardRepository awardRepository;
    private final TimeRoomQuestRegistry questRegistry;
    private final EntityManager entityManager;
    private final TimeRoomTerritoryService territoryService;

    public TimeRoomAwardService(EventRepository eventRepository,
                               TimeRoomEntryRepository entryRepository,
                               TimeRoomBestRepository bestRepository,
                               TimeRoomAwardRepository awardRepository,
                               TimeRoomQuestRegistry questRegistry,
                               EntityManager entityManager,
                               TimeRoomTerritoryService territoryService) {
        this.eventRepository = eventRepository;
        this.entryRepository = entryRepository;
        this.bestRepository = bestRepository;
        this.awardRepository = awardRepository;
        this.questRegistry = questRegistry;
        this.entityManager = entityManager;
        this.territoryService = territoryService;
    }

    /**
     * 시상 미리보기 (저장 안 함).
     * 멱등성: 같은 eventId로 여러 번 호출해도 같은 결과.
     */
    @Transactional(readOnly = true)
    public List<TimeRoomAward> preview(Long eventId) {
        territoryService.syncScores(eventId); // 점령전 점수를 최신으로(별도 트랜잭션, 이후 읽기보다 먼저)
        Event event = eventRepository.findById(eventId)
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "이벤트를 찾을 수 없습니다."));

        return calculateAwards(eventId);
    }

    /**
     * 시상 확정 (비관적 락으로 직렬화).
     * 멱등성: 이미 확정되어 있으면 기존 결과 반환. force=true면 재계산.
     */
    @Transactional
    public List<TimeRoomAward> finalize(Long eventId, boolean force) {
        territoryService.syncScores(eventId); // 점령전 점수를 최신으로(별도 트랜잭션, 이후 읽기보다 먼저)
        Event event = eventRepository.findById(eventId)
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "이벤트를 찾을 수 없습니다."));

        // event 행 FOR UPDATE로 락 (직렬화)
        Event lockedEvent = entityManager.find(Event.class, eventId, LockModeType.PESSIMISTIC_WRITE);

        // 이미 확정되었는지 확인 (간단한 플래그: awards 개수 > 0)
        long existingCount = awardRepository.countByEventId(eventId);
        if (existingCount > 0 && !force) {
            // 이미 확정됨 - 기존 결과 반환
            return awardRepository.findByEventIdWithUser(eventId);
        }

        // 기존 상을 모두 삭제하고 재계산 (force 모드)
        if (force && existingCount > 0) {
            List<TimeRoomAward> existing = awardRepository.findByEventId(eventId);
            awardRepository.deleteAll(existing);
        }

        List<TimeRoomAward> calculated = calculateAwards(eventId);
        return awardRepository.saveAll(calculated);
    }

    /**
     * 시상 계산 (저장 안 함).
     */
    private List<TimeRoomAward> calculateAwards(Long eventId) {
        List<TimeRoomAward> awards = new ArrayList<>();

        // 1. 모든 입장자 조회
        List<TimeRoomEntry> entries = entryRepository.findAllByEventId(eventId);
        Set<Long> entryUserIds = entries.stream()
                .map(e -> e.getUser().getId())
                .collect(Collectors.toSet());

        if (entryUserIds.isEmpty()) {
            return awards;
        }

        // 2. 종합 1위 계산
        List<Long> overallRankUserIds = bestRepository.findOverallRankingUserIds(eventId);
        Long firstPlaceUserId = !overallRankUserIds.isEmpty() ? overallRankUserIds.get(0) : null;

        if (firstPlaceUserId != null) {
            User firstPlaceUser = entityManager.getReference(User.class, firstPlaceUserId);
            awards.add(new TimeRoomAward(eventId, firstPlaceUser, TimeRoomAwardTier.FIRST, null));
        }

        // 3. 각 퀘스트 1위 → SECOND (고정 순서, 1인 1개)
        Set<Long> secondPlaceUsers = new HashSet<>();
        for (TimeRoomQuestHandler handler : questRegistry.all()) {
            String questKey = handler.key();
            if ("GOOD_WORDS".equals(questKey)) continue; // 덕담은 랭킹을 매기지 않으므로 퀘스트 1위 상이 없다
            List<TimeRoomBest> ranking = bestRepository.findQuestRanking(eventId, questKey);

            // 1위 찾기 (FIRST 및 이미 SECOND 수상자 제외)
            for (TimeRoomBest best : ranking) {
                Long candidateUserId = best.getUser().getId();
                if (!candidateUserId.equals(firstPlaceUserId) && !secondPlaceUsers.contains(candidateUserId)) {
                    User secondPlaceUser = best.getUser();
                    awards.add(new TimeRoomAward(eventId, secondPlaceUser, TimeRoomAwardTier.SECOND, questKey));
                    secondPlaceUsers.add(candidateUserId);
                    break;
                }
            }
        }

        // 4. 모든 입장자 → PARTICIPANT
        for (Long userId : entryUserIds) {
            User user = entityManager.getReference(User.class, userId);
            awards.add(new TimeRoomAward(eventId, user, TimeRoomAwardTier.PARTICIPANT, null));
        }

        return awards;
    }

    /**
     * 현재 확정된 시상 목록 조회 (N+1 방지).
     */
    @Transactional(readOnly = true)
    public List<TimeRoomAward> getAwards(Long eventId) {
        return awardRepository.findByEventIdWithUser(eventId);
    }

    /**
     * 특정 계층별 시상 조회.
     */
    @Transactional(readOnly = true)
    public List<TimeRoomAward> getAwardsByTier(Long eventId, TimeRoomAwardTier tier) {
        return awardRepository.findByEventIdAndTierWithUser(eventId, tier);
    }

    /**
     * 특정 퀘스트의 2등 시상 조회.
     */
    @Transactional(readOnly = true)
    public List<TimeRoomAward> getSecondPlaceAwardsByQuest(Long eventId, String questKey) {
        return awardRepository.findByEventIdTierAndQuestKeyWithUser(eventId, TimeRoomAwardTier.SECOND, questKey);
    }

    /**
     * 배송 상태 토글 (멱등).
     */
    @Transactional
    public TimeRoomAward toggleDelivered(Long awardId) {
        TimeRoomAward award = awardRepository.findById(awardId)
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "상을 찾을 수 없습니다."));

        if (award.isDelivered()) {
            award.setDelivered(false);
            award.setDeliveredAt(null);
        } else {
            award.setDelivered(true);
            award.setDeliveredAt(LocalDateTime.now(java.time.ZoneId.of("Asia/Seoul")));
        }

        return awardRepository.save(award);
    }

    /**
     * 배송 상태 일괄 조회 (N+1 방지).
     */
    @Transactional(readOnly = true)
    public List<TimeRoomAwardDto> getDeliveryStatus(Long eventId) {
        List<TimeRoomAward> awards = awardRepository.findByEventIdWithUser(eventId);
        return awards.stream()
                .map(a -> new TimeRoomAwardDto(
                        a.getId(),
                        a.getUser().getNickname(),
                        a.getUser().getName(),
                        a.getTier().getLabel(),
                        a.getQuestKey(),
                        a.isDelivered(),
                        a.getDeliveredAt()
                ))
                .collect(Collectors.toList());
    }

    public record TimeRoomAwardDto(
            Long id,
            String userNickname,
            String userName,
            String tierLabel,
            String questKey,
            boolean delivered,
            LocalDateTime deliveredAt
    ) {}
}
