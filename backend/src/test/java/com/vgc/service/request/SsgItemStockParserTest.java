package com.vgc.service.request;

import com.vgc.entity.SnackStockStatus;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.io.InputStream;
import java.nio.charset.StandardCharsets;

import static org.assertj.core.api.Assertions.assertThat;

class SsgItemStockParserTest {

    private final SsgItemStockParser parser = new SsgItemStockParser();
    private String listing;

    @BeforeEach
    void setUp() throws Exception {
        try (InputStream in = getClass().getClassLoader()
                .getResourceAsStream("ssg/item-stock-listing-sample.html")) {
            assertThat(in).isNotNull();
            listing = new String(in.readAllBytes(), StandardCharsets.UTF_8);
        }
    }

    @Test
    void 실측_목록에서_판매중_상품은_IN_STOCK() {
        assertThat(parser.parse(listing, "1000029492527")).isEqualTo(SnackStockStatus.IN_STOCK);
    }

    @Test
    void 실측_목록에서_품절_문구가_있으면_SOLD_OUT() {
        assertThat(parser.parse(listing, "1000704367252")).isEqualTo(SnackStockStatus.SOLD_OUT);
    }

    @Test
    void 목록에_없는_상품은_UNKNOWN() {
        assertThat(parser.parse(listing, "1000845199262")).isEqualTo(SnackStockStatus.UNKNOWN);
    }

    @Test
    void 품절_문구가_일시품절이어도_SOLD_OUT() {
        String html = "{\"itemId\":\"111\",\"soldOutMessage\":\"일시품절\",\"isDisableCartButton\":false}";
        assertThat(parser.parse(html, "111")).isEqualTo(SnackStockStatus.SOLD_OUT);
    }

    @Test
    void 장바구니_비활성이면_문구가_비어도_SOLD_OUT() {
        String html = "{\"itemId\":\"111\",\"soldOutMessage\":\"\",\"isDisableCartButton\":true}";
        assertThat(parser.parse(html, "111")).isEqualTo(SnackStockStatus.SOLD_OUT);
    }

    @Test
    void 다음_상품의_필드를_빌려_판정하지_않는다() {
        String html = "{\"itemId\":\"111\",\"itemName\":\"a\"},"
                + "{\"itemId\":\"222\",\"soldOutMessage\":\"품절\",\"isDisableCartButton\":true}";
        assertThat(parser.parse(html, "111")).isEqualTo(SnackStockStatus.UNKNOWN);
        assertThat(parser.parse(html, "222")).isEqualTo(SnackStockStatus.SOLD_OUT);
    }

    @Test
    void 실측_앱_API_품절_응답은_SOLD_OUT() throws Exception {
        SsgItemStockParser.AppItemVerdict v = parser.parseAppItemView(resource("ssg/app-item-view-soldout.json"));
        assertThat(v.status()).isEqualTo(SnackStockStatus.SOLD_OUT);
        assertThat(v.salestrNm()).isEqualTo("월계점");
        assertThat(v.error()).isNull();
    }

    @Test
    void 실측_앱_API_판매중_응답은_IN_STOCK() throws Exception {
        SsgItemStockParser.AppItemVerdict v = parser.parseAppItemView(resource("ssg/app-item-view-instock.json"));
        assertThat(v.status()).isEqualTo(SnackStockStatus.IN_STOCK);
        assertThat(v.error()).isNull();
    }

    @Test
    void 앱_API_오류코드나_비JSON은_UNKNOWN과_사유() {
        SsgItemStockParser.AppItemVerdict notFound = parser.parseAppItemView(
                "{\"cached\":false,\"method\":\"itemView\",\"res_code\":\"602\",\"res_message\":\"올바르지 않은 접근 경로입니다.\",\"data\":{}}");
        assertThat(notFound.status()).isEqualTo(SnackStockStatus.UNKNOWN);
        assertThat(notFound.error()).contains("602");
        assertThat(parser.parseAppItemView("<html>Access Denied</html>").status()).isEqualTo(SnackStockStatus.UNKNOWN);
        assertThat(parser.parseAppItemView(null).error()).isNotNull();
    }

    @Test
    void 앱_API_품절표시_없이_구매불가면_UNKNOWN() {
        String json = "{\"res_code\":\"200\",\"data\":{\"item\":{\"itemBuyInfo\":"
                + "{\"soldOut\":\"N\",\"unitSoldOut\":\"N\",\"buy\":\"N\",\"cart\":\"N\"}}}}";
        assertThat(parser.parseAppItemView(json).status()).isEqualTo(SnackStockStatus.UNKNOWN);
    }

    private String resource(String path) throws Exception {
        try (InputStream in = getClass().getClassLoader().getResourceAsStream(path)) {
            assertThat(in).isNotNull();
            return new String(in.readAllBytes(), StandardCharsets.UTF_8);
        }
    }

    @Test
    void 차단_페이지나_빈_입력은_UNKNOWN() {
        assertThat(parser.parse("<html><title>신세계적 쇼핑포털 SSG.COM</title></html>", "111"))
                .isEqualTo(SnackStockStatus.UNKNOWN);
        assertThat(parser.parse(null, "111")).isEqualTo(SnackStockStatus.UNKNOWN);
        assertThat(parser.parse(listing, null)).isEqualTo(SnackStockStatus.UNKNOWN);
    }
}
