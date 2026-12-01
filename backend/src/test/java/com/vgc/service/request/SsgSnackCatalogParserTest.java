package com.vgc.service.request;

import org.junit.jupiter.api.Test;

import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

class SsgSnackCatalogParserTest {

    private final SsgSnackCatalogParser parser = new SsgSnackCatalogParser();

    @Test
    void 샘플에서_상품_2건을_파싱한다() throws Exception {
        String html;
        try (InputStream in = getClass().getClassLoader().getResourceAsStream("ssg/snack-category-sample.html")) {
            assertThat(in).isNotNull();
            html = new String(in.readAllBytes(), StandardCharsets.UTF_8);
        }

        List<SsgParsedItem> items = parser.parse(html);

        assertThat(items).hasSize(2);
        assertThat(items.get(0).getSsgItemId()).isEqualTo("1000018629198");
        assertThat(items.get(0).getName()).isEqualTo("농심 자갈치90g");
        assertThat(items.get(0).getSsgUrl())
                .isEqualTo("https://www.ssg.com/item/itemView.ssg?itemId=1000018629198&siteNo=6001");
        assertThat(items.get(0).getImageUrl())
                .isEqualTo("https://item.ssgcdn.com/98/91/86/item/1000018629198_i1_1200.jpg");
        assertThat(SnackHideRules.matches(items.get(0).getName())).isFalse();

        assertThat(items.get(1).getSsgItemId()).isEqualTo("100002");
        assertThat(items.get(1).getName()).isEqualTo("하겐다즈 아이스크림");
        assertThat(items.get(1).getSsgUrl())
                .isEqualTo("https://www.ssg.com/item/itemView.ssg?itemId=100002&siteNo=6001");
    }

    @Test
    void API_목록의_품절과_판매중지를_읽는다() {
        String json = "{\"data\":{\"dataList\":["
                + "{\"item\":{\"itemId\":\"1\",\"itemNm\":\"판매중\",\"priceInfo\":{\"a\":1},"
                + "\"soldOutYn\":\"N\",\"stoppedSellingYn\":\"N\"}},"
                + "{\"item\":{\"itemId\":\"2\",\"itemNm\":\"일시품절\",\"priceInfo\":{\"a\":1},"
                + "\"soldOutYn\":\"Y\",\"stoppedSellingYn\":\"N\"}},"
                + "{\"item\":{\"itemId\":\"3\",\"itemNm\":\"판매중지\","
                + "\"soldOutYn\":\"N\",\"stoppedSellingYn\":\"Y\"}}]}}";
        List<SsgParsedItem> items = parser.parse(json);
        assertThat(items).extracting(SsgParsedItem::getSoldOut).containsExactly(false, true, true);
    }

    @Test
    void HTML_목록은_soldOutMessage로_품절을_읽고_필드가_없으면_null() {
        String html = "{\"itemId\":\"1\",\"itemName\":\"판매중\",\"festa\":{\"code\":null},\"soldOutMessage\":\"\"}"
                + "{\"itemId\":\"2\",\"itemName\":\"품절\",\"soldOutMessage\":\"품절\"}"
                + "{\"itemId\":\"3\",\"itemName\":\"모름\"}";
        List<SsgParsedItem> items = parser.parse(html);
        assertThat(items).extracting(SsgParsedItem::getSoldOut).containsExactly(false, true, null);
    }

    @Test
    void 빈_html은_빈_리스트() {
        assertThat(parser.parse("")).isEmpty();
        assertThat(parser.parse("   ")).isEmpty();
        assertThat(parser.parse(null)).isEmpty();
        assertThat(parser.parse("<html></html>")).isEmpty();
    }

    @Test
    void 모바일_itemName_필드도_파싱한다() {
        String html = "{\"itemId\":\"1000036235321\",\"itemName\":\"예감 치즈그라탕 204g\","
                + "\"itemUrl\":\"https://m.ssg.com/item/itemView.ssg?itemId=1000036235321\","
                + "\"itemImgUrl\":\"https://sitem.ssgcdn.com/x.jpg\"}";
        List<SsgParsedItem> items = parser.parse(html);
        assertThat(items).hasSize(1);
        assertThat(items.get(0).getName()).isEqualTo("예감 치즈그라탕 204g");
        assertThat(items.get(0).getSsgUrl())
                .isEqualTo("https://www.ssg.com/item/itemView.ssg?itemId=1000036235321&siteNo=6001");
        assertThat(items.get(0).getImageUrl()).isEqualTo("https://sitem.ssgcdn.com/x.jpg");
    }

    @Test
    void json_유니코드_앰퍼샌드는_itemId_상품페이지로_정규화한다() {
        String html = "{\"itemId\":\"1000036235321\",\"itemName\":\"예감\","
                + "\"itemUrl\":\"https://m.ssg.com/item/itemView.ssg?itemId=1000036235321\\u0026siteNo=6001\\u0026salestrNo=2037\"}";
        List<SsgParsedItem> items = parser.parse(html);
        assertThat(items).hasSize(1);
        assertThat(items.get(0).getSsgUrl())
                .isEqualTo("https://www.ssg.com/item/itemView.ssg?itemId=1000036235321&siteNo=6001");
    }

    @Test
    void itemId_없는_블록은_건너뛴다() {
        String html = "{\"itemNm\":\"없는거\",\"itemLnkd\":\"/x\"}";
        assertThat(parser.parse(html)).isEmpty();
    }

    @Test
    void API_쓱배송이_아닌_상품은_제외한다() {
        String html = "{\"item\":{\"itemId\":\"1\",\"itemNm\":\"주간\",\"shppTypeCd\":\"10\",\"shppTypeTxt\":\"쓱-배송\"}},"
                + "{\"item\":{\"itemId\":\"2\",\"itemNm\":\"택배\",\"shppTypeCd\":\"20\",\"shppTypeTxt\":\"택배배송\"}},"
                + "{\"item\":{\"itemId\":\"3\",\"itemNm\":\"유형없음\"}}";
        assertThat(parser.parse(html)).extracting(SsgParsedItem::getSsgItemId).containsExactly("1", "3");
    }

    @Test
    void HTML_itemFeatureList에_주간배송이_없으면_제외한다() {
        String html = "{\"itemId\":\"1\",\"itemNm\":\"주간\",\"itemFeatureList\":[{\"type\":\"주간배송\",\"text\":\"주간배송\"}]},"
                + "{\"itemId\":\"2\",\"itemNm\":\"택배\",\"itemFeatureList\":[{\"type\":\"배송비\",\"text\":\"무료배송\"}]}";
        assertThat(parser.parse(html)).extracting(SsgParsedItem::getSsgItemId).containsExactly("1");
    }
}
