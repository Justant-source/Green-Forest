package com.vgc.service;

import com.vgc.entity.CatalogSyncRun;
import com.vgc.entity.RequestStatus;
import com.vgc.entity.SnackCatalogItem;
import com.vgc.entity.SnackStockStatus;
import com.vgc.entity.User;
import com.vgc.entity.event.Event;
import com.vgc.entity.event.EventStatus;
import com.vgc.repository.CatalogSyncRunRepository;
import com.vgc.repository.SnackCatalogItemRepository;
import com.vgc.repository.SnackRequestRepository;
import com.vgc.repository.SupplyRequestRepository;
import com.vgc.repository.UserRepository;
import com.vgc.repository.event.EventRepository;
import com.vgc.repository.timeroom.TimeRoomAttemptRepository;
import com.vgc.repository.timeroom.TimeRoomAwardRepository;
import com.vgc.repository.timeroom.TimeRoomEntryRepository;
import com.vgc.service.timeroom.TimeRoomQuestRegistry;
import com.vgc.service.timeroom.TimeRoomQuestHandler;
import com.vgc.util.AppTime;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * 에이전트 관리자 접근용 읽기 전용 개요. 쓰기 로직 없음.
 * 카탈로그 집계 규칙: visible = 사용자 노출(available · 미숨김 · 품절 아님), soldOut = SSG 품절, hidden = 숨김 플래그.
 * 참여 규칙: 입장(entry) · 시도 기록(attempt) · 덕담 보낸 기록 · 칸 점유(cell hold) 중 하나라도 있으면 활동으로 본다. 관리자는 제외.
 */
@Service
public class AdminAgentOverviewService {

    private final SnackRequestRepository snackRequestRepository;
    private final SupplyRequestRepository supplyRequestRepository;
    private final CatalogSyncRunRepository catalogSyncRunRepository;
    private final SnackCatalogItemRepository snackCatalogItemRepository;
    private final EventRepository eventRepository;
    private final TimeRoomEntryRepository entryRepository;
    private final TimeRoomAttemptRepository attemptRepository;
    private final TimeRoomAwardRepository awardRepository;
    private final TimeRoomQuestRegistry questRegistry;
    private final UserRepository userRepository;

    public AdminAgentOverviewService(SnackRequestRepository snackRequestRepository,
                                     SupplyRequestRepository supplyRequestRepository,
                                     CatalogSyncRunRepository catalogSyncRunRepository,
                                     SnackCatalogItemRepository snackCatalogItemRepository,
                                     EventRepository eventRepository,
                                     TimeRoomEntryRepository entryRepository,
                                     TimeRoomAttemptRepository attemptRepository,
                                     TimeRoomAwardRepository awardRepository,
                                     TimeRoomQuestRegistry questRegistry,
                                     UserRepository userRepository) {
        this.snackRequestRepository = snackRequestRepository;
        this.supplyRequestRepository = supplyRequestRepository;
        this.catalogSyncRunRepository = catalogSyncRunRepository;
        this.snackCatalogItemRepository = snackCatalogItemRepository;
        this.eventRepository = eventRepository;
        this.entryRepository = entryRepository;
        this.attemptRepository = attemptRepository;
        this.awardRepository = awardRepository;
        this.questRegistry = questRegistry;
        this.userRepository = userRepository;
    }

    /** 대기 신청 · 비품 신청 · 최근 카탈로그 동기화 · 카탈로그 집계 · 진행 중 이벤트. */
    @Transactional(readOnly = true)
    public Overview overview() {
        SnackPending snack = new SnackPending(
                snackRequestRepository.countByStatus(RequestStatus.PENDING),
                snackRequestRepository.countDistinctCatalogItemIdByStatus(RequestStatus.PENDING));
        int supplyPending = (int) supplyRequestRepository.countByStatus(RequestStatus.PENDING);

        CatalogSyncSummary lastSync = catalogSyncRunRepository.findFirstByOrderByStartedAtDesc()
                .map(AdminAgentOverviewService::toSyncSummary)
                .orElse(null);

        int total = 0;
        int visible = 0;
        int soldOut = 0;
        int hidden = 0;
        for (SnackCatalogItem item : snackCatalogItemRepository.findAll()) {
            total++;
            boolean isSoldOut = item.getStockStatus() == SnackStockStatus.SOLD_OUT;
            if (isSoldOut) {
                soldOut++;
            }
            if (item.isHiddenFromUsers()) {
                hidden++;
            }
            if (item.isAvailable() && !item.isHiddenFromUsers() && !isSoldOut) {
                visible++;
            }
        }
        CatalogCounts catalog = new CatalogCounts(total, visible, soldOut, hidden);

        List<ActiveEvent> activeEvents = new ArrayList<>();
        for (Event event : eventRepository.findByStatusInOrderByEndAtDesc(List.of(EventStatus.ACTIVE))) {
            activeEvents.add(new ActiveEvent(
                    event.getId(),
                    event.getTitle(),
                    event.getStatus().name(),
                    AppTime.isoUtc(event.getEndAt())));
        }

        return new Overview(snack, supplyPending, lastSync, catalog, activeEvents);
    }

    /**
     * 시간의 방 이벤트 참여 현황. 퀘스트별 시도 참여자 수와, 관리자를 제외한 사용자 중 활동이 전혀 없는 사람 목록.
     * @throws ResponseStatusException 이벤트가 없으면 404
     */
    @Transactional(readOnly = true)
    public TimeRoomParticipation timeRoomParticipation(Long eventId) {
        if (!eventRepository.existsById(eventId)) {
            throw new ResponseStatusException(HttpStatus.NOT_FOUND, "이벤트를 찾을 수 없습니다.");
        }

        Set<Long> active = new HashSet<>();
        entryRepository.findAllByEventId(eventId).forEach(e -> active.add(e.getUser().getId()));
        active.addAll(attemptRepository.findDistinctUserIdsByEventId(eventId));
        for (Number id : awardRepository.findParticipantUserIds(eventId)) {
            if (id != null) {
                active.add(id.longValue());
            }
        }

        Map<String, Long> attemptUsersByQuest = new HashMap<>();
        for (Object[] row : attemptRepository.countDistinctUsersByQuestKey(eventId)) {
            attemptUsersByQuest.put((String) row[0], ((Number) row[1]).longValue());
        }
        List<QuestParticipation> quests = new ArrayList<>();
        for (TimeRoomQuestHandler handler : questRegistry.all()) {
            quests.add(new QuestParticipation(
                    handler.key(),
                    handler.title(),
                    attemptUsersByQuest.getOrDefault(handler.key(), 0L)));
        }

        List<UserRef> zero = new ArrayList<>();
        int participantCount = 0;
        List<User> users = new ArrayList<>(userRepository.findAll());
        users.sort(Comparator.comparing(User::getId));
        for (User u : users) {
            if ("ADMIN".equals(u.getRole())) {
                continue;
            }
            if (active.contains(u.getId())) {
                participantCount++;
            } else {
                zero.add(new UserRef(u.getId(), u.getNickname(), u.getName()));
            }
        }

        return new TimeRoomParticipation(eventId, participantCount, quests, zero);
    }

    private static CatalogSyncSummary toSyncSummary(CatalogSyncRun run) {
        return new CatalogSyncSummary(
                run.getStatus() != null ? run.getStatus().name() : null,
                AppTime.isoUtc(run.getStartedAt()),
                AppTime.isoUtc(run.getFinishedAt()),
                run.getItemCount());
    }

    public record Overview(
            SnackPending snackPending,
            int supplyPending,
            CatalogSyncSummary lastCatalogSync,
            CatalogCounts catalog,
            List<ActiveEvent> activeEvents) {
    }

    /** 대기 간식 신청 건수 (requests) 와 그 신청이 걸친 서로 다른 품목 수 (items). */
    public record SnackPending(long requests, long items) {
    }

    /** 마지막 카탈로그 동기화 실행. 실행 기록이 없으면 Overview.lastCatalogSync 가 null. */
    public record CatalogSyncSummary(String status, String startedAt, String finishedAt, Integer itemCount) {
    }

    public record CatalogCounts(int total, int visible, int soldOut, int hidden) {
    }

    public record ActiveEvent(Long id, String title, String status, String endAt) {
    }

    public record TimeRoomParticipation(Long eventId, int participantCount,
                                        List<QuestParticipation> quests, List<UserRef> zeroActivityUsers) {
    }

    /** participants: 해당 퀘스트에 시도 기록이 있는 서로 다른 사용자 수. */
    public record QuestParticipation(String questKey, String title, long participants) {
    }

    public record UserRef(Long id, String nickname, String name) {
    }
}
