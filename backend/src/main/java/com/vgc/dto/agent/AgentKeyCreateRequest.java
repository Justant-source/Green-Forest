package com.vgc.dto.agent;

/** 에이전트 키 발급 요청. userEmail 생략 시 pickle-agent, expiresInDays 생략 시 만료 없음. */
public record AgentKeyCreateRequest(String name, String userEmail, Integer expiresInDays) {}
