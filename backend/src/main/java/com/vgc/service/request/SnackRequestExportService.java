package com.vgc.service.request;

import com.vgc.dto.request.SnackExportRow;
import com.vgc.entity.RequestStatus;
import com.vgc.entity.SnackCatalogItem;
import com.vgc.entity.SnackOrderBatch;
import com.vgc.entity.SnackRequest;
import com.vgc.entity.SnackStockStatus;
import com.vgc.entity.User;
import com.vgc.repository.SnackRequestRepository;
import com.vgc.util.AppTime;
import org.springframework.data.domain.PageRequest;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;

import java.nio.charset.StandardCharsets;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.Collection;
import java.util.EnumSet;
import java.util.List;

/** 관리자 간식 신청 내보내기(CSV/JSON). GET /api/admin/requests/snacks/export */
@Service
public class SnackRequestExportService {

    public static final int EXPORT_LIMIT = 5000;
    static final String CSV_HEADER = "requestId,status,catalogItemId,ssgItemId,itemName,quantity,userId,nickname,"
            + "createdAtKst,purchasedAtKst,rejectedAtKst,rejectReason,rejectNote,adminMemo,orderBatchId,"
            + "ssgOrderNo,stockStatus,ssgUrl";
    private static final byte[] UTF8_BOM = {(byte) 0xEF, (byte) 0xBB, (byte) 0xBF};
    private static final DateTimeFormatter KST_CELL = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm");
    private static final DateTimeFormatter FILE_STAMP = DateTimeFormatter.ofPattern("yyyyMMdd-HHmm");

    public enum Format { CSV, JSON }

    private final SnackRequestRepository snackRequestRepository;

    public SnackRequestExportService(SnackRequestRepository snackRequestRepository) {
        this.snackRequestRepository = snackRequestRepository;
    }

    /** status = PENDING(기본) | PURCHASED | REJECTED | ALL. 정규화된 대문자 값을 돌려준다. */
    public static String normalizeStatus(String status) {
        String s = status == null || status.isBlank() ? "PENDING" : status.trim().toUpperCase();
        switch (s) {
            case "PENDING", "PURCHASED", "REJECTED", "ALL":
                return s;
            default:
                throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "허용되지 않는 상태입니다.");
        }
    }

    public static Format parseFormat(String format) {
        String f = format == null || format.isBlank() ? "csv" : format.trim().toLowerCase();
        if ("csv".equals(f)) {
            return Format.CSV;
        }
        if ("json".equals(f)) {
            return Format.JSON;
        }
        throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "형식은 csv 또는 json 입니다.");
    }

    @Transactional(readOnly = true)
    public List<SnackRequest> load(String normalizedStatus) {
        Collection<RequestStatus> statuses = "ALL".equals(normalizedStatus)
                ? EnumSet.allOf(RequestStatus.class)
                : EnumSet.of(RequestStatus.valueOf(normalizedStatus));
        return snackRequestRepository.findByStatusesWithDetails(statuses, PageRequest.of(0, EXPORT_LIMIT));
    }

    @Transactional(readOnly = true)
    public byte[] exportCsv(String normalizedStatus) {
        return toCsv(load(normalizedStatus));
    }

    @Transactional(readOnly = true)
    public List<SnackExportRow> exportJson(String normalizedStatus) {
        return toJsonRows(load(normalizedStatus));
    }

    /** UTF-8 BOM + 헤더 + 행. 시각 열은 KST yyyy-MM-dd HH:mm. */
    public static byte[] toCsv(List<SnackRequest> rows) {
        StringBuilder sb = new StringBuilder();
        sb.append(CSV_HEADER).append("\r\n");
        for (SnackRequest r : rows) {
            SnackCatalogItem item = r.getCatalogItem();
            User user = r.getUser();
            SnackOrderBatch batch = r.getOrderBatch();
            String[] cells = {
                    str(r.getId()),
                    r.getStatus() != null ? r.getStatus().name() : "",
                    item != null ? str(item.getId()) : "",
                    item != null ? item.getSsgItemId() : "",
                    item != null ? item.getName() : "",
                    String.valueOf(r.getQuantity()),
                    user != null ? str(user.getId()) : "",
                    user != null ? user.getNickname() : "",
                    kst(r.getCreatedAt()),
                    kst(r.getPurchasedAt()),
                    kst(r.getRejectedAt()),
                    r.getRejectReason() != null ? r.getRejectReason().name() : "",
                    r.getRejectNote(),
                    r.getAdminMemo(),
                    batch != null ? str(batch.getId()) : "",
                    batch != null ? batch.getSsgOrderNo() : "",
                    item != null ? stockStatus(item) : "",
                    item != null ? SsgSnackCatalogParser.itemViewUrl(item.getSsgItemId()) : "",
            };
            for (int i = 0; i < cells.length; i++) {
                if (i > 0) {
                    sb.append(',');
                }
                sb.append(csvCell(cells[i]));
            }
            sb.append("\r\n");
        }
        byte[] body = sb.toString().getBytes(StandardCharsets.UTF_8);
        byte[] out = new byte[UTF8_BOM.length + body.length];
        System.arraycopy(UTF8_BOM, 0, out, 0, UTF8_BOM.length);
        System.arraycopy(body, 0, out, UTF8_BOM.length, body.length);
        return out;
    }

    public static List<SnackExportRow> toJsonRows(List<SnackRequest> rows) {
        List<SnackExportRow> out = new ArrayList<>();
        for (SnackRequest r : rows) {
            SnackCatalogItem item = r.getCatalogItem();
            User user = r.getUser();
            SnackOrderBatch batch = r.getOrderBatch();
            SnackExportRow row = new SnackExportRow();
            row.setRequestId(r.getId());
            row.setStatus(r.getStatus() != null ? r.getStatus().name() : null);
            row.setCatalogItemId(item != null ? item.getId() : null);
            row.setSsgItemId(item != null ? item.getSsgItemId() : null);
            row.setItemName(item != null ? item.getName() : null);
            row.setQuantity(r.getQuantity());
            row.setUserId(user != null ? user.getId() : null);
            row.setNickname(user != null ? user.getNickname() : null);
            row.setCreatedAt(AppTime.isoUtc(r.getCreatedAt()));
            row.setPurchasedAt(AppTime.isoUtc(r.getPurchasedAt()));
            row.setRejectedAt(AppTime.isoUtc(r.getRejectedAt()));
            row.setRejectReason(r.getRejectReason() != null ? r.getRejectReason().name() : null);
            row.setRejectNote(r.getRejectNote());
            row.setAdminMemo(r.getAdminMemo());
            row.setOrderBatchId(batch != null ? batch.getId() : null);
            row.setSsgOrderNo(batch != null ? batch.getSsgOrderNo() : null);
            row.setStockStatus(item != null ? stockStatus(item) : null);
            row.setSsgUrl(item != null ? SsgSnackCatalogParser.itemViewUrl(item.getSsgItemId()) : null);
            out.add(row);
        }
        return out;
    }

    /** snack-requests-&lt;status&gt;-&lt;yyyyMMdd-HHmm KST&gt;.&lt;ext&gt; */
    public static String fileName(String normalizedStatus, Format format, LocalDateTime nowUtc) {
        String ext = format == Format.JSON ? "json" : "csv";
        return "snack-requests-" + normalizedStatus + "-" + FILE_STAMP.format(AppTime.toKstWall(nowUtc)) + "." + ext;
    }

    /**
     * CSV 한 칸. =,+,-,@ (및 탭/CR)로 시작하면 수식 실행 방지로 앞에 ' 를 붙이고,
     * 쉼표·따옴표·개행이 있으면 큰따옴표로 감싼다.
     */
    static String csvCell(String value) {
        if (value == null || value.isEmpty()) {
            return "";
        }
        String v = value;
        char first = v.charAt(0);
        if (first == '=' || first == '+' || first == '-' || first == '@' || first == '\t' || first == '\r') {
            v = "'" + v;
        }
        if (v.indexOf(',') >= 0 || v.indexOf('"') >= 0 || v.indexOf('\n') >= 0 || v.indexOf('\r') >= 0) {
            v = "\"" + v.replace("\"", "\"\"") + "\"";
        }
        return v;
    }

    private static String kst(LocalDateTime utc) {
        return utc == null ? "" : KST_CELL.format(AppTime.toKstWall(utc));
    }

    private static String str(Long value) {
        return value == null ? "" : String.valueOf(value);
    }

    private static String stockStatus(SnackCatalogItem item) {
        SnackStockStatus s = item.getStockStatus();
        return (s != null ? s : SnackStockStatus.UNKNOWN).name();
    }
}
