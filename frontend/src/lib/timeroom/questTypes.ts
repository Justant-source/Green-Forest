/** 퀘스트 컴포넌트 공통 계약. 각 퀘스트는 QuestRunnerProps 를 받는 default export 컴포넌트다. */
export interface QuestAttempt {
  attemptId: number;
  questKey: string;
  attemptNo: number;
  /** 서버가 발급한 payload. 키가 "_" 로 시작하는 항목(정답 등)은 내려오지 않는다. */
  payload: Record<string, unknown>;
  /** 서버 기준 시작 시각(ISO/KST wall). 표시용이며 판정은 서버가 한다. */
  startedAt: string;
}

export interface QuestRunnerProps {
  attempt: QuestAttempt;
  /** 제출. 서버가 점수를 판정해 돌려준다. 한 시도에 한 번만 호출. 실패 시 reject(재시도 가능). */
  onSubmit: (submission: Record<string, unknown>) => Promise<{ score: number; best: number; improved: boolean }>;
  /** 결과 확인 후 허브로 돌아가기. */
  onClose: () => void;
  /** 재도전(물방울 차감) 후 새 시도를 발급받는다. 지원하는 퀘스트만 사용. */
  onRestart?: () => Promise<void>;
  /** 게임 시작 버튼 직후 호출. 서버 시작 시각을 기록한다(멱등). reject 되면 게임을 시작하지 않는다. 미지원 퀘스트는 생략. */
  onBegin?: () => Promise<void>;
  /** 랭킹 화면으로 이동. */
  onRanking?: () => void;
  retryCost?: number;
  myDrops?: number;
}
