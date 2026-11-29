package com.vgc.service.timeroom;

import com.vgc.dto.timeroom.TimeRoomRankingDto;
import org.junit.jupiter.api.Test;

import java.time.LocalDateTime;
import java.time.ZoneId;
import java.util.*;

import static org.junit.jupiter.api.Assertions.*;

class TimeRoomRankingMaskingTest {

    private static final ZoneId SEOUL = ZoneId.of("Asia/Seoul");

    @Test
    void testMaskingHidesFirstPlaceScore() {
        // Given: 3명의 순위 행 (1등 1000, 2등 950, 3등 900)
        List<TimeRoomRankingService.RankRow> ranking = List.of(
            new TimeRoomRankingService.RankRow(1L, 1000, LocalDateTime.now(SEOUL)),
            new TimeRoomRankingService.RankRow(2L, 950, LocalDateTime.now(SEOUL)),
            new TimeRoomRankingService.RankRow(3L, 900, LocalDateTime.now(SEOUL))
        );
        Map<Long, String> nicknames = Map.of(1L, "User1", 2L, "User2", 3L, "User3");

        // When
        List<TimeRoomRankingDto.RankEntry> entries = TimeRoomService.maskRankingEntries(ranking, 1L, nicknames);

        // Then: 1등 점수는 null, 2등/3등은 점수 표시
        assertEquals(3, entries.size());
        assertNull(entries.get(0).score, "1등 점수는 비공개");
        assertNull(entries.get(1).score, "2등 점수는 비공개");
        assertNull(entries.get(2).score, "3등 점수는 비공개");
    }

    @Test
    void testMeFlag() {
        // Given: 호출자가 2등인 경우
        List<TimeRoomRankingService.RankRow> ranking = List.of(
            new TimeRoomRankingService.RankRow(1L, 1000, LocalDateTime.now(SEOUL)),
            new TimeRoomRankingService.RankRow(2L, 950, LocalDateTime.now(SEOUL)),
            new TimeRoomRankingService.RankRow(3L, 900, LocalDateTime.now(SEOUL))
        );
        Map<Long, String> nicknames = Map.of(1L, "User1", 2L, "User2", 3L, "User3");

        // When
        List<TimeRoomRankingDto.RankEntry> entries = TimeRoomService.maskRankingEntries(ranking, 2L, nicknames);

        // Then: 오직 2등(호출자)만 me=true
        assertFalse(entries.get(0).me, "First place should have me=false");
        assertTrue(entries.get(1).me, "Second place (caller) should have me=true");
        assertFalse(entries.get(2).me, "Third place should have me=false");
    }

    @Test
    void testRankingOrder() {
        // Given: 순위 행 목록
        List<TimeRoomRankingService.RankRow> ranking = List.of(
            new TimeRoomRankingService.RankRow(1L, 1000, LocalDateTime.now(SEOUL)),
            new TimeRoomRankingService.RankRow(2L, 950, LocalDateTime.now(SEOUL)),
            new TimeRoomRankingService.RankRow(3L, 900, LocalDateTime.now(SEOUL))
        );
        Map<Long, String> nicknames = Map.of(1L, "User1", 2L, "User2", 3L, "User3");

        // When
        List<TimeRoomRankingDto.RankEntry> entries = TimeRoomService.maskRankingEntries(ranking, 999L, nicknames);

        // Then: 순위는 1, 2, 3순
        assertEquals(1, entries.get(0).rank);
        assertEquals(2, entries.get(1).rank);
        assertEquals(3, entries.get(2).rank);
    }

    @Test
    void testNicknameMapping() {
        // Given
        List<TimeRoomRankingService.RankRow> ranking = List.of(
            new TimeRoomRankingService.RankRow(1L, 1000, LocalDateTime.now(SEOUL)),
            new TimeRoomRankingService.RankRow(2L, 950, LocalDateTime.now(SEOUL))
        );
        Map<Long, String> nicknames = Map.of(1L, "Alice", 2L, "Bob");

        // When
        List<TimeRoomRankingDto.RankEntry> entries = TimeRoomService.maskRankingEntries(ranking, 1L, nicknames);

        // Then
        assertEquals("Alice", entries.get(0).nickname);
        assertEquals("Bob", entries.get(1).nickname);
    }

    @Test
    void testUnknownUserNickname() {
        // Given: 닉네임 맵에 없는 사용자
        List<TimeRoomRankingService.RankRow> ranking = List.of(
            new TimeRoomRankingService.RankRow(1L, 1000, LocalDateTime.now(SEOUL)),
            new TimeRoomRankingService.RankRow(2L, 950, LocalDateTime.now(SEOUL))
        );
        Map<Long, String> nicknames = new HashMap<>(); // 비어있음

        // When
        List<TimeRoomRankingDto.RankEntry> entries = TimeRoomService.maskRankingEntries(ranking, 1L, nicknames);

        // Then: 기본값 "Unknown" 사용
        assertEquals("Unknown", entries.get(0).nickname);
        assertEquals("Unknown", entries.get(1).nickname);
    }

    @Test
    void testEmptyRanking() {
        // Given: 비어있는 순위 목록
        List<TimeRoomRankingService.RankRow> ranking = List.of();
        Map<Long, String> nicknames = new HashMap<>();

        // When
        List<TimeRoomRankingDto.RankEntry> entries = TimeRoomService.maskRankingEntries(ranking, 1L, nicknames);

        // Then: 비어있는 목록 반환
        assertTrue(entries.isEmpty());
    }

    @Test
    void testSingleParticipant() {
        // Given: 1명만 참가한 경우
        List<TimeRoomRankingService.RankRow> ranking = List.of(
            new TimeRoomRankingService.RankRow(1L, 1000, LocalDateTime.now(SEOUL))
        );
        Map<Long, String> nicknames = Map.of(1L, "Solo");

        // When
        List<TimeRoomRankingDto.RankEntry> entries = TimeRoomService.maskRankingEntries(ranking, 1L, nicknames);

        // Then: 1등이므로 점수는 null, 하지만 me=true
        assertEquals(1, entries.size());
        assertNull(entries.get(0).score, "First (and only) place score should be null");
        assertTrue(entries.get(0).me, "Solo participant should have me=true");
    }

    @Test
    void testUserIdPreservation() {
        // Given
        List<TimeRoomRankingService.RankRow> ranking = List.of(
            new TimeRoomRankingService.RankRow(100L, 1000, LocalDateTime.now(SEOUL)),
            new TimeRoomRankingService.RankRow(200L, 950, LocalDateTime.now(SEOUL))
        );
        Map<Long, String> nicknames = Map.of(100L, "User100", 200L, "User200");

        // When
        List<TimeRoomRankingDto.RankEntry> entries = TimeRoomService.maskRankingEntries(ranking, 100L, nicknames);

        // Then: userId 보존
        assertEquals(100L, entries.get(0).userId);
        assertEquals(200L, entries.get(1).userId);
    }

    @Test
    void testPolicyConstantsUpdated() {
        // Given: Policy 상수들
        // Then: 새로운 정책이 반영되어 있는지 확인
        assertEquals(10, TimeRoomPolicy.RETRY_COST, "Retry cost should be 10");
        assertEquals(10, TimeRoomPolicy.TOP_VIEW_COST, "First view cost should be 10");

        // 모든 상수가 public이어야 함
        assertNotNull(TimeRoomPolicy.QUEST_OPEN_HOURS, "Quest open hours should exist");
    }

    @Test
    void testTop3VisibleFromFourth() {
        List<TimeRoomRankingService.RankRow> ranking = List.of(
            new TimeRoomRankingService.RankRow(1L, 1000, LocalDateTime.now(SEOUL)),
            new TimeRoomRankingService.RankRow(2L, 950, LocalDateTime.now(SEOUL)),
            new TimeRoomRankingService.RankRow(3L, 900, LocalDateTime.now(SEOUL)),
            new TimeRoomRankingService.RankRow(4L, 800, LocalDateTime.now(SEOUL))
        );
        Map<Long, String> nicknames = Map.of(1L, "A", 2L, "B", 3L, "C", 4L, "D");
        List<TimeRoomRankingDto.RankEntry> entries = TimeRoomService.maskRankingEntries(ranking, 4L, nicknames);
        assertEquals(800, entries.get(3).score);
        var top = TimeRoomService.topEntries(ranking, nicknames);
        assertEquals(3, top.size());
        assertEquals(1000, top.get(0).score);
        assertEquals("C", top.get(2).nickname);
    }

    @Test
    void testOnlyUnlockedRankScoreIsRevealed() {
        List<TimeRoomRankingService.RankRow> ranking = List.of(
            new TimeRoomRankingService.RankRow(1L, 1000, LocalDateTime.now(SEOUL)),
            new TimeRoomRankingService.RankRow(2L, 950, LocalDateTime.now(SEOUL)),
            new TimeRoomRankingService.RankRow(3L, 900, LocalDateTime.now(SEOUL)),
            new TimeRoomRankingService.RankRow(4L, 800, LocalDateTime.now(SEOUL))
        );
        Map<Long, String> nicknames = Map.of(1L, "A", 2L, "B", 3L, "C", 4L, "D");
        List<TimeRoomRankingDto.RankEntry> entries =
            TimeRoomService.maskRankingEntries(ranking, 4L, nicknames, java.util.Set.of(1));
        assertEquals(1000, entries.get(0).score);
        assertNull(entries.get(1).score);
        assertNull(entries.get(2).score);
        assertEquals(800, entries.get(3).score);
    }
}
