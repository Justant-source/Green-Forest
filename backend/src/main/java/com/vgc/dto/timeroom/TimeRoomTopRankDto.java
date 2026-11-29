package com.vgc.dto.timeroom;

import java.time.LocalDateTime;
import java.util.List;

/** 1~3위 점수 조회(유료) 응답. top 이 비어 있으면 참가자 없음(무과금). */
public class TimeRoomTopRankDto {
    public String questKey;
    public List<Entry> top;
    public int cost;
    public int myDrops;
    public LocalDateTime viewedAt;

    public TimeRoomTopRankDto(String questKey, List<Entry> top, int cost, int myDrops, LocalDateTime viewedAt) {
        this.questKey = questKey;
        this.top = top;
        this.cost = cost;
        this.myDrops = myDrops;
        this.viewedAt = viewedAt;
    }

    public static class Entry {
        public int rank;
        public String nickname;
        public int score;

        public Entry(int rank, String nickname, int score) {
            this.rank = rank;
            this.nickname = nickname;
            this.score = score;
        }
    }
}
