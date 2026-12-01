package com.vgc.dto.request;

import com.vgc.entity.SnackDeliveryType;

import java.util.List;

/**
 * 주문 회차 입력. 일괄 구매(batch)와 회차 수정(PATCH)에서 함께 쓴다.
 * PATCH 에서는 null 필드는 변경하지 않는다. expectedArrivalDate 는 KST 달력 날짜 "YYYY-MM-DD".
 */
public class SnackOrderBatchInput {
    private String ssgOrderNo;
    private Integer totalAmount;
    private SnackDeliveryType deliveryType;
    private String expectedArrivalDate;
    private String memo;
    private List<Item> items;

    public String getSsgOrderNo() { return ssgOrderNo; }
    public void setSsgOrderNo(String ssgOrderNo) { this.ssgOrderNo = ssgOrderNo; }
    public Integer getTotalAmount() { return totalAmount; }
    public void setTotalAmount(Integer totalAmount) { this.totalAmount = totalAmount; }
    public SnackDeliveryType getDeliveryType() { return deliveryType; }
    public void setDeliveryType(SnackDeliveryType deliveryType) { this.deliveryType = deliveryType; }
    public String getExpectedArrivalDate() { return expectedArrivalDate; }
    public void setExpectedArrivalDate(String expectedArrivalDate) { this.expectedArrivalDate = expectedArrivalDate; }
    public String getMemo() { return memo; }
    public void setMemo(String memo) { this.memo = memo; }
    public List<Item> getItems() { return items; }
    public void setItems(List<Item> items) { this.items = items; }

    public static class Item {
        private Long catalogItemId;
        private Integer orderQty;

        public Item() {
        }

        public Item(Long catalogItemId, Integer orderQty) {
            this.catalogItemId = catalogItemId;
            this.orderQty = orderQty;
        }

        public Long getCatalogItemId() { return catalogItemId; }
        public void setCatalogItemId(Long catalogItemId) { this.catalogItemId = catalogItemId; }
        public Integer getOrderQty() { return orderQty; }
        public void setOrderQty(Integer orderQty) { this.orderQty = orderQty; }
    }
}
