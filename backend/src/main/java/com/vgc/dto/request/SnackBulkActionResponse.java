package com.vgc.dto.request;

import java.util.ArrayList;
import java.util.List;

public class SnackBulkActionResponse {
    private int affected;
    private List<Skipped> skipped = new ArrayList<>();
    private Long batchId;

    public int getAffected() { return affected; }
    public void setAffected(int affected) { this.affected = affected; }
    public List<Skipped> getSkipped() { return skipped; }
    public void setSkipped(List<Skipped> skipped) { this.skipped = skipped; }
    public Long getBatchId() { return batchId; }
    public void setBatchId(Long batchId) { this.batchId = batchId; }

    public static class Skipped {
        private Long requestId;
        private String reason;

        public Skipped() {
        }

        public Skipped(Long requestId, String reason) {
            this.requestId = requestId;
            this.reason = reason;
        }

        public Long getRequestId() { return requestId; }
        public void setRequestId(Long requestId) { this.requestId = requestId; }
        public String getReason() { return reason; }
        public void setReason(String reason) { this.reason = reason; }
    }
}
