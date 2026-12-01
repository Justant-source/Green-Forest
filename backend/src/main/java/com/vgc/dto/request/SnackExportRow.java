package com.vgc.dto.request;

/** 간식 신청 내보내기(json) 한 행. 시각은 ISO UTC(Z). CSV 는 같은 열을 KST 로 쓴다. */
public class SnackExportRow {
    private Long requestId;
    private String status;
    private Long catalogItemId;
    private String ssgItemId;
    private String itemName;
    private int quantity;
    private Long userId;
    private String nickname;
    private String createdAt;
    private String purchasedAt;
    private String rejectedAt;
    private String rejectReason;
    private String rejectNote;
    private String adminMemo;
    private Long orderBatchId;
    private String ssgOrderNo;
    private String stockStatus;
    private String ssgUrl;

    public Long getRequestId() { return requestId; }
    public void setRequestId(Long requestId) { this.requestId = requestId; }
    public String getStatus() { return status; }
    public void setStatus(String status) { this.status = status; }
    public Long getCatalogItemId() { return catalogItemId; }
    public void setCatalogItemId(Long catalogItemId) { this.catalogItemId = catalogItemId; }
    public String getSsgItemId() { return ssgItemId; }
    public void setSsgItemId(String ssgItemId) { this.ssgItemId = ssgItemId; }
    public String getItemName() { return itemName; }
    public void setItemName(String itemName) { this.itemName = itemName; }
    public int getQuantity() { return quantity; }
    public void setQuantity(int quantity) { this.quantity = quantity; }
    public Long getUserId() { return userId; }
    public void setUserId(Long userId) { this.userId = userId; }
    public String getNickname() { return nickname; }
    public void setNickname(String nickname) { this.nickname = nickname; }
    public String getCreatedAt() { return createdAt; }
    public void setCreatedAt(String createdAt) { this.createdAt = createdAt; }
    public String getPurchasedAt() { return purchasedAt; }
    public void setPurchasedAt(String purchasedAt) { this.purchasedAt = purchasedAt; }
    public String getRejectedAt() { return rejectedAt; }
    public void setRejectedAt(String rejectedAt) { this.rejectedAt = rejectedAt; }
    public String getRejectReason() { return rejectReason; }
    public void setRejectReason(String rejectReason) { this.rejectReason = rejectReason; }
    public String getRejectNote() { return rejectNote; }
    public void setRejectNote(String rejectNote) { this.rejectNote = rejectNote; }
    public String getAdminMemo() { return adminMemo; }
    public void setAdminMemo(String adminMemo) { this.adminMemo = adminMemo; }
    public Long getOrderBatchId() { return orderBatchId; }
    public void setOrderBatchId(Long orderBatchId) { this.orderBatchId = orderBatchId; }
    public String getSsgOrderNo() { return ssgOrderNo; }
    public void setSsgOrderNo(String ssgOrderNo) { this.ssgOrderNo = ssgOrderNo; }
    public String getStockStatus() { return stockStatus; }
    public void setStockStatus(String stockStatus) { this.stockStatus = stockStatus; }
    public String getSsgUrl() { return ssgUrl; }
    public void setSsgUrl(String ssgUrl) { this.ssgUrl = ssgUrl; }
}
