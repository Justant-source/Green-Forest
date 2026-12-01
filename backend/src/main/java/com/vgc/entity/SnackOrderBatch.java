package com.vgc.entity;

import com.vgc.util.AppTime;
import jakarta.persistence.*;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.List;

/** 간식 주문 회차. 일괄 구매 완료 시 생성되며 SSG 주문 정보를 기록한다. */
@Entity
@Table(name = "snack_order_batches", indexes = {
    @Index(name = "idx_snack_batch_created", columnList = "created_at")
})
public class SnackOrderBatch {
    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(name = "ssg_order_no", length = 40)
    private String ssgOrderNo;

    @Column(name = "total_amount")
    private Integer totalAmount;

    @Enumerated(EnumType.STRING)
    @Column(name = "delivery_type", columnDefinition = "enum('DAY','PARCEL','MIXED')")
    private SnackDeliveryType deliveryType;

    /** KST 달력 날짜. */
    @Column(name = "expected_arrival_date")
    private LocalDate expectedArrivalDate;

    @Column(length = 200)
    private String memo;

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "created_by_user_id")
    private User createdBy;

    @OneToMany(mappedBy = "batch", cascade = CascadeType.ALL, orphanRemoval = true)
    private List<SnackOrderBatchItem> items = new ArrayList<>();

    @Column(name = "created_at", nullable = false)
    private LocalDateTime createdAt;

    @Column(name = "updated_at", nullable = false)
    private LocalDateTime updatedAt;

    @PrePersist
    protected void onCreate() {
        this.createdAt = AppTime.nowUtc();
        this.updatedAt = AppTime.nowUtc();
    }

    @PreUpdate
    protected void onUpdate() {
        this.updatedAt = AppTime.nowUtc();
    }

    public Long getId() { return id; }
    public void setId(Long id) { this.id = id; }
    public String getSsgOrderNo() { return ssgOrderNo; }
    public void setSsgOrderNo(String ssgOrderNo) { this.ssgOrderNo = ssgOrderNo; }
    public Integer getTotalAmount() { return totalAmount; }
    public void setTotalAmount(Integer totalAmount) { this.totalAmount = totalAmount; }
    public SnackDeliveryType getDeliveryType() { return deliveryType; }
    public void setDeliveryType(SnackDeliveryType deliveryType) { this.deliveryType = deliveryType; }
    public LocalDate getExpectedArrivalDate() { return expectedArrivalDate; }
    public void setExpectedArrivalDate(LocalDate expectedArrivalDate) { this.expectedArrivalDate = expectedArrivalDate; }
    public String getMemo() { return memo; }
    public void setMemo(String memo) { this.memo = memo; }
    public User getCreatedBy() { return createdBy; }
    public void setCreatedBy(User createdBy) { this.createdBy = createdBy; }
    public List<SnackOrderBatchItem> getItems() { return items; }
    public void setItems(List<SnackOrderBatchItem> items) { this.items = items; }
    public LocalDateTime getCreatedAt() { return createdAt; }
    public void setCreatedAt(LocalDateTime createdAt) { this.createdAt = createdAt; }
    public LocalDateTime getUpdatedAt() { return updatedAt; }
    public void setUpdatedAt(LocalDateTime updatedAt) { this.updatedAt = updatedAt; }
}
