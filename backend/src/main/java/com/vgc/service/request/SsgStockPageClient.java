package com.vgc.service.request;

import com.vgc.entity.SnackSsgCategory;
import com.vgc.util.AppTime;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Component;

import java.io.IOException;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.time.format.DateTimeFormatter;

/**
 * 재고 확인용 SSG 조회(앱 상품 API, 카테고리 테마 목록). User-Agent·timeout 은 {@link SsgSnackCatalogClient} 와 같다.
 * HTTP 상태와 본문을 그대로 돌려주고, 판정은 {@link SsgItemStockParser} 가 한다.
 */
@Component
public class SsgStockPageClient {

    public record Page(int status, String body) {
        public boolean ok() {
            return status >= 200 && status < 300;
        }
    }

    static final String APP_ITEM_VIEW_URL = "https://m.apps.ssg.com/appApi/itemView.ssg";
    /** m.ssg.com 테마 목록과 같은 표시 사이트(SSG.COM). 실제 판매 사이트·영업점은 응답이 정한다. */
    static final String VIEW_SITE_NO = "6005";
    private static final DateTimeFormatter APP_TS = DateTimeFormatter.ofPattern("yyyyMMddHHmmss");

    private final HttpClient httpClient;

    @Autowired
    public SsgStockPageClient() {
        this(HttpClient.newBuilder()
                .version(HttpClient.Version.HTTP_1_1)
                .connectTimeout(Duration.ofSeconds(5))
                .followRedirects(HttpClient.Redirect.NORMAL)
                .build());
    }

    SsgStockPageClient(HttpClient httpClient) {
        this.httpClient = httpClient;
    }

    /** 카테고리 테마 목록 1페이지(상위 약 40개). 각 상품 객체에 soldOutMessage 가 들어 있다. */
    public Page fetchCategoryListing(SnackSsgCategory category) throws IOException, InterruptedException {
        return get(category.themeUrl() + "&" + SsgSnackCatalogClient.PAGE_PARAM + "=1");
    }

    /**
     * SSG 모바일 웹이 쓰는 앱 상품 API. 상품 상세 HTML(itemView.ssg)은 서버 IP 에서 Akamai 403 이지만
     * 이 API 는 쿠키 없이 200 JSON 을 준다(2026-12-01 실측). 본문 형식은 m.ssg.com JS 번들의 fetchItemView 와 같다.
     */
    public Page fetchAppItemView(String ssgItemId) throws IOException, InterruptedException {
        String ts = AppTime.nowKstZoned().format(APP_TS);
        String body = "{\"common\":{\"apl_ver\":\"4.1.0\",\"dispDvicDivCd\":\"30\",\"instl_dvcd\":\"30\","
                + "\"mobil_app_no\":\"12\",\"os_cd\":\"20\",\"ts\":\"" + ts + "\",\"viewSiteNo\":\"" + VIEW_SITE_NO + "\"},"
                + "\"params\":{\"itemId\":\"" + digitsOnly(ssgItemId) + "\",\"dispSiteNo\":\"" + VIEW_SITE_NO + "\","
                + "\"siteNo\":\"" + VIEW_SITE_NO + "\"}}";
        HttpRequest request = HttpRequest.newBuilder(URI.create(APP_ITEM_VIEW_URL))
                .timeout(Duration.ofSeconds(20))
                .header("User-Agent", SsgSnackCatalogClient.USER_AGENT)
                .header("Accept", "application/json, text/plain, */*")
                .header("Content-Type", "application/json; charset=utf-8")
                .POST(HttpRequest.BodyPublishers.ofString(body, StandardCharsets.UTF_8))
                .build();
        return send(request);
    }

    static String digitsOnly(String value) {
        return value == null ? "" : value.replaceAll("[^0-9]", "");
    }

    private Page get(String url) throws IOException, InterruptedException {
        HttpRequest request = HttpRequest.newBuilder(URI.create(url))
                .timeout(Duration.ofSeconds(20))
                .header("User-Agent", SsgSnackCatalogClient.USER_AGENT)
                .header("Accept", "text/html,application/xhtml+xml,application/xml;q=0.9,*/*;q=0.8")
                .header("Accept-Language", "ko-KR,ko;q=0.9,en-US;q=0.8,en;q=0.7")
                .GET()
                .build();
        return send(request);
    }

    private Page send(HttpRequest request) throws IOException, InterruptedException {
        HttpResponse<String> response = httpClient.send(request,
                HttpResponse.BodyHandlers.ofString(StandardCharsets.UTF_8));
        return new Page(response.statusCode(), response.body() == null ? "" : response.body());
    }
}
