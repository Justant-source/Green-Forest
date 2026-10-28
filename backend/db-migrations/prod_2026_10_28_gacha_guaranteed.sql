-- Add is_guaranteed column to gacha_prizes for one-time guaranteed prize support.

ALTER TABLE gacha_prizes
  ADD COLUMN is_guaranteed TINYINT(1) NOT NULL DEFAULT 0;
