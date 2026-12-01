package com.vgc.service.event;

import com.vgc.util.AppTime;
import com.vgc.dto.event.CreateEventRequest;
import com.vgc.entity.User;
import com.vgc.entity.event.Event;
import com.vgc.repository.event.EventRepository;
import com.vgc.repository.event.photoexhibition.PhotoExhibitionConfigRepository;
import com.vgc.service.timeroom.TimeRoomPolicy;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpStatus;
import org.springframework.web.server.ResponseStatusException;

import java.time.LocalDateTime;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.*;

class EventServiceTimeRoomWindowTest {

    private final EventRepository eventRepository = mock(EventRepository.class);
    private final PhotoExhibitionConfigRepository exhibitionRepository = mock(PhotoExhibitionConfigRepository.class);
    private final EventService service = new EventService(eventRepository, exhibitionRepository);

    private static CreateEventRequest timeRoom(LocalDateTime start, LocalDateTime end) {
        CreateEventRequest req = new CreateEventRequest();
        req.setType("TIME_ROOM");
        req.setTitle("시간의 방");
        req.setStartAt(start);
        req.setEndAt(end);
        return req;
    }

    @Test
    void timeRoom_windowCoveringAllOpenHours_isAccepted() {
        if (TimeRoomPolicy.QUEST_OPEN_HOURS.isEmpty()) return; // OPEN_ALL 환경은 검증 대상 없음
        when(eventRepository.save(any(Event.class))).thenAnswer(i -> i.getArgument(0));
        Event created = service.createEvent(
                timeRoom(AppTime.fromKstWall(LocalDateTime.of(2026, 11, 30, 8, 0)), AppTime.fromKstWall(LocalDateTime.of(2026, 11, 30, 23, 59))),
                new User());
        assertNotNull(created);
        verify(eventRepository).save(any(Event.class));
    }

    @Test
    void timeRoom_endAtMidnight_isAcceptedWhenFirstQuestInsideWindow() {
        if (TimeRoomPolicy.QUEST_OPEN_HOURS.isEmpty()) return;
        when(eventRepository.save(any(Event.class))).thenAnswer(i -> i.getArgument(0));
        assertNotNull(service.createEvent(
                timeRoom(AppTime.fromKstWall(LocalDateTime.of(2026, 11, 30, 8, 0)), AppTime.fromKstWall(LocalDateTime.of(2026, 12, 1, 0, 0))),
                new User()));
    }

    @Test
    void timeRoom_startAfterFirstQuestOpen_isRejected() {
        if (TimeRoomPolicy.QUEST_OPEN_HOURS.isEmpty()) return;
        ResponseStatusException e = assertThrows(ResponseStatusException.class, () ->
                service.createEvent(
                        timeRoom(AppTime.fromKstWall(LocalDateTime.of(2026, 11, 30, 10, 0)), AppTime.fromKstWall(LocalDateTime.of(2026, 11, 30, 23, 59))),
                        new User()));
        assertEquals(HttpStatus.BAD_REQUEST, e.getStatusCode());
        verify(eventRepository, never()).save(any());
    }
}
