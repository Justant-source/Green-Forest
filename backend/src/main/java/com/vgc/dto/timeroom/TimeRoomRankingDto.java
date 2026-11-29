package com.vgc.dto.timeroom;

import java.util.List;

public class TimeRoomRankingDto {
    public String questKey;
    public boolean locked;
    public int participants;
    public List<RankEntry> entries;

    public TimeRoomRankingDto(String questKey, boolean locked, int participants, List<RankEntry> entries) {
        this.questKey = questKey;
        this.locked = locked;
        this.participants = participants;
        this.entries = entries;
    }

    public static class RankEntry {
        public int rank;
        public Long userId;
        public String nickname;
        public Integer score;  // null for rank 1
        public boolean me;

        public RankEntry(int rank, Long userId, String nickname, Integer score, boolean me) {
            this.rank = rank;
            this.userId = userId;
            this.nickname = nickname;
            this.score = score;
            this.me = me;
        }
    }
}
