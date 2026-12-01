package com.vgc.controller;

import com.vgc.entity.User;
import com.vgc.repository.UserRepository;
import com.vgc.service.AdminAgentOverviewService;
import io.swagger.v3.oas.annotations.Operation;
import org.springframework.http.HttpStatus;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.server.ResponseStatusException;

/**
 * 에이전트 관리자 접근용 읽기 전용 개요 API. /api/admin/** GET 으로 에이전트 허용 범위 안에 있다.
 * 경로를 전체 명시한 이유: TimeRoomAdminController 의 클래스 레벨 매핑과 섞이지 않게 하려고.
 */
@RestController
public class AdminAgentOverviewController {

    private final AdminAgentOverviewService overviewService;
    private final UserRepository userRepository;

    public AdminAgentOverviewController(AdminAgentOverviewService overviewService, UserRepository userRepository) {
        this.overviewService = overviewService;
        this.userRepository = userRepository;
    }

    @Operation(summary = "에이전트용 운영 개요",
            description = "대기 간식·비품 신청 수, 최근 카탈로그 동기화, 카탈로그 집계(visible·soldOut·hidden), 진행 중 이벤트.")
    @GetMapping("/api/admin/agent/overview")
    public AdminAgentOverviewService.Overview overview(Authentication authentication) {
        requireAdmin(authentication);
        return overviewService.overview();
    }

    @Operation(summary = "시간의 방 이벤트 참여 현황",
            description = "퀘스트별 참여자 수와, 관리자를 제외한 사용자 중 입장·시도·덕담·칸 점유 활동이 전혀 없는 사용자 목록.")
    @GetMapping("/api/admin/time-room/{eventId}/participation")
    public AdminAgentOverviewService.TimeRoomParticipation participation(@PathVariable Long eventId,
                                                                         Authentication authentication) {
        requireAdmin(authentication);
        return overviewService.timeRoomParticipation(eventId);
    }

    private User requireAdmin(Authentication auth) {
        if (auth == null || auth.getName() == null) {
            throw new ResponseStatusException(HttpStatus.UNAUTHORIZED, "로그인이 필요합니다.");
        }
        User user = userRepository.findByEmail(auth.getName())
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.UNAUTHORIZED, "사용자를 찾을 수 없습니다."));
        if (!"ADMIN".equals(user.getRole())) {
            throw new ResponseStatusException(HttpStatus.FORBIDDEN, "관리자 권한이 필요합니다.");
        }
        return user;
    }
}
