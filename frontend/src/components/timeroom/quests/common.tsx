"use client";

import { useState, type ReactNode } from "react";
import { GiftBox } from "../christmas/ChristmasDecor";
import { IconSnowflake, IconStar, IconTrophy } from "../christmas/XmasIcons";
import { xmasBtn, xmasBtnSize, xmasModal, xmasNotice } from "../christmas/theme";

/** 시간의 방 미니게임 공통 UI: 상단 제목 → 실시간 지표 → 플레이 영역 → 하단 설명 → 결과/버튼(세로) */

export type StatTone = "default" | "accent" | "warn";

export interface StatItem {
  label: string;
  value: ReactNode;
  tone?: StatTone;
  testId?: string;
}

const TONE: Record<StatTone, string> = {
  default: "text-green-700",
  accent: "text-red-600",
  warn: "text-rose-500",
};

/** 경과 시간 표기 (모든 게임 공통): 12.3초 */
export const formatElapsed = (ms: number) => `${(Math.max(0, ms) / 1000).toFixed(1)}초`;

export function QuestHeader({ title, goal }: { title: string; goal?: string }) {
  return (
    <div className="text-center mb-4">
      <div aria-hidden className="mb-1 flex items-center justify-center gap-2 text-red-300">
        <IconSnowflake className="h-3 w-3" />
        <IconSnowflake className="h-4 w-4 text-red-400" />
        <IconSnowflake className="h-3 w-3" />
      </div>
      <h2 className="text-2xl font-black text-red-700">{title}</h2>
      {goal && <p className="text-sm text-gray-600 mt-1">{goal}</p>}
    </div>
  );
}

/** 실시간 지표 줄. 항상 [시간][예상 점수] 를 포함하고 게임별 지표를 덧붙인다. */
export function QuestStatBar({ items }: { items: StatItem[] }) {
  return (
    <div className="w-full max-w-sm mx-auto mb-4 grid gap-2 text-center" style={{ gridTemplateColumns: `repeat(${items.length}, minmax(0, 1fr))` }}>
      {items.map((it) => (
        <div key={it.label} className="bg-gradient-to-b from-red-50 to-green-50 border border-red-100 rounded-xl py-2 px-1">
          <div className="text-[11px] text-gray-500">{it.label}</div>
          {/* 값이 길면(예: 1:23:45) 칸을 넘치지 않게 글자를 줄인다 */}
          <div
            className={`font-bold tabular-nums whitespace-nowrap ${
              typeof it.value === "string" && it.value.length > 5 ? "text-base leading-7" : "text-xl"
            } ${TONE[it.tone ?? "default"]}`}
            data-testid={it.testId}
          >
            {it.value}
          </div>
        </div>
      ))}
    </div>
  );
}

/** 하단 자세한 설명 */
export function QuestGuide({ lines, title = "게임 설명" }: { lines: ReactNode[]; title?: string }) {
  return (
    <div className="w-full max-w-sm mx-auto mt-5 bg-green-50/70 border border-dashed border-green-300 rounded-xl p-3" data-testid="quest-guide">
      <div className="text-xs font-bold text-green-800 mb-1">{title}</div>
      <ul className="text-xs text-gray-600 space-y-1 list-disc list-inside">
        {lines.map((l, i) => (
          <li key={i}>{l}</li>
        ))}
      </ul>
    </div>
  );
}

/** 결과 카드: 이번 점수 + 내 최고 점수 */
export function QuestResultCard({
  score,
  best,
  improved,
  detail,
  scoreLabel = "이번 점수",
}: {
  score: number;
  best?: number;
  improved?: boolean;
  detail?: ReactNode;
  scoreLabel?: string;
}) {
  return (
    <div className="relative w-full max-w-sm mx-auto overflow-hidden bg-gradient-to-b from-red-50 to-white rounded-2xl ring-2 ring-red-200 shadow-lg p-5 text-center space-y-3 mb-4">
      <div aria-hidden className="flex items-end justify-center gap-1">
        {improved && <IconStar className="xmas-twinkle h-6 w-6" />}
        <GiftBox className="h-12 w-12" />
        {improved && <IconStar className="xmas-twinkle h-6 w-6" />}
      </div>
      {detail && <div className="text-sm text-gray-600">{detail}</div>}
      <div>
        <div className="text-xs text-gray-500">{scoreLabel}</div>
        <div className="text-5xl font-black text-red-600" data-testid="quest-result-score">
          {score}
        </div>
        {improved && <div className="text-xs font-bold text-green-700 mt-1">최고 기록 갱신! 자동 반영됐어요</div>}
      </div>
      {best !== undefined && (
        <div className="pt-3 border-t border-gray-100">
          <div className="text-xs text-gray-500">내 최고 점수 (자동 반영)</div>
          <div className="text-2xl font-black text-green-700">{best}</div>
        </div>
      )}
    </div>
  );
}

/** 하단 버튼(세로): 재시작 / 돌아가기 / 랭킹보기. 모든 게임 동일 */
export function QuestActions({
  onRestart,
  retryCost = 10,
  myDrops = 0,
  onClose,
  onRanking,
}: {
  onRestart?: () => Promise<void>;
  retryCost?: number;
  myDrops?: number;
  onClose: () => void;
  onRanking?: () => void;
}) {
  const [confirmOpen, setConfirmOpen] = useState(false);
  const [restarting, setRestarting] = useState(false);
  const [restartError, setRestartError] = useState<string | null>(null);
  const lackDrops = myDrops < retryCost;

  const confirmRestart = async () => {
    if (!onRestart) return;
    setRestarting(true);
    setRestartError(null);
    try {
      await onRestart(); // 새 시도 발급(물방울 차감) → 부모가 key 로 게임 컴포넌트를 초기화
    } catch (e) {
      setRestartError(e instanceof Error ? e.message : "재도전을 시작하지 못했어요.");
      setRestarting(false);
    }
  };

  return (
    <div className="w-full max-w-sm mx-auto space-y-3" data-testid="quest-actions">
      {onRestart && (
        <button
          onClick={() => setConfirmOpen(true)}
          className={`${xmasBtn.primary} ${xmasBtnSize.md}`}
          data-testid="quest-restart-button"
        >
          재시작 <span className="rounded-full bg-white/25 px-1.5 py-0.5 text-xs">💧{retryCost}</span>
        </button>
      )}
      <button
        onClick={onClose}
        className={`${xmasBtn.nav} ${xmasBtnSize.md}`}
        data-testid="quest-close-button"
      >
        시간의 방으로 돌아가기
      </button>
      {onRanking && (
        <button
          onClick={onRanking}
          className={`${xmasBtn.soft} ${xmasBtnSize.md}`}
          data-testid="quest-ranking-button"
        >
          <IconTrophy className="h-5 w-5" />
          랭킹 보기
        </button>
      )}

      {confirmOpen && (
        <div className={xmasModal.overlay}>
          <div className={`${xmasModal.panel} xmas-pop`}>
            <h3 className={xmasModal.title}>재시작 확인</h3>
            <p className="text-sm text-gray-700">
              다시 도전하면 <span className="font-bold text-orange-600">💧{retryCost}</span>이 차감돼요. 계속할까요?
            </p>
            <p className="text-xs text-gray-500">현재 물방울: {myDrops}💧 · 지금까지 가장 높은 점수가 자동으로 반영돼요.</p>
            {lackDrops && <p className="text-xs text-red-600">물방울이 부족해요. {retryCost - myDrops}💧 더 필요해요.</p>}
            {restartError && <p className="text-xs text-red-600">{restartError}</p>}
            <div className={xmasModal.actions}>
              <button
                onClick={() => setConfirmOpen(false)}
                disabled={restarting}
                className={`flex-1 py-2.5 text-sm ${xmasBtn.ghost}`}
              >
                취소
              </button>
              <button
                onClick={confirmRestart}
                disabled={restarting || lackDrops}
                className={`flex-1 py-2.5 text-sm ${xmasBtn.primary}`}
              >
                {restarting ? "진행 중..." : `💧${retryCost} 쓰고 재시작`}
              </button>
            </div>
          </div>
        </div>
      )}
    </div>
  );
}

/** 제출 실패 시 공통 영역 */
export function QuestSubmitError({ message, onRetry }: { message: string | null; onRetry: () => void }) {
  return (
    <div className="w-full max-w-sm mx-auto text-center space-y-3">
      <p className={xmasNotice.error}>{message}</p>
      <button onClick={onRetry} className={`${xmasBtn.primary} ${xmasBtnSize.md}`}>
        다시 제출
      </button>
    </div>
  );
}
