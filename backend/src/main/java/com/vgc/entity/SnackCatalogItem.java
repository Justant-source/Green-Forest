package com.vgc.entity;

import com.vgc.util.AppTime;
import jakarta.persistence.*;
import java.time.LocalDateTime;

@Entity
@Table(name = "snack_catalog_items", indexes = {
    @Index(name = "idx_snack_cat_avail_hidden_order", columnList = "available, hidden_from_users, display_order"),
    @Index(name = "idx_snack_cat_category", columnList = "category")
}, uniqueConstraints = {
    @UniqueConstraint(name = "uk_snack_cat_ssg_category", columnNames = {"ssg_item_id", "category"})
})
public class SnackCatalogItem {
    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(name = "ssg_item_id", nullable = false, length = 40)
    private String ssgItemId;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 32, columnDefinition = "varchar(32)")
    private SnackSsgCategory category = SnackSsgCategory.SNACK;

    @Column(nullable = false, length = 200)
    private String name;

    @Column(name = "image_url", length = 500)
    private String imageUrl;

    @Column(name = "ssg_url", nullable = false, length = 500)
    private String ssgUrl;

    @Column(name = "ssg_image_url", length = 500)
    private String ssgImageUrl;

    @Column(name = "display_order", nullable = false)
    private int displayOrder = 0;

    @Column(nullable = false)
    private boolean available = true;

    @Column(name = "hidden_from_users", nullable = false)
    private boolean hiddenFromUsers = false;

    @Column(name = "hidden_locked_by_admin", nullable = false)
    private boolean hiddenLockedByAdmin = false;

    @Column(name = "last_seen_at")
    private LocalDateTime lastSeenAt;

    /** 관리자 기본 주문 수량. 권장 주문 수량 = max(대기 신청 합계, 이 값). */
    @Column(name = "default_order_qty", nullable = false, columnDefinition = "int not null default 1")
    private int defaultOrderQty = 1;

    /** SSG 상품 페이지 기준 판매 상태(관리자 수동 조회 결과). */
    @Enumerated(EnumType.STRING)
    @Column(name = "stock_status", nullable = false,
            columnDefinition = "enum('UNKNOWN','IN_STOCK','SOLD_OUT') not null default 'UNKNOWN'")
    private SnackStockStatus stockStatus = SnackStockStatus.UNKNOWN;

    @Column(name = "stock_checked_at")
    private LocalDateTime stockCheckedAt;

    /** stock_status 값이 마지막으로 바뀐 시각. 재입고 판단에 쓴다. */
    @Column(name = "stock_changed_at")
    private LocalDateTime stockChangedAt;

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
    public String getSsgItemId() { return ssgItemId; }
    public void setSsgItemId(String ssgItemId) { this.ssgItemId = ssgItemId; }
    public SnackSsgCategory getCategory() { return category; }
    public void setCategory(SnackSsgCategory category) { this.category = category; }
    public String getName() { return name; }
    public void setName(String name) { this.name = name; }
    public String getImageUrl() { return imageUrl; }
    public void setImageUrl(String imageUrl) { this.imageUrl = imageUrl; }
    public String getSsgUrl() { return ssgUrl; }
    public void setSsgUrl(String ssgUrl) { this.ssgUrl = ssgUrl; }
    public String getSsgImageUrl() { return ssgImageUrl; }
    public void setSsgImageUrl(String ssgImageUrl) { this.ssgImageUrl = ssgImageUrl; }
    public int getDisplayOrder() { return displayOrder; }
    public void setDisplayOrder(int displayOrder) { this.displayOrder = displayOrder; }
    public boolean isAvailable() { return available; }
    public void setAvailable(boolean available) { this.available = available; }
    public boolean isHiddenFromUsers() { return hiddenFromUsers; }
    public void setHiddenFromUsers(boolean hiddenFromUsers) { this.hiddenFromUsers = hiddenFromUsers; }
    public boolean isHiddenLockedByAdmin() { return hiddenLockedByAdmin; }
    public void setHiddenLockedByAdmin(boolean hiddenLockedByAdmin) { this.hiddenLockedByAdmin = hiddenLockedByAdmin; }
    public LocalDateTime getLastSeenAt() { return lastSeenAt; }
    public void setLastSeenAt(LocalDateTime lastSeenAt) { this.lastSeenAt = lastSeenAt; }
    public int getDefaultOrderQty() { return defaultOrderQty; }
    public void setDefaultOrderQty(int defaultOrderQty) { this.defaultOrderQty = defaultOrderQty; }
    public SnackStockStatus getStockStatus() { return stockStatus; }
    public void setStockStatus(SnackStockStatus stockStatus) { this.stockStatus = stockStatus; }
    public LocalDateTime getStockCheckedAt() { return stockCheckedAt; }
    public void setStockCheckedAt(LocalDateTime stockCheckedAt) { this.stockCheckedAt = stockCheckedAt; }
    public LocalDateTime getStockChangedAt() { return stockChangedAt; }
    public void setStockChangedAt(LocalDateTime stockChangedAt) { this.stockChangedAt = stockChangedAt; }
    public LocalDateTime getCreatedAt() { return createdAt; }
    public void setCreatedAt(LocalDateTime createdAt) { this.createdAt = createdAt; }
    public LocalDateTime getUpdatedAt() { return updatedAt; }
    public void setUpdatedAt(LocalDateTime updatedAt) { this.updatedAt = updatedAt; }
}
