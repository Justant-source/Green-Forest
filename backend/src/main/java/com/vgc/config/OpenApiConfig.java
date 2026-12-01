package com.vgc.config;

import io.swagger.v3.oas.models.Components;
import io.swagger.v3.oas.models.OpenAPI;
import io.swagger.v3.oas.models.PathItem;
import io.swagger.v3.oas.models.info.Info;
import io.swagger.v3.oas.models.security.SecurityRequirement;
import io.swagger.v3.oas.models.security.SecurityScheme;
import org.springdoc.core.customizers.OpenApiCustomizer;
import org.springdoc.core.models.GroupedOpenApi;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

import java.util.Map;

@Configuration
public class OpenApiConfig {

    /** 에이전트 전용 문서 그룹. 노출 URL: /v3/api-docs/agent (nginx 에서 이 경로만 프록시한다). */
    static final String AGENT_GROUP = "agent";
    static final String AGENT_KEY_SCHEME = "AgentKey";
    static final String AGENT_KEY_HEADER = "X-Agent-Key";

    @Bean
    public OpenAPI greenOfficeOpenAPI() {
        return new OpenAPI().info(new Info()
                .title("Green Office API")
                .version("1.0")
                .description("Public API documentation for green-office.uk"));
    }

    /**
     * 에이전트 허용 범위만 담은 문서 그룹.
     * 포함: /api/admin/** 중 GET 전부 (단 /api/admin/agent-keys 제외), /api/admin/requests/** 전 메서드.
     * 나머지 관리자 쓰기 API 는 문서에서도 뺀다.
     */
    @Bean
    public GroupedOpenApi agentOpenApi() {
        return GroupedOpenApi.builder()
                .group(AGENT_GROUP)
                .pathsToMatch("/api/admin/**")
                .pathsToExclude("/api/admin/agent-keys", "/api/admin/agent-keys/**")
                .addOpenApiCustomizer(agentOnlyCustomizer())
                .build();
    }

    static OpenApiCustomizer agentOnlyCustomizer() {
        return openApi -> {
            if (openApi.getPaths() != null) {
                for (Map.Entry<String, PathItem> entry : openApi.getPaths().entrySet()) {
                    String path = entry.getKey();
                    if (isRequestsPath(path)) {
                        continue;
                    }
                    PathItem item = entry.getValue();
                    item.setPost(null);
                    item.setPut(null);
                    item.setPatch(null);
                    item.setDelete(null);
                    item.setHead(null);
                    item.setOptions(null);
                    item.setTrace(null);
                }
                openApi.getPaths().entrySet().removeIf(e -> e.getValue().readOperations().isEmpty());
            }

            if (openApi.getComponents() == null) {
                openApi.setComponents(new Components());
            }
            openApi.getComponents().addSecuritySchemes(AGENT_KEY_SCHEME, new SecurityScheme()
                    .type(SecurityScheme.Type.APIKEY)
                    .in(SecurityScheme.In.HEADER)
                    .name(AGENT_KEY_HEADER));
            openApi.addSecurityItem(new SecurityRequirement().addList(AGENT_KEY_SCHEME));
        };
    }

    private static boolean isRequestsPath(String path) {
        return path.equals("/api/admin/requests") || path.startsWith("/api/admin/requests/");
    }
}
