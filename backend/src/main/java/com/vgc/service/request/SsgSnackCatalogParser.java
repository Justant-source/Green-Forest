package com.vgc.service.request;

import org.springframework.stereotype.Component;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

@Component
public class SsgSnackCatalogParser {

    private static final String ORIGIN = "https://www.ssg.com";
    private static final Pattern ITEM_ID = Pattern.compile("\"itemId\"\\s*:\\s*\"?(\\d+)\"?");
    private static final Pattern ITEM_NM = stringField("itemNm");
    private static final Pattern ITEM_NAME = stringField("itemName");
    private static final Pattern ITEM_IMG_URL = stringField("itemImgUrl");
    private static final Pattern IMG_URL = stringField("imgUrl");
    private static final Pattern ITEM_IMG = stringField("itemImg");
    /** frontapi 목록: soldOutYn=Y(일시품절), stoppedSellingYn=Y(판매중지). */
    private static final Pattern SOLD_OUT_YN = stringField("soldOutYn");
    private static final Pattern STOPPED_SELLING_YN = stringField("stoppedSellingYn");
    /** m.ssg.com 테마 HTML: soldOutMessage 가 비어 있지 않으면 품절. */
    private static final Pattern SOLD_OUT_MESSAGE = stringField("soldOutMessage");

    /** frontapi 목록: shppTypeTxt="쓱-배송"(이마트 주간배송), shppTypeCd="10". */
    private static final Pattern SHPP_TYPE_TXT = stringField("shppTypeTxt");
    private static final Pattern SHPP_TYPE_CD = stringField("shppTypeCd");
    /** m.ssg.com 테마 HTML: itemFeatureList 에 {"type":"주간배송"} 이 있으면 쓱 주간배송. */
    private static final Pattern FEATURE_LIST = Pattern.compile("\"itemFeatureList\"\\s*:\\s*\\[([^\\]]*)\\]");
    static final String WEEKDAY_SITE_NO = "6001";

    public List<SsgParsedItem> parse(String html) {
        if (html == null || html.isBlank()) {
            return List.of();
        }
        Map<String, SsgParsedItem> byId = new LinkedHashMap<>();
        List<int[]> idSpans = new ArrayList<>();
        List<String> idValues = new ArrayList<>();
        Matcher idMatcher = ITEM_ID.matcher(html);
        while (idMatcher.find()) {
            idSpans.add(new int[]{idMatcher.start(), idMatcher.end()});
            idValues.add(idMatcher.group(1));
        }
        for (int n = 0; n < idSpans.size(); n++) {
            String itemId = idValues.get(n);
            if (byId.containsKey(itemId)) {
                continue;
            }
            int idStart = idSpans.get(n)[0];
            int idEnd = idSpans.get(n)[1];
            String object = objectAround(html, idStart, idEnd);
            String name = firstNonBlank(firstField(ITEM_NM, object), firstField(ITEM_NAME, object));
            if (name == null || name.isBlank()) {
                continue;
            }
            String image = firstNonBlank(
                    firstField(ITEM_IMG_URL, object),
                    firstField(IMG_URL, object),
                    firstField(ITEM_IMG, object));
            String ssgUrl = itemViewUrl(itemId);
            SsgParsedItem parsed = new SsgParsedItem(itemId, name, ssgUrl, absolutizeNullable(image));
            // 판매 상태 필드는 중첩 객체 뒤에 있어 objectAround 범위 밖일 수 있다. 다음 다른 상품의 itemId 까지 본다.
            int regionEnd = html.length();
            for (int k = n + 1; k < idSpans.size(); k++) {
                if (!idValues.get(k).equals(itemId)) {
                    regionEnd = idSpans.get(k)[0];
                    break;
                }
            }
            String region = html.substring(idStart, regionEnd);
            if (!isWeekdayDelivery(region)) {
                continue;
            }
            parsed.setSoldOut(soldOut(region));
            byId.put(itemId, parsed);
        }
        return new ArrayList<>(byId.values());
    }

    /** 쓱 주간배송 상품인지. 배송 유형 필드가 없으면 판단 불가라 true(유지). 택배 등 다른 유형이면 false. */
    static boolean isWeekdayDelivery(String region) {
        String txt = firstField(SHPP_TYPE_TXT, region);
        if (txt != null && !txt.isBlank()) {
            return txt.contains("쓱");
        }
        String cd = firstField(SHPP_TYPE_CD, region);
        if (cd != null && !cd.isBlank()) {
            return "10".equals(cd);
        }
        Matcher feature = FEATURE_LIST.matcher(region);
        if (feature.find()) {
            return feature.group(1).contains("주간배송");
        }
        return true;
    }

    static Boolean soldOut(String region) {
        String soldOutYn = firstField(SOLD_OUT_YN, region);
        String stoppedYn = firstField(STOPPED_SELLING_YN, region);
        if (soldOutYn != null || stoppedYn != null) {
            return "Y".equalsIgnoreCase(soldOutYn) || "Y".equalsIgnoreCase(stoppedYn);
        }
        String message = firstField(SOLD_OUT_MESSAGE, region);
        if (message != null) {
            return !message.isBlank();
        }
        return null;
    }

    private static Pattern stringField(String key) {
        return Pattern.compile("\"" + key + "\"\\s*:\\s*\"((?:\\\\.|[^\"\\\\])*)\"");
    }

    private static String objectAround(String html, int idStart, int idEnd) {
        int braceStart = html.lastIndexOf('{', idStart);
        int braceEnd = html.indexOf('}', idEnd);
        if (braceStart >= 0 && braceEnd > braceStart) {
            return html.substring(braceStart, braceEnd + 1);
        }
        int start = Math.max(0, idStart - 200);
        int end = Math.min(html.length(), idEnd + 400);
        return html.substring(start, end);
    }

    private static String firstField(Pattern pattern, String window) {
        Matcher matcher = pattern.matcher(window);
        return matcher.find() ? unescapeJson(matcher.group(1)) : null;
    }

    private static String firstNonBlank(String... values) {
        for (String value : values) {
            if (value != null && !value.isBlank()) {
                return value;
            }
        }
        return null;
    }

    private static String absolutizeNullable(String url) {
        if (url == null || url.isBlank()) {
            return null;
        }
        return absolutize(url);
    }

    static String itemViewUrl(String itemId) {
        return ORIGIN + "/item/itemView.ssg?itemId=" + itemId + "&siteNo=" + WEEKDAY_SITE_NO;
    }

    private static String absolutize(String url) {
        String trimmed = url.trim();
        if (trimmed.startsWith("http://") || trimmed.startsWith("https://")) {
            return trimmed;
        }
        if (trimmed.startsWith("//")) {
            return "https:" + trimmed;
        }
        if (!trimmed.startsWith("/")) {
            return ORIGIN + "/" + trimmed;
        }
        return ORIGIN + trimmed;
    }

    private static String unescapeJson(String raw) {
        StringBuilder out = new StringBuilder(raw.length());
        for (int i = 0; i < raw.length(); i++) {
            char c = raw.charAt(i);
            if (c != '\\' || i + 1 >= raw.length()) {
                out.append(c);
                continue;
            }
            char n = raw.charAt(++i);
            switch (n) {
                case '"':
                case '\\':
                case '/':
                    out.append(n);
                    break;
                case 'n':
                    out.append('\n');
                    break;
                case 't':
                    out.append('\t');
                    break;
                case 'u':
                    if (i + 4 < raw.length()) {
                        String hex = raw.substring(i + 1, i + 5);
                        try {
                            out.append((char) Integer.parseInt(hex, 16));
                            i += 4;
                            break;
                        } catch (NumberFormatException ignored) {
                            // fall through to append u
                        }
                    }
                    out.append(n);
                    break;
                default:
                    out.append(n);
                    break;
            }
        }
        return out.toString();
    }
}
