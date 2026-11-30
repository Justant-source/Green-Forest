package com.vgc.controller.timeroom;

import com.vgc.dto.timeroom.WishRequest;
import com.vgc.dto.timeroom.WishResponse;
import com.vgc.dto.timeroom.WishTargetResponse;
import com.vgc.entity.User;
import com.vgc.entity.timeroom.TimeRoomEntry;
import com.vgc.entity.timeroom.TimeRoomWish;
import com.vgc.repository.UserRepository;
import com.vgc.repository.timeroom.TimeRoomEntryRepository;
import com.vgc.service.timeroom.TimeRoomWishService;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;

import java.security.Principal;
import java.util.List;
import java.util.stream.Collectors;

@RestController
@RequestMapping("/api/time-room/{eventId}/wishes")
public class TimeRoomWishController {

    private final TimeRoomWishService wishService;
    private final UserRepository userRepository;
    private final TimeRoomEntryRepository entryRepository;

    public TimeRoomWishController(
            TimeRoomWishService wishService,
            UserRepository userRepository,
            TimeRoomEntryRepository entryRepository) {
        this.wishService = wishService;
        this.userRepository = userRepository;
        this.entryRepository = entryRepository;
    }

    /**
     * 덕담을 보낼 수 있는 동료 목록 조회
     * GET /api/time-room/{eventId}/wishes/targets
     */
    @GetMapping("/targets")
    public ResponseEntity<List<WishTargetResponse>> getTargets(
            @PathVariable Long eventId,
            Principal principal) {
        User currentUser = userRepository.findByEmail(principal.getName())
                .orElseThrow(() -> new IllegalArgumentException("User not found"));

        // 이벤트에 입장한 모든 사용자 조회 (fetch join으로 N+1 방지)
        List<TimeRoomEntry> entries = entryRepository.findAllByEventId(eventId);

        // 자기 자신을 제외한 나머지 사용자 목록
        List<WishTargetResponse> targets = entries.stream()
                .filter(e -> !e.getUser().getId().equals(currentUser.getId()))
                .map(e -> {
                    User user = e.getUser();
                    boolean alreadySent = wishService.hasAlreadySent(eventId, currentUser.getId(), user.getId());
                    // 덕담 대상은 실명으로 고른다 (사용자 요청, 2026-11-30)
                    return new WishTargetResponse(user.getId(), user.getNickname(), user.getName(), alreadySent);
                })
                .collect(Collectors.toList());

        return ResponseEntity.ok(targets);
    }

    /**
     * 덕담 전송
     * POST /api/time-room/{eventId}/wishes
     * body: {toUserId, message}
     */
    @PostMapping
    public ResponseEntity<WishResponse> sendWish(
            @PathVariable Long eventId,
            @RequestBody WishRequest request,
            Principal principal) {
        try {
            User currentUser = userRepository.findByEmail(principal.getName())
                    .orElseThrow(() -> new IllegalArgumentException("User not found"));

            TimeRoomWish wish = wishService.sendWish(eventId, currentUser.getId(), request.getToUserId(), request.getMessage());

            User toUser = wish.getToUser();
            WishResponse response = new WishResponse(
                    wish.getId(),
                    wish.getFromUser().getId(),
                    wish.getFromUser().getNickname(),
                    toUser.getId(),
                    toUser.getNickname(),
                    wish.getMessage(),
                    wish.getCreatedAt()
            );

            return ResponseEntity.status(HttpStatus.CREATED).body(response);
        } catch (IllegalArgumentException e) {
            throw new IllegalArgumentException(e.getMessage());
        }
    }

    /**
     * 내가 보낸 덕담 조회
     * GET /api/time-room/{eventId}/wishes/mine
     */
    @GetMapping("/mine")
    public ResponseEntity<List<WishResponse>> getMyWishes(
            @PathVariable Long eventId,
            Principal principal) {
        User currentUser = userRepository.findByEmail(principal.getName())
                .orElseThrow(() -> new IllegalArgumentException("User not found"));

        List<TimeRoomWish> wishes = wishService.getMyWishes(eventId, currentUser.getId());

        List<WishResponse> responses = wishes.stream()
                .map(w -> new WishResponse(
                        w.getId(),
                        w.getFromUser().getId(),
                        w.getFromUser().getNickname(),
                        w.getToUser().getId(),
                        w.getToUser().getNickname(),
                        w.getMessage(),
                        w.getCreatedAt(),
                        w.getReadAt()
                ))
                .collect(Collectors.toList());

        return ResponseEntity.ok(responses);
    }

    /**
     * 내가 받은 덕담 조회
     * GET /api/time-room/{eventId}/wishes/received
     * 이벤트 상태와 무관하게(진행 중에도) 조회 가능
     */
    @GetMapping("/received")
    public ResponseEntity<List<WishResponse>> getReceivedWishes(
            @PathVariable Long eventId,
            Principal principal) {
        User currentUser = userRepository.findByEmail(principal.getName())
                .orElseThrow(() -> new IllegalArgumentException("User not found"));

        List<TimeRoomWish> wishes = wishService.getReceivedWishes(eventId, currentUser.getId());

        List<WishResponse> responses = wishes.stream()
                .map(w -> new WishResponse(
                        w.getId(),
                        w.getFromUser().getId(),
                        w.getFromUser().getNickname(),
                        w.getToUser().getId(),
                        w.getToUser().getNickname(),
                        w.getMessage(),
                        w.getCreatedAt(),
                        w.getReadAt()
                ))
                .collect(Collectors.toList());

        return ResponseEntity.ok(responses);
    }

    /**
     * 개별 덕담 읽음 처리
     * POST /api/time-room/{eventId}/wishes/{wishId}/read
     * 받는 사람 본인만 가능. 멱등.
     */
    @PostMapping("/{wishId}/read")
    public ResponseEntity<WishResponse> markAsRead(
            @PathVariable Long eventId,
            @PathVariable Long wishId,
            Principal principal) {
        User currentUser = userRepository.findByEmail(principal.getName())
                .orElseThrow(() -> new IllegalArgumentException("User not found"));

        try {
            TimeRoomWish wish = wishService.markAsRead(eventId, wishId, currentUser.getId());

            WishResponse response = new WishResponse(
                    wish.getId(),
                    wish.getFromUser().getId(),
                    wish.getFromUser().getNickname(),
                    wish.getToUser().getId(),
                    wish.getToUser().getNickname(),
                    wish.getMessage(),
                    wish.getCreatedAt(),
                    wish.getReadAt()
            );

            return ResponseEntity.ok(response);
        } catch (IllegalArgumentException e) {
            if (e.getMessage().contains("Only recipient")) {
                return ResponseEntity.status(HttpStatus.FORBIDDEN).build();
            }
            throw e;
        }
    }

    /**
     * 받은 덕담 모두 읽음 처리
     * POST /api/time-room/{eventId}/wishes/read-all
     * 반환: {updated: N}
     */
    @PostMapping("/read-all")
    public ResponseEntity<java.util.Map<String, Object>> markAllAsRead(
            @PathVariable Long eventId,
            Principal principal) {
        User currentUser = userRepository.findByEmail(principal.getName())
                .orElseThrow(() -> new IllegalArgumentException("User not found"));

        long updated = wishService.markAllAsRead(eventId, currentUser.getId());

        return ResponseEntity.ok(java.util.Map.of("updated", updated));
    }

    /**
     * 읽지 않은 덕담 개수 조회
     * GET /api/time-room/{eventId}/wishes/unread-count
     * 반환: {count: N}
     */
    @GetMapping("/unread-count")
    public ResponseEntity<java.util.Map<String, Object>> getUnreadCount(
            @PathVariable Long eventId,
            Principal principal) {
        User currentUser = userRepository.findByEmail(principal.getName())
                .orElseThrow(() -> new IllegalArgumentException("User not found"));

        long count = wishService.getUnreadCount(eventId, currentUser.getId());

        return ResponseEntity.ok(java.util.Map.of("count", count));
    }

    /** 서비스의 검증 실패(IllegalArgumentException)를 500 대신 400 + 한글 메시지로 돌려준다. */
    @ExceptionHandler(IllegalArgumentException.class)
    public ResponseEntity<java.util.Map<String, String>> handleBadRequest(IllegalArgumentException e) {
        String m = e.getMessage() == null ? "" : e.getMessage();
        String msg;
        if (m.startsWith("Cannot send wishes to more than")) msg = "덕담은 최대 5명에게만 보낼 수 있어요.";
        else if (m.contains("Message must be")) msg = "덕담은 1~200자로 써 주세요.";
        else if (m.contains("to self")) msg = "나 자신에게는 보낼 수 없어요.";
        else if (m.contains("has not entered")) msg = "시간의 방에 입장한 동료에게만 보낼 수 있어요.";
        else if (m.contains("not ACTIVE")) msg = "지금은 덕담을 보낼 수 없어요.";
        else msg = "요청을 처리할 수 없어요.";
        return ResponseEntity.badRequest().body(java.util.Map.of("message", msg));
    }
}
