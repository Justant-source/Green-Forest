-- 2026-12-02 간식 주문 연동 개선 (품목 기본 주문 수량, SSG 판매 상태, 관리자 메모, 주문 회차)
-- 선행: prod_2026_12_01_* 6개 (특히 collation_unify, tz_utc_backfill) 적용 완료 상태.
-- 실행: backend 정지 후 실행 → 새 이미지 기동 (ddl-auto=validate).
-- 모든 DATETIME 값은 UTC. expected_arrival_date 는 KST 달력 날짜.

-- 1) 카탈로그: 기본 주문 수량 + SSG 판매 상태
ALTER TABLE snack_catalog_items
  ADD COLUMN default_order_qty INT NOT NULL DEFAULT 1 AFTER last_seen_at,
  ADD COLUMN stock_status ENUM('UNKNOWN','IN_STOCK','SOLD_OUT') NOT NULL DEFAULT 'UNKNOWN' AFTER default_order_qty,
  ADD COLUMN stock_checked_at DATETIME(6) NULL AFTER stock_status,
  ADD COLUMN stock_changed_at DATETIME(6) NULL AFTER stock_checked_at,
  ADD CONSTRAINT chk_snack_cat_default_order_qty CHECK (default_order_qty BETWEEN 1 AND 50);

-- 2) 주문 회차
CREATE TABLE snack_order_batches (
  id BIGINT NOT NULL AUTO_INCREMENT,
  ssg_order_no VARCHAR(40) NULL,
  total_amount INT NULL,
  delivery_type ENUM('DAY','PARCEL','MIXED') NULL,
  expected_arrival_date DATE NULL,
  memo VARCHAR(200) NULL,
  created_by_user_id BIGINT NULL,
  created_at DATETIME(6) NOT NULL,
  updated_at DATETIME(6) NOT NULL,
  PRIMARY KEY (id),
  KEY idx_snack_batch_created (created_at),
  KEY fk_snack_batch_created_by (created_by_user_id),
  CONSTRAINT fk_snack_batch_created_by FOREIGN KEY (created_by_user_id) REFERENCES users (id) ON DELETE SET NULL
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci;

CREATE TABLE snack_order_batch_items (
  id BIGINT NOT NULL AUTO_INCREMENT,
  batch_id BIGINT NOT NULL,
  catalog_item_id BIGINT NOT NULL,
  requested_qty INT NOT NULL,
  order_qty INT NOT NULL,
  PRIMARY KEY (id),
  UNIQUE KEY uk_snack_batch_item (batch_id, catalog_item_id),
  KEY fk_snack_batch_item_catalog (catalog_item_id),
  CONSTRAINT fk_snack_batch_item_batch FOREIGN KEY (batch_id) REFERENCES snack_order_batches (id) ON DELETE CASCADE,
  CONSTRAINT fk_snack_batch_item_catalog FOREIGN KEY (catalog_item_id) REFERENCES snack_catalog_items (id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci;

-- 3) 신청: 주문 회차 연결 + 관리자 메모
ALTER TABLE snack_requests
  ADD COLUMN order_batch_id BIGINT NULL AFTER rejected_at,
  ADD COLUMN admin_memo VARCHAR(200) NULL AFTER order_batch_id,
  ADD COLUMN admin_memo_at DATETIME(6) NULL AFTER admin_memo,
  ADD KEY fk_snack_req_order_batch (order_batch_id),
  ADD CONSTRAINT fk_snack_req_order_batch FOREIGN KEY (order_batch_id) REFERENCES snack_order_batches (id) ON DELETE SET NULL;

-- 확인
SELECT COLUMN_NAME, COLUMN_TYPE, IS_NULLABLE, COLUMN_DEFAULT
  FROM information_schema.COLUMNS
 WHERE TABLE_SCHEMA = DATABASE()
   AND ((TABLE_NAME = 'snack_catalog_items' AND COLUMN_NAME IN ('default_order_qty','stock_status','stock_checked_at','stock_changed_at'))
     OR (TABLE_NAME = 'snack_requests' AND COLUMN_NAME IN ('order_batch_id','admin_memo','admin_memo_at')));
