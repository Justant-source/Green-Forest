#!/bin/bash
# prod DB + 활동 로그 일간 백업 스크립트
# 보관 기간: 14일 (14일 이전 스냅샷 자동 삭제)
# 기본 저장 위치: /home/justant/Data/gf-db-backups/prod/<YYYY-MM-DD>/ (BACKUP_BASE_DIR 로 변경 가능). 2026-12-01 이전에는 /home/justant/backups/green-forest
#
# 사용법:
#   ./scripts/backup-prod.sh
#   오프호스트 복사(선택): BACKUP_REMOTE_TARGET=user@host:/path/ ./scripts/backup-prod.sh  (실패 시 로컬 백업은 유지, 종료 코드 2)
#
# 크론 설정 (매일 새벽 3시 KST, 서버 타임존 Asia/Seoul):
#   0 3 * * * /home/justant/Data/Green-Forest/scripts/backup-prod.sh >> /var/log/greenforest-backup.log 2>&1

set -euo pipefail

# ===== 설정 =====
BACKUP_BASE_DIR="${BACKUP_BASE_DIR:-/home/justant/Data/gf-db-backups/prod}"
RETAIN_DAYS=14
DATE=$(date +%Y-%m-%d)
BACKUP_DIR="${BACKUP_BASE_DIR}/${DATE}"

# prod .env 에서 DB 패스워드 읽기
ENV_FILE="$(dirname "$0")/../.env.prod"
if [ -f "$ENV_FILE" ]; then
    export $(grep -v '^#' "$ENV_FILE" | xargs)
fi

DB_CONTAINER="${DB_CONTAINER:-greenforest-mysql-prod}"
DB_NAME="${DB_NAME:-vgc_db}"
DB_USER="${DB_USER:-root}"
LOG_VOLUME_PATH="${LOG_VOLUME_PATH:-}"  # 비어있으면 docker cp 사용

mkdir -p "$BACKUP_DIR"

echo "[$(date '+%Y-%m-%d %H:%M:%S')] ===== 백업 시작: $DATE ====="

# ===== 1. DB 백업 =====
# pipefail 로 mysqldump 실패가 gzip 성공에 가려지지 않는다. 실패 시 불완전 파일을 남기지 않고 즉시 종료(set -e).
echo "[$(date '+%Y-%m-%d %H:%M:%S')] DB 덤프 시작..."
DUMP_FILE="${BACKUP_DIR}/db_${DATE}.sql.gz"
if ! docker exec "$DB_CONTAINER" \
    mysqldump -u "$DB_USER" -p"${DB_PASSWORD:-}" \
    --single-transaction --routines --triggers \
    "$DB_NAME" \
    | gzip > "$DUMP_FILE"; then
    rm -f "$DUMP_FILE"
    echo "[$(date '+%Y-%m-%d %H:%M:%S')] ERROR: mysqldump 실패 — 중단" >&2
    exit 1
fi
echo "[$(date '+%Y-%m-%d %H:%M:%S')] DB 덤프 완료: ${DUMP_FILE}"

# 무결성 검사: gzip -t + 최소 크기 (기본 10240 바이트 미만이면 빈/잘린 덤프로 간주). 실패하면 .bad 로 남기고 종료.
MIN_DUMP_BYTES="${MIN_DUMP_BYTES:-10240}"
DUMP_BYTES=$(stat -c %s "$DUMP_FILE")
if ! gzip -t "$DUMP_FILE" || [ "$DUMP_BYTES" -lt "$MIN_DUMP_BYTES" ]; then
    mv -f "$DUMP_FILE" "${DUMP_FILE}.bad"
    echo "[$(date '+%Y-%m-%d %H:%M:%S')] ERROR: 덤프 검증 실패 (크기=${DUMP_BYTES}B, 최소=${MIN_DUMP_BYTES}B) — ${DUMP_FILE}.bad 로 보존" >&2
    exit 1
fi
echo "[$(date '+%Y-%m-%d %H:%M:%S')] 덤프 검증 OK (gzip -t, ${DUMP_BYTES}B)"

# ===== 2. 활동 로그 백업 =====
echo "[$(date '+%Y-%m-%d %H:%M:%S')] 로그 백업 시작..."
LOGS_BACKUP_DIR="${BACKUP_DIR}/logs"
mkdir -p "$LOGS_BACKUP_DIR"

BACKEND_CONTAINER="${BACKEND_CONTAINER:-greenforest-backend-prod}"

# app.log, error.log, activity.log 복사
for LOG_FILE in app.log error.log activity.log; do
    docker cp "${BACKEND_CONTAINER}:/app/logs/${LOG_FILE}" \
        "${LOGS_BACKUP_DIR}/${LOG_FILE}" 2>/dev/null && \
        gzip -f "${LOGS_BACKUP_DIR}/${LOG_FILE}" && \
        echo "[$(date '+%Y-%m-%d %H:%M:%S')] ${LOG_FILE} 백업 완료" || \
        echo "[$(date '+%Y-%m-%d %H:%M:%S')] WARN: ${LOG_FILE} 없음 (건너뜀)"
done

# archive 폴더 전체 복사
docker cp "${BACKEND_CONTAINER}:/app/logs/archive" "${LOGS_BACKUP_DIR}/" 2>/dev/null && \
    echo "[$(date '+%Y-%m-%d %H:%M:%S')] archive 로그 백업 완료" || \
    echo "[$(date '+%Y-%m-%d %H:%M:%S')] WARN: archive 폴더 없음 (건너뜀)"

# ===== 3. 14일 이전 스냅샷 삭제 =====
echo "[$(date '+%Y-%m-%d %H:%M:%S')] 오래된 백업 정리 (보관 기간: ${RETAIN_DAYS}일)..."
find "$BACKUP_BASE_DIR" -maxdepth 1 -type d -name "????-??-??" \
    -mtime +${RETAIN_DAYS} -exec rm -rf {} \; -print | \
    sed "s/^/[$(date '+%Y-%m-%d %H:%M:%S')] 삭제: /"

# ===== 4. (선택) 오프호스트 복사 =====
# BACKUP_REMOTE_TARGET 이 설정된 때만 실행. rsync/ssh 목적지 (예: user@host:/path/green-forest/). 기본값 없음.
# 복사 실패는 로컬 백업을 중단시키지 않는다 — 끝에서 비정상 종료 코드(2)로만 알린다.
REMOTE_FAILED=0
if [ -n "${BACKUP_REMOTE_TARGET:-}" ]; then
    echo "[$(date '+%Y-%m-%d %H:%M:%S')] 오프호스트 복사 시작..."
    if rsync -a --partial -e "ssh -o BatchMode=yes -o ConnectTimeout=15" \
        "$BACKUP_DIR" "$BACKUP_REMOTE_TARGET"; then
        echo "[$(date '+%Y-%m-%d %H:%M:%S')] 오프호스트 복사 완료"
    else
        REMOTE_FAILED=1
        echo "[$(date '+%Y-%m-%d %H:%M:%S')] ERROR: 오프호스트 복사 실패 (로컬 백업은 유지됨)" >&2
    fi
else
    echo "[$(date '+%Y-%m-%d %H:%M:%S')] 오프호스트 복사 건너뜀 (BACKUP_REMOTE_TARGET 미설정)"
fi

# ===== 5. 결과 요약 =====
BACKUP_SIZE=$(du -sh "$BACKUP_DIR" 2>/dev/null | cut -f1)
echo "[$(date '+%Y-%m-%d %H:%M:%S')] ===== 백업 완료 (크기: ${BACKUP_SIZE}) ====="
if [ "$REMOTE_FAILED" -ne 0 ]; then
    exit 2
fi
