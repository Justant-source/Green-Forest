package com.vgc.controller;

import io.swagger.v3.oas.annotations.Operation;
import com.vgc.dto.request.SnackStockCheckRequest;
import com.vgc.dto.request.SnackStockCheckResponse;
import com.vgc.entity.User;
import com.vgc.repository.UserRepository;
import com.vgc.service.request.SnackStockCheckService;
import org.springframework.http.HttpStatus;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.server.ResponseStatusException;

/** 간식 카탈로그 SSG 판매 상태 수동 확인. /api/admin/** 는 SecurityConfig 에서 ADMIN 전용. */
@RestController
@RequestMapping("/api/admin/requests")
public class AdminSnackStockController {

    private final SnackStockCheckService stockCheckService;
    private final UserRepository userRepository;

    public AdminSnackStockController(SnackStockCheckService stockCheckService, UserRepository userRepository) {
        this.stockCheckService = stockCheckService;
        this.userRepository = userRepository;
    }

    @Operation(summary = "SSG 판매 상태 수동 확인", description = "catalogItemIds 를 주면 해당 품목만 SSG 에서 확인한다.")
    @PostMapping("/catalog/stock-check")
    public SnackStockCheckResponse checkStock(@RequestBody(required = false) SnackStockCheckRequest body,
                                              Authentication authentication) {
        requireAdmin(authentication);
        return stockCheckService.check(body == null ? null : body.catalogItemIds());
    }

    private User requireAdmin(Authentication auth) {
        User user = userRepository.findByEmail(auth.getName())
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND));
        if (!"ADMIN".equals(user.getRole())) {
            throw new ResponseStatusException(HttpStatus.FORBIDDEN, "관리자 권한이 필요합니다.");
        }
        return user;
    }
}
