package com.vgc.dto.request;

import com.vgc.entity.RequestRejectReason;
import com.vgc.entity.RequestStatus;

public class AdminSnackRequestResponse {
    private Long id;
    private Long catalogItemId;
    private String name;
    private String imageUrl;
    private String ssgUrl;
    private int quantity;
    private RequestStatus status;
    private RequestRejectReason rejectReason;
    private String rejectReasonLabel;
    private String rejectNote;
    private String createdAt;
    private String purchasedAt;
    private String rejectedAt;
    private Long userId;
    private String nickname;
    private String userName;
    private String adminMemo;
    private String adminMemoAt;
    private Long orderBatchId;
    private String ssgItemId;
    private String stockStatus;
    private String stockCheckedAt;
    private boolean restockSuspected;

    public Long getId() { return id; }
    public void setId(Long id) { this.id = id; }
    public Long getCatalogItemId() { return catalogItemId; }
    public void setCatalogItemId(Long catalogItemId) { this.catalogItemId = catalogItemId; }
    public String getName() { return name; }
    public void setName(String name) { this.name = name; }
    public String getImageUrl() { return imageUrl; }
    public void setImageUrl(String imageUrl) { this.imageUrl = imageUrl; }
    public String getSsgUrl() { return ssgUrl; }
    public void setSsgUrl(String ssgUrl) { this.ssgUrl = ssgUrl; }
    public int getQuantity() { return quantity; }
    public void setQuantity(int quantity) { this.quantity = quantity; }
    public RequestStatus getStatus() { return status; }
    public void setStatus(RequestStatus status) { this.status = status; }
    public RequestRejectReason getRejectReason() { return rejectReason; }
    public void setRejectReason(RequestRejectReason rejectReason) { this.rejectReason = rejectReason; }
    public String getRejectReasonLabel() { return rejectReasonLabel; }
    public void setRejectReasonLabel(String rejectReasonLabel) { this.rejectReasonLabel = rejectReasonLabel; }
    public String getRejectNote() { return rejectNote; }
    public void setRejectNote(String rejectNote) { this.rejectNote = rejectNote; }
    public String getCreatedAt() { return createdAt; }
    public void setCreatedAt(String createdAt) { this.createdAt = createdAt; }
    public String getPurchasedAt() { return purchasedAt; }
    public void setPurchasedAt(String purchasedAt) { this.purchasedAt = purchasedAt; }
    public String getRejectedAt() { return rejectedAt; }
    public void setRejectedAt(String rejectedAt) { this.rejectedAt = rejectedAt; }
    public Long getUserId() { return userId; }
    public void setUserId(Long userId) { this.userId = userId; }
    public String getNickname() { return nickname; }
    public void setNickname(String nickname) { this.nickname = nickname; }
    public String getUserName() { return userName; }
    public void setUserName(String userName) { this.userName = userName; }
    public String getAdminMemo() { return adminMemo; }
    public void setAdminMemo(String adminMemo) { this.adminMemo = adminMemo; }
    public String getAdminMemoAt() { return adminMemoAt; }
    public void setAdminMemoAt(String adminMemoAt) { this.adminMemoAt = adminMemoAt; }
    public Long getOrderBatchId() { return orderBatchId; }
    public void setOrderBatchId(Long orderBatchId) { this.orderBatchId = orderBatchId; }
    public String getSsgItemId() { return ssgItemId; }
    public void setSsgItemId(String ssgItemId) { this.ssgItemId = ssgItemId; }
    public String getStockStatus() { return stockStatus; }
    public void setStockStatus(String stockStatus) { this.stockStatus = stockStatus; }
    public String getStockCheckedAt() { return stockCheckedAt; }
    public void setStockCheckedAt(String stockCheckedAt) { this.stockCheckedAt = stockCheckedAt; }
    public boolean isRestockSuspected() { return restockSuspected; }
    public void setRestockSuspected(boolean restockSuspected) { this.restockSuspected = restockSuspected; }
}
