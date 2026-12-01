package com.vgc.service.request;

import com.vgc.entity.SnackSsgCategory;
import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class SsgSnackCatalogClientTest {

    private static String apiPage(String... ids) {
        StringBuilder sb = new StringBuilder("{\"resultCode\":\"200\",\"data\":{\"dataList\":[");
        for (int i = 0; i < ids.length; i++) {
            if (i > 0) {
                sb.append(',');
            }
            sb.append("{\"item\":{\"itemId\":\"").append(ids[i]).append("\",\"itemNm\":\"상품").append(ids[i])
                    .append("\",\"itemImgUrl\":\"https://sitem.ssgcdn.com/").append(ids[i]).append(".jpg\"}}");
        }
        return sb.append("]}}").toString();
    }

    private static final String EMPTY_API = "{\"resultCode\":\"200\",\"data\":{\"dataList\":[]}}";
    private static final String HTML_PAGE =
            "<script>{\"itemId\":\"9001\",\"itemName\":\"HTML상품\",\"itemImgUrl\":\"https://x/9001.jpg\"}</script>";

    /** 네트워크 대신 페이지별 응답을 돌려주는 테스트용 client. */
    private static class FakeClient extends SsgSnackCatalogClient {
        final Map<Integer, Object> apiPages;
        final List<Integer> requestedPages = new ArrayList<>();
        int htmlCalls;

        FakeClient(Map<Integer, Object> apiPages) {
            super(new SsgSnackCatalogParser(), null);
            this.apiPages = apiPages;
        }

        @Override
        String postCategoryItemPage(SnackSsgCategory category, int page) {
            requestedPages.add(page);
            Object v = apiPages.getOrDefault(page, EMPTY_API);
            if (v instanceof RuntimeException e) {
                throw e;
            }
            return (String) v;
        }

        @Override
        String getHtmlPage(SnackSsgCategory category) {
            htmlCalls++;
            return HTML_PAGE;
        }

        @Override
        void pause() {
        }
    }

    @Test
    void API로_마지막_페이지까지_읽는다() {
        FakeClient client = new FakeClient(Map.of(
                1, apiPage("1", "2"),
                2, apiPage("3", "4"),
                3, apiPage("5")));

        List<SsgParsedItem> items = client.fetchCategoryPages(SnackSsgCategory.SNACK);

        assertThat(items).extracting(SsgParsedItem::getSsgItemId).containsExactly("1", "2", "3", "4", "5");
        assertThat(items).allMatch(i -> i.getCategory() == SnackSsgCategory.SNACK);
        assertThat(client.requestedPages).containsExactly(1, 2, 3, 4);
        assertThat(client.htmlCalls).isZero();
    }

    @Test
    void 같은_페이지가_반복되면_멈춘다() {
        FakeClient client = new FakeClient(Map.of(
                1, apiPage("1", "2"),
                2, apiPage("1", "2")));

        List<SsgParsedItem> items = client.fetchCategoryPages(SnackSsgCategory.SNACK);

        assertThat(items).hasSize(2);
        assertThat(client.requestedPages).containsExactly(1, 2);
    }

    @Test
    void API_1페이지가_실패하면_HTML_1페이지로_대신한다() {
        FakeClient client = new FakeClient(Map.of(
                1, new UncheckedIOException(new IOException("SSG HTTP 500"))));

        List<SsgParsedItem> items = client.fetchCategoryPages(SnackSsgCategory.COOKIE);

        assertThat(items).extracting(SsgParsedItem::getSsgItemId).containsExactly("9001");
        assertThat(client.htmlCalls).isEqualTo(1);
        assertThat(client.requestedPages).containsExactly(1);
    }

    @Test
    void API_resultCode가_200이_아니면_HTML로_대신한다() {
        FakeClient client = new FakeClient(Map.of(
                1, "{\"resultCode\":\"400\",\"resultDtlMsg\":\"유효하지 않은 브랜드입니다\",\"data\":null}"));

        List<SsgParsedItem> items = client.fetchCategoryPages(SnackSsgCategory.COOKIE);

        assertThat(items).extracting(SsgParsedItem::getSsgItemId).containsExactly("9001");
    }

    @Test
    void 중간_페이지가_실패하면_카테고리_전체를_실패로_던진다() {
        FakeClient client = new FakeClient(Map.of(
                1, apiPage("1", "2"),
                2, new UncheckedIOException(new IOException("SSG HTTP 403"))));

        assertThatThrownBy(() -> client.fetchCategoryPages(SnackSsgCategory.SNACK))
                .isInstanceOf(UncheckedIOException.class);
    }

    @Test
    void API와_HTML_모두_상품이_없으면_원인과_함께_던진다() {
        FakeClient client = new FakeClient(Map.of(1, EMPTY_API)) {
            @Override
            String getHtmlPage(SnackSsgCategory category) {
                return "<html>blocked</html>";
            }
        };

        assertThatThrownBy(() -> client.fetchCategoryPages(SnackSsgCategory.SNACK))
                .isInstanceOf(UncheckedIOException.class)
                .hasMessageContaining("스낵/과자");
    }
}
