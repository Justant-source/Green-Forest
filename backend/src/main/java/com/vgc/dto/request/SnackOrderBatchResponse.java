package com.vgc.dto.request;

import java.util.ArrayList;
import java.util.List;

public class SnackOrderBatchResponse {
    private Long id;
    private String ssgOrderNo;
    private Integer totalAmount;
    private String deliveryType;
    /** KST 달력 날짜 "YYYY-MM-DD". */
    private String expectedArrivalDate;
    private String memo;
    private String createdAt;
    private String createdByNickname;
    private long requestCount;
    private List<Item> items = new ArrayList<>();

    public Long getId() { return id; }
    public void setId(Long id) { this.id = id; }
    public String getSsgOrderNo() { return ssgOrderNo; }
    public void setSsgOrderNo(String ssgOrderNo) { this.ssgOrderNo = ssgOrderNo; }
    public Integer getTotalAmount() { return totalAmount; }
    public void setTotalAmount(Integer totalAmount) { this.totalAmount = totalAmount; }
    public String getDeliveryType() { return deliveryType; }
    public void setDeliveryType(String deliveryType) { this.deliveryType = deliveryType; }
    public String getExpectedArrivalDate() { return expectedArrivalDate; }
    public void setExpectedArrivalDate(String expectedArrivalDate) { this.expectedArrivalDate = expectedArrivalDate; }
    public String getMemo() { return memo; }
    public void setMemo(String memo) { this.memo = memo; }
    public String getCreatedAt() { return createdAt; }
    public void setCreatedAt(String createdAt) { this.createdAt = createdAt; }
    public String getCreatedByNickname() { return createdByNickname; }
    public void setCreatedByNickname(String createdByNickname) { this.createdByNickname = createdByNickname; }
    public long getRequestCount() { return requestCount; }
    public void setRequestCount(long requestCount) { this.requestCount = requestCount; }
    public List<Item> getItems() { return items; }
    public void setItems(List<Item> items) { this.items = items; }

    public static class Item {
        private Long catalogItemId;
        private String name;
        private String imageUrl;
        private int requestedQty;
        private int orderQty;

        public Long getCatalogItemId() { return catalogItemId; }
        public void setCatalogItemId(Long catalogItemId) { this.catalogItemId = catalogItemId; }
        public String getName() { return name; }
        public void setName(String name) { this.name = name; }
        public String getImageUrl() { return imageUrl; }
        public void setImageUrl(String imageUrl) { this.imageUrl = imageUrl; }
        public int getRequestedQty() { return requestedQty; }
        public void setRequestedQty(int requestedQty) { this.requestedQty = requestedQty; }
        public int getOrderQty() { return orderQty; }
        public void setOrderQty(int orderQty) { this.orderQty = orderQty; }
    }
}
