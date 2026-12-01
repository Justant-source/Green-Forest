package com.vgc.dto.request;

import com.vgc.entity.RequestRejectReason;

import java.util.List;

/** POST /api/admin/requests/snacks/bulk 본문. */
public class SnackBulkActionRequest {
    private String action;
    private List<Long> requestIds;
    private List<Long> catalogItemIds;
    private RequestRejectReason rejectReason;
    private String rejectNote;
    private SnackOrderBatchInput batch;

    public String getAction() { return action; }
    public void setAction(String action) { this.action = action; }
    public List<Long> getRequestIds() { return requestIds; }
    public void setRequestIds(List<Long> requestIds) { this.requestIds = requestIds; }
    public List<Long> getCatalogItemIds() { return catalogItemIds; }
    public void setCatalogItemIds(List<Long> catalogItemIds) { this.catalogItemIds = catalogItemIds; }
    public RequestRejectReason getRejectReason() { return rejectReason; }
    public void setRejectReason(RequestRejectReason rejectReason) { this.rejectReason = rejectReason; }
    public String getRejectNote() { return rejectNote; }
    public void setRejectNote(String rejectNote) { this.rejectNote = rejectNote; }
    public SnackOrderBatchInput getBatch() { return batch; }
    public void setBatch(SnackOrderBatchInput batch) { this.batch = batch; }
}
