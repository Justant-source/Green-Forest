package com.vgc.entity;

import jakarta.persistence.*;

/** 주문 회차에 담긴 품목별 실제 주문 수량. 신청 수량 합계와 다를 수 있다. */
@Entity
@Table(name = "snack_order_batch_items", uniqueConstraints = {
    @UniqueConstraint(name = "uk_snack_batch_item", columnNames = {"batch_id", "catalog_item_id"})
})
public class SnackOrderBatchItem {
    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "batch_id", nullable = false)
    private SnackOrderBatch batch;

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "catalog_item_id", nullable = false)
    private SnackCatalogItem catalogItem;

    @Column(name = "requested_qty", nullable = false)
    private int requestedQty;

    @Column(name = "order_qty", nullable = false)
    private int orderQty;

    public Long getId() { return id; }
    public void setId(Long id) { this.id = id; }
    public SnackOrderBatch getBatch() { return batch; }
    public void setBatch(SnackOrderBatch batch) { this.batch = batch; }
    public SnackCatalogItem getCatalogItem() { return catalogItem; }
    public void setCatalogItem(SnackCatalogItem catalogItem) { this.catalogItem = catalogItem; }
    public int getRequestedQty() { return requestedQty; }
    public void setRequestedQty(int requestedQty) { this.requestedQty = requestedQty; }
    public int getOrderQty() { return orderQty; }
    public void setOrderQty(int orderQty) { this.orderQty = orderQty; }
}
