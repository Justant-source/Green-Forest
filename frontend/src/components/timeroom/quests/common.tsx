"use client";

import { useState, type ReactNode } from "react";

/** 시간의 방 미니게임 공통 UI: 상단 제목 → 실시간 지표 → 플레이 영역 → 하단 설명 → 결과/버튼(세로) */

export type StatTone = "default" | "accent" | "warn";

export interface StatItem {
  label: string;
  value: ReactNode;
  tone?: StatTone;
  testId?: string;
}

const TONE: Record<StatTone, string> = {
  default: "text-forest-600",
  accent: "text-indigo-600",
  warn: "text-rose-500",
};

/** 경과 시간 표기 (모든 게임 공통): 12.3초 */
export const formatElapsed = (ms: number) => `${(Math.max(0, ms) / 1000).toFixed(1)}초`;

export function QuestHeader({ title, goal }: { title: string; goal?: string }) {
  return (
    <div className="text-center mb-4">
      <h2 className="text-2xl font-bold text-forest-700">{title}</h2>
      {goal && <p className="text-sm text-gray-600 mt-1">{goal}</p>}
    </div>
  );
}

/** 실시간 지표 줄. 항상 [시간][예상 점수] 를 포함하고 게임별 지표를 덧붙인다. */
export function QuestStatBar({ items }: { items: StatItem[] }) {
  return (
    <div className="w-full max-w-sm mx-auto mb-4 grid gap-2 text-center" style={{ gridTemplateColumns: `repeat(${items.length}, minmax(0, 1fr))` }}>
      {items.map((it) => (
        <div key={it.label} className="bg-gray-50 border border-gray-100 rounded-lg py-2 px-1">
          <div className="text-[11px] text-gray-500">{it.label}</div>
          <div className={`text-xl font-bold tabular-nums ${TONE[it.tone ?? "default"]}`} data-testid={it.testId}>
            {it.value}
          </div>
        </div>
      ))}
    </div>
  );
}

/** 하단 자세한 설명 */
export function QuestGuide({ lines, title = "📋 게임 설명" }: { lines: ReactNode[]; title?: string }) {
  return (
    <div className="w-full max-w-sm mx-auto mt-5 bg-gray-50 border border-gray-200 rounded-lg p-3" data-testid="quest-guide">
      <div className="text-xs font-semibold text-gray-700 mb-1">{title}</div>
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
    <div className="w-full max-w-sm mx-auto bg-white rounded-xl shadow p-5 text-center space-y-3 mb-4">
      {detail && <div className="text-sm text-gray-600">{detail}</div>}
      <div>
        <div className="text-xs text-gray-500">{scoreLabel}</div>
        <div className="text-5xl font-bold text-forest-500" data-testid="quest-result-score">
          {score}
        </div>
        {improved && <div className="text-xs text-green-600 mt-1">✨ 최고 기록 갱신! 자동 반영됐어요</div>}
      </div>
      {best !== undefined && (
        <div className="pt-3 border-t border-gray-100">
          <div className="text-xs text-gray-500">내 최고 점수 (자동 반영)</div>
          <div className="text-2xl font-bold text-indigo-600">{best}</div>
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
          className="w-full px-6 py-3 bg-amber-500 text-white rounded-lg font-semibold hover:bg-amber-600 active:scale-95 transition"
          data-testid="quest-restart-button"
        >
          재시작 (💧{retryCost})
        </button>
      )}
      <button
        onClick={onClose}
        className="w-full px-6 py-3 bg-forest-500 text-white rounded-lg font-semibold hover:bg-forest-600 active:scale-95 transition"
        data-testid="quest-close-button"
      >
        돌아가기
      </button>
      {onRanking && (
        <button
          onClick={onRanking}
          className="w-full px-6 py-3 bg-indigo-100 text-indigo-700 rounded-lg font-semibold hover:bg-indigo-200 active:scale-95 transition"
          data-testid="quest-ranking-button"
        >
          랭킹보기
        </button>
      )}

      {confirmOpen && (
        <div className="fixed inset-0 z-50 flex items-center justify-center bg-black/40">
          <div className="bg-white rounded-lg shadow-xl max-w-sm mx-4 p-6 space-y-4">
            <h3 className="text-lg font-bold text-gray-900">재시작 확인</h3>
            <p className="text-sm text-gray-700">
              다시 도전하면 <span className="font-bold text-orange-600">💧{retryCost}</span>이 차감돼요. 계속할까요?
            </p>
            <p className="text-xs text-gray-500">현재 물방울: {myDrops}💧 · 지금까지 가장 높은 점수가 자동으로 반영돼요.</p>
            {lackDrops && <p className="text-xs text-red-600">물방울이 부족해요. {retryCost - myDrops}💧 더 필요해요.</p>}
            {restartError && <p className="text-xs text-red-600">{restartError}</p>}
            <div className="flex gap-3">
              <button
                onClick={() => setConfirmOpen(false)}
                disabled={restarting}
                className="flex-1 py-2 border border-gray-300 rounded-lg text-gray-700 font-semibold text-sm"
              >
                취소
              </button>
              <button
                onClick={confirmRestart}
                disabled={restarting || lackDrops}
                className="flex-1 py-2 bg-amber-500 hover:bg-amber-600 disabled:bg-gray-300 text-white rounded-lg font-semibold text-sm"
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
      <p className="text-sm text-red-600">{message}</p>
      <button onClick={onRetry} className="w-full px-6 py-3 bg-forest-500 text-white rounded-lg font-semibold">
        다시 제출
      </button>
    </div>
  );
}
