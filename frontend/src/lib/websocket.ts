import { getToken } from "@/lib/auth";

const NULL_CHAR = "\u0000";

const HEARTBEAT_MS = 10000;
const CONNECT_TIMEOUT_MS = 10000;
const RECONNECT_BASE_MS = 5000;
const RECONNECT_MAX_MS = 60000;

/** NEXT_PUBLIC_WS_URL 우선, 없으면 NEXT_PUBLIC_API_BASE_URL 에서 유도(https→wss, http→ws, /api→/ws). */
function resolveWsUrl(): string {
  const explicit = process.env.NEXT_PUBLIC_WS_URL;
  if (explicit) return explicit;
  const api = process.env.NEXT_PUBLIC_API_BASE_URL;
  if (api) {
    try {
      const base = typeof window !== "undefined" ? window.location.origin : undefined;
      const u = base ? new URL(api, base) : new URL(api);
      const proto = u.protocol === "https:" ? "wss:" : "ws:";
      return `${proto}//${u.host}/ws`;
    } catch {
      /* fall through */
    }
  }
  return "ws://localhost:8080/ws";
}

type MessageHandler = (body: string) => void;

export class StompClient {
  private ws: WebSocket | null = null;
  private subscriptions: Map<string, MessageHandler> = new Map();
  private subIdCounter = 0;
  private connected = false;
  private reconnectTimer: ReturnType<typeof setTimeout> | null = null;
  private destroyed = false;
  private reconnectAttempts = 0;
  private connectTimer: ReturnType<typeof setTimeout> | null = null;
  private pingTimer: ReturnType<typeof setInterval> | null = null;
  private deadTimer: ReturnType<typeof setInterval> | null = null;
  private lastRecvAt = 0;
  private connectedAt = 0;

  private clearTimers() {
    if (this.connectTimer) clearTimeout(this.connectTimer);
    if (this.pingTimer) clearInterval(this.pingTimer);
    if (this.deadTimer) clearInterval(this.deadTimer);
    this.connectTimer = null;
    this.pingTimer = null;
    this.deadTimer = null;
  }

  connect() {
    if (this.destroyed) return;

    const token = getToken();
    // 토큰이 없으면 연결하지 않는다(서버가 CONNECT 를 거부). 재연결 루프도 돌리지 않는다.
    if (!token) return;
    const ws = new WebSocket(resolveWsUrl());
    this.ws = ws;
    this.lastRecvAt = Date.now();
    this.connectTimer = setTimeout(() => {
      // CONNECTED 를 못 받으면 끊고 백오프 재연결
      if (!this.connected) ws.close();
    }, CONNECT_TIMEOUT_MS);

    this.ws.onopen = () => {
      // STOMP CONNECT 프레임
      const connectFrame = [
        "CONNECT",
        "accept-version:1.2",
        `Authorization:Bearer ${token}`,
        `heart-beat:${HEARTBEAT_MS},${HEARTBEAT_MS}`,
        "",
        NULL_CHAR,
      ].join("\n");
      ws.send(connectFrame);
    };

    ws.onmessage = (event) => {
      if (this.ws !== ws) return;
      this.lastRecvAt = Date.now();
      const data = typeof event.data === "string" ? event.data : "";
      const command = data.split("\n")[0];

      if (command === "ERROR") {
        // 인증 실패 등. 재연결은 onclose 의 백오프가 담당(핫루프 방지)
        ws.close();
        return;
      }

      if (command === "CONNECTED") {
        this.connected = true;
        this.connectedAt = Date.now();
        if (this.connectTimer) clearTimeout(this.connectTimer);
        this.connectTimer = null;
        this.setupHeartbeat(ws, data);
        // 연결 후 대기중인 구독 재등록
        this.subscriptions.forEach((handler, dest) => {
          this.sendSubscribe(dest);
        });
        return;
      }

      if (command === "MESSAGE") {
        // 헤더와 바디 분리
        const parts = data.split("\n\n");
        if (parts.length < 2) return;
        const body = parts.slice(1).join("\n\n").replace(NULL_CHAR, "");
        // destination 헤더에서 구독 매칭
        const headerLines = parts[0].split("\n");
        let destination = "";
        for (const line of headerLines) {
          if (line.startsWith("destination:")) {
            destination = line.substring("destination:".length);
            break;
          }
        }
        const handler = this.subscriptions.get(destination);
        if (handler) handler(body);
      }
    };

    ws.onclose = () => {
      if (this.ws !== ws) return;
      this.connected = false;
      this.clearTimers();
      this.ws = null;
      // 30초 넘게 유지된 연결이 끊긴 경우에만 백오프를 초기화(CONNECT 직후 ERROR/거부가 반복되는 핫루프 방지)
      if (this.connectedAt && Date.now() - this.connectedAt > 30000) this.reconnectAttempts = 0;
      this.connectedAt = 0;
      if (this.destroyed) return;
      // 토큰이 없으면 재연결하지 않는다
      if (!getToken()) return;
      const delay = Math.min(RECONNECT_BASE_MS * Math.pow(2, this.reconnectAttempts), RECONNECT_MAX_MS);
      this.reconnectAttempts++;
      this.reconnectTimer = setTimeout(() => this.connect(), delay);
    };

    ws.onerror = () => {
      // onclose가 이어서 호출됨
    };
  }

  /** CONNECTED 의 heart-beat 헤더로 협상. 서버가 0 이면 해당 방향은 끈다. */
  private setupHeartbeat(ws: WebSocket, frame: string) {
    let sx = 0;
    let sy = 0;
    for (const line of frame.split("\n")) {
      if (line.startsWith("heart-beat:")) {
        const [a, b] = line.substring("heart-beat:".length).split(",");
        sx = parseInt(a, 10) || 0;
        sy = parseInt(b, 10) || 0;
        break;
      }
    }
    // 내가 보낼 주기: max(내 cx, 서버가 받고 싶은 sy)
    if (sy > 0) {
      const outMs = Math.max(HEARTBEAT_MS, sy);
      this.pingTimer = setInterval(() => {
        if (ws.readyState === WebSocket.OPEN) ws.send("\n");
      }, outMs);
    }
    // 서버가 보낼 주기: max(서버 sx, 내 cy). 2배 동안 아무것도 못 받으면 죽은 연결
    if (sx > 0) {
      const inMs = Math.max(HEARTBEAT_MS, sx);
      this.deadTimer = setInterval(() => {
        if (Date.now() - this.lastRecvAt > inMs * 2) ws.close();
      }, inMs);
    }
  }

  subscribe(destination: string, handler: MessageHandler) {
    this.subscriptions.set(destination, handler);
    if (this.connected) {
      this.sendSubscribe(destination);
    }
  }

  private sendSubscribe(destination: string) {
    if (!this.ws || this.ws.readyState !== WebSocket.OPEN) return;
    const id = `sub-${this.subIdCounter++}`;
    const frame = [
      "SUBSCRIBE",
      `id:${id}`,
      `destination:${destination}`,
      "",
      NULL_CHAR,
    ].join("\n");
    this.ws.send(frame);
  }

  disconnect() {
    this.destroyed = true;
    if (this.reconnectTimer) clearTimeout(this.reconnectTimer);
    this.clearTimers();
    if (this.ws) {
      const ws = this.ws;
      this.ws = null;
      if (ws.readyState === WebSocket.OPEN) {
        ws.send(["DISCONNECT", "", NULL_CHAR].join("\n"));
      }
      ws.close();
    }
    this.connected = false;
    this.subscriptions.clear();
  }

  isConnected() {
    return this.connected;
  }
}
