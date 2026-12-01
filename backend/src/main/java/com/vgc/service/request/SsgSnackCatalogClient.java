package com.vgc.service.request;

import com.vgc.entity.SnackSsgCategory;
import com.vgc.util.AppTime;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Component;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

@Component
public class SsgSnackCatalogClient {

    public static final String PAGE_PARAM = "page";
    public static final int MAX_PAGES = 50;
    static final String CATEGORY_ITEM_API = "https://frontapi.ssg.com/dp/api/v3/category/category-item";
    /** m.ssg.com 테마 목록의 표시 사이트(SSG.COM). */
    static final String VIEW_SITE_NO = "6005";
    /** 페이지 요청 간격. 짧은 시간 연속 요청으로 차단되지 않게 둔다. */
    static final long PAGE_DELAY_MS = 150;
    private static final Pattern RESULT_CODE = Pattern.compile("\"resultCode\"\\s*:\\s*\"(\\d+)\"");
    private static final DateTimeFormatter API_TS = DateTimeFormatter.ofPattern("yyyyMMddHHmmss");
    public static final String USER_AGENT =
            "Mozilla/5.0 (iPhone; CPU iPhone OS 17_0 like Mac OS X) AppleWebKit/605.1.15 (KHTML, like Gecko) Version/17.0 Mobile/15E148 Safari/604.1";

    private final SsgSnackCatalogParser parser;
    private final HttpClient httpClient;

    @Autowired
    public SsgSnackCatalogClient(SsgSnackCatalogParser parser) {
        this(parser, HttpClient.newBuilder()
                .version(HttpClient.Version.HTTP_1_1)
                .connectTimeout(Duration.ofSeconds(5))
                .followRedirects(HttpClient.Redirect.NORMAL)
                .build());
    }

    SsgSnackCatalogClient(SsgSnackCatalogParser parser, HttpClient httpClient) {
        this.parser = parser;
        this.httpClient = httpClient;
    }

    public List<SsgParsedItem> fetchAllPages() {
        List<SsgParsedItem> all = new ArrayList<>();
        UncheckedIOException lastError = null;
        for (SnackSsgCategory category : SnackSsgCategory.values()) {
            try {
                all.addAll(fetchCategoryPages(category));
            } catch (UncheckedIOException e) {
                lastError = e;
            }
        }
        if (all.isEmpty() && lastError != null) {
            throw lastError;
        }
        return all;
    }

    /**
     * 카테고리 전체 상품. m.ssg.com 테마 HTML 은 Next.js 로 바뀌어 page 파라미터를 무시하고 첫 40개만 준다(2026-12-01 실측).
     * 그래서 모바일 웹 JS(fetchCategoryItem)와 같은 frontapi POST 로 1페이지부터 끝까지 읽는다.
     * API 1페이지가 실패하면 HTML 1페이지로 대신한다. 2페이지 이후 실패는 예외로 던져 카테고리 전체를 건너뛴다
     * (일부만 읽은 목록으로 기존 상품을 판매 중지 처리하지 않기 위해서).
     */
    List<SsgParsedItem> fetchCategoryPages(SnackSsgCategory category) {
        List<SsgParsedItem> all = new ArrayList<>();
        Set<String> seenIds = new LinkedHashSet<>();
        boolean apiMode = true;
        for (int page = 1; page <= MAX_PAGES; page++) {
            List<SsgParsedItem> items;
            if (page == 1) {
                items = parseApiPageOrNull(category);
                if (items == null) {
                    apiMode = false;
                    String html = getHtmlPage(category);
                    items = parser.parse(html);
                    if (items.isEmpty()) {
                        throw new UncheckedIOException(new IOException(
                                "SSG 목록에서 상품을 찾지 못했습니다(" + category.getLabel() + ", 응답 " + html.length() + "자)."));
                    }
                }
            } else {
                pause();
                String body = postCategoryItemPage(category, page);
                requireApiSuccess(body, category, page);
                items = parser.parse(body);
            }
            if (items.isEmpty()) {
                break;
            }
            int added = 0;
            for (SsgParsedItem item : items) {
                item.setCategory(category);
                if (seenIds.add(item.getSsgItemId())) {
                    all.add(item);
                    added++;
                }
            }
            if (added == 0 || !apiMode) {
                break;
            }
        }
        return all;
    }

    /** API 1페이지 결과. 요청 실패·비정상 응답·상품 0건이면 null(HTML 대체). */
    private List<SsgParsedItem> parseApiPageOrNull(SnackSsgCategory category) {
        try {
            String body = postCategoryItemPage(category, 1);
            requireApiSuccess(body, category, 1);
            List<SsgParsedItem> items = parser.parse(body);
            return items.isEmpty() ? null : items;
        } catch (UncheckedIOException e) {
            return null;
        }
    }

    static void requireApiSuccess(String body, SnackSsgCategory category, int page) {
        Matcher m = RESULT_CODE.matcher(body == null ? "" : body);
        String code = m.find() ? m.group(1) : null;
        if (!"200".equals(code)) {
            throw new UncheckedIOException(new IOException(
                    "SSG 목록 API 오류(" + category.getLabel() + " " + page + "페이지, resultCode=" + code + ")."));
        }
    }

    String postCategoryItemPage(SnackSsgCategory category, int page) {
        String ts = AppTime.nowKstZoned().format(API_TS);
        String body = "{\"common\":{\"viewSiteNo\":\"" + VIEW_SITE_NO + "\",\"ts\":\"" + ts + "\"},"
                + "\"params\":{\"dispCtgId\":\"" + category.getDispCtgId() + "\",\"siteNo\":\"" + VIEW_SITE_NO + "\","
                + "\"itemImgSize\":\"500\",\"page\":\"" + page + "\"}}";
        HttpRequest request = HttpRequest.newBuilder(URI.create(CATEGORY_ITEM_API))
                .timeout(Duration.ofSeconds(20))
                .header("User-Agent", USER_AGENT)
                .header("Accept", "application/json, text/plain, */*")
                .header("Content-Type", "application/json; charset=utf-8")
                .header("Origin", "https://m.ssg.com")
                .header("Referer", "https://m.ssg.com/")
                .POST(HttpRequest.BodyPublishers.ofString(body, StandardCharsets.UTF_8))
                .build();
        return send(request);
    }

    void pause() {
        try {
            Thread.sleep(PAGE_DELAY_MS);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new IllegalStateException("SSG 요청이 중단되었습니다", e);
        }
    }

    byte[] getBytes(String url) throws IOException, InterruptedException {
        HttpRequest request = HttpRequest.newBuilder(URI.create(url))
                .timeout(Duration.ofSeconds(20))
                .header("User-Agent", USER_AGENT)
                .GET()
                .build();
        HttpResponse<byte[]> response = httpClient.send(request, HttpResponse.BodyHandlers.ofByteArray());
        if (response.statusCode() < 200 || response.statusCode() >= 300) {
            throw new IOException("SSG image HTTP " + response.statusCode());
        }
        return response.body();
    }

    String getHtmlPage(SnackSsgCategory category) {
        return send(browserGet(category.themeUrl() + "&" + PAGE_PARAM + "=1"));
    }

    private String send(HttpRequest request) {
        try {
            HttpResponse<String> response = httpClient.send(request,
                    HttpResponse.BodyHandlers.ofString(StandardCharsets.UTF_8));
            if (response.statusCode() < 200 || response.statusCode() >= 300) {
                throw new IOException(ssgHttpError(response.statusCode()));
            }
            return response.body() != null ? response.body() : "";
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new IllegalStateException("SSG 요청이 중단되었습니다", e);
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }

    private static HttpRequest browserGet(String url) {
        return HttpRequest.newBuilder(URI.create(url))
                .timeout(Duration.ofSeconds(20))
                .header("User-Agent", USER_AGENT)
                .header("Accept", "text/html,application/xhtml+xml,application/xml;q=0.9,*/*;q=0.8")
                .header("Accept-Language", "ko-KR,ko;q=0.9,en-US;q=0.8,en;q=0.7")
                .GET()
                .build();
    }

    private static String ssgHttpError(int status) {
        if (status == 403) {
            return "SSG가 목록 페이지 요청을 차단했습니다. 모바일 테마 주소로 재시도하거나 잠시 후 다시 눌러 주세요.";
        }
        return "SSG HTTP " + status;
    }
}
