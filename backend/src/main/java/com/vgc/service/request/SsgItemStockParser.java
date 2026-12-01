package com.vgc.service.request;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.vgc.entity.SnackStockStatus;
import org.springframework.stereotype.Component;

import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * SSG 응답에서 판매 상태를 판정한다(순수 함수). 앱 상품 API({@link #parseAppItemView})가 1순위,
 * 카테고리 테마 목록 HTML({@link #parse})이 대체 경로다.
 *
 * <p>목록 HTML 근거(2026-12-01 실측, m.ssg.com 카테고리 테마 페이지의 상품 객체):
 * <ul>
 *   <li>판매중: {@code "soldOutMessage":""}, {@code "isDisableCartButton":false}</li>
 *   <li>품절: {@code "soldOutMessage":"품절"}, {@code "isDisableCartButton":true}</li>
 * </ul>
 * soldOutMessage 가 비어 있지 않으면(품절/일시품절/판매종료 등 문구 무관) SOLD_OUT.
 * 두 필드 모두 없으면 UNKNOWN. 판정은 비로그인 기본 배송지(기본 영업점) 기준이다.
 */
@Component
public class SsgItemStockParser {

    private static final Pattern ANY_ITEM_ID = Pattern.compile("\"itemId\"\\s*:\\s*\"");
    private static final Pattern SOLD_OUT_MESSAGE =
            Pattern.compile("\"soldOutMessage\"\\s*:\\s*(null|\"((?:\\\\.|[^\"\\\\])*)\")");
    private static final Pattern DISABLE_CART =
            Pattern.compile("\"isDisableCartButton\"\\s*:\\s*(true|false)");
    private static final int MAX_WINDOW = 8000;
    private static final ObjectMapper OBJECT_MAPPER = new ObjectMapper();

    public SnackStockStatus parse(String html, String ssgItemId) {
        if (html == null || html.isBlank() || ssgItemId == null || ssgItemId.isBlank()) {
            return SnackStockStatus.UNKNOWN;
        }
        Pattern anchor = Pattern.compile("\"itemId\"\\s*:\\s*\"" + Pattern.quote(ssgItemId) + "\"");
        Matcher matcher = anchor.matcher(html);
        while (matcher.find()) {
            String window = windowAfter(html, matcher.end());
            SnackStockStatus status = judge(window);
            if (status != SnackStockStatus.UNKNOWN) {
                return status;
            }
        }
        return SnackStockStatus.UNKNOWN;
    }

    /** 앱 상품 API 판정 결과. error 는 판정 불가 사유(정상 판정이면 null). */
    public record AppItemVerdict(SnackStockStatus status, String salestrNm, String error) {
    }

    /**
     * m.apps.ssg.com/appApi/itemView.ssg 응답(JSON) 판정.
     *
     * <p>근거(2026-12-01 실측): 품절 상품은 {@code itemBuyInfo.soldOut:"Y"}, {@code buy:"N"}, {@code cart:"N"},
     * {@code usablInvQty:"0"}. 판매중은 {@code soldOut:"N"}, {@code buy:"Y"}, {@code cart:"Y"}.
     * 없는 itemId 는 {@code res_code:"602"}. 재고는 응답의 salestrNo(비로그인 기본 영업점) 기준이다.
     */
    public AppItemVerdict parseAppItemView(String json) {
        if (json == null || json.isBlank()) {
            return new AppItemVerdict(SnackStockStatus.UNKNOWN, null, "SSG 상품 API 응답이 비어 있습니다.");
        }
        JsonNode root;
        try {
            root = OBJECT_MAPPER.readTree(json);
        } catch (JsonProcessingException e) {
            return new AppItemVerdict(SnackStockStatus.UNKNOWN, null, "SSG 상품 API 응답이 JSON 이 아닙니다.");
        }
        String resCode = root.path("res_code").asText("");
        if (!"200".equals(resCode)) {
            return new AppItemVerdict(SnackStockStatus.UNKNOWN, null,
                    "SSG 상품 API res_code " + resCode + " " + root.path("res_message").asText(""));
        }
        JsonNode item = root.path("data").path("item");
        JsonNode buyInfo = item.path("itemBuyInfo");
        String salestrNm = item.path("salestrNm").isTextual() ? item.path("salestrNm").asText() : null;
        String soldOut = buyInfo.path("soldOut").asText("");
        String unitSoldOut = buyInfo.path("unitSoldOut").asText("");
        if ("Y".equals(soldOut) || "Y".equals(unitSoldOut)) {
            return new AppItemVerdict(SnackStockStatus.SOLD_OUT, salestrNm, null);
        }
        boolean purchasable = "Y".equals(buyInfo.path("buy").asText("")) || "Y".equals(buyInfo.path("cart").asText(""));
        if ("N".equals(soldOut) && purchasable) {
            return new AppItemVerdict(SnackStockStatus.IN_STOCK, salestrNm, null);
        }
        if ("N".equals(soldOut)) {
            return new AppItemVerdict(SnackStockStatus.UNKNOWN, salestrNm,
                    "품절 표시는 없지만 구매·장바구니 버튼이 비활성입니다.");
        }
        return new AppItemVerdict(SnackStockStatus.UNKNOWN, salestrNm, "SSG 상품 API 에 판매 상태 필드가 없습니다.");
    }

    /** 다음 상품의 itemId 직전까지(최대 MAX_WINDOW 자)를 같은 상품 객체로 본다. */
    private static String windowAfter(String html, int from) {
        int limit = Math.min(html.length(), from + MAX_WINDOW);
        Matcher next = ANY_ITEM_ID.matcher(html);
        next.region(from, limit);
        int end = next.find() ? next.start() : limit;
        return html.substring(from, end);
    }

    private static SnackStockStatus judge(String window) {
        Matcher soldOut = SOLD_OUT_MESSAGE.matcher(window);
        Matcher disableCart = DISABLE_CART.matcher(window);
        boolean hasSoldOut = soldOut.find();
        boolean hasDisableCart = disableCart.find();
        if (hasSoldOut && soldOut.group(2) != null && !soldOut.group(2).isBlank()) {
            return SnackStockStatus.SOLD_OUT;
        }
        if (hasDisableCart && "true".equals(disableCart.group(1))) {
            return SnackStockStatus.SOLD_OUT;
        }
        if (hasSoldOut && hasDisableCart) {
            return SnackStockStatus.IN_STOCK;
        }
        return SnackStockStatus.UNKNOWN;
    }
}
