/** @type {import('next').NextConfig} */

const imageBaseUrl = process.env.NEXT_PUBLIC_IMAGE_BASE_URL || "http://localhost:8080";
const parsed = new URL(imageBaseUrl);

// ===== Content-Security-Policy (Report-Only) =====
// 앱이 실제로 로드하는 출처만 허용. 값은 빌드/기동 시 env 에서 유도(IP 하드코딩 없음).
// 강제(enforce) + nonce 전환 차단 요인은 docs/frontend/70-policy.md 참고:
//  - Next.js 인라인 부트스트랩 스크립트(self.__next_f.push) → script-src 'unsafe-inline' 필요
//  - 인라인 style 속성/태그 다수(Tailwind 외 style={{}}) → style-src 'unsafe-inline' 필요
//  - nonce 는 요청마다 생성해야 해 middleware 필요 + 모든 페이지 동적 렌더링(정적 최적화 상실)
function originOf(url) {
  try {
    return new URL(url).origin;
  } catch {
    return null;
  }
}
function wsOriginOf(url) {
  try {
    const u = new URL(url);
    return `${u.protocol === "https:" ? "wss:" : "ws:"}//${u.host}`;
  } catch {
    return null;
  }
}

function buildCsp(isDev) {
  const apiOrigin = originOf(process.env.NEXT_PUBLIC_API_BASE_URL || "") || originOf("http://localhost:8080");
  const imgOrigin = originOf(process.env.NEXT_PUBLIC_IMAGE_BASE_URL || "") || originOf("http://localhost:8080");
  // src/lib/websocket.ts: NEXT_PUBLIC_WS_URL 우선, 없으면 API origin 에서 유도(https→wss).
  const wsOrigin = wsOriginOf(process.env.NEXT_PUBLIC_WS_URL || process.env.NEXT_PUBLIC_API_BASE_URL || "http://localhost:8080");
  const uniq = (a) => [...new Set(a.filter(Boolean))];

  const directives = {
    "default-src": ["'self'"],
    // 다음 우편번호 스크립트(AddressSearchButton.tsx)는 t1.daumcdn.net 에서 동적 로드.
    "script-src": uniq(["'self'", "'unsafe-inline'", isDev && "'unsafe-eval'", "https://t1.daumcdn.net", "https://*.daumcdn.net", "https://*.daum.net"]),
    "style-src": ["'self'", "'unsafe-inline'"],
    // next/font/google 은 빌드 시 self-host 되므로 fonts.gstatic.com 불필요.
    "font-src": ["'self'", "data:"],
    // blob: 이미지 압축/미리보기(URL.createObjectURL), data: SVG 배경.
    "img-src": uniq(["'self'", "data:", "blob:", imgOrigin]),
    "media-src": uniq(["'self'", "blob:", imgOrigin]),
    "connect-src": uniq(["'self'", apiOrigin, imgOrigin, wsOrigin, isDev && "ws:", isDev && "wss:"]),
    // YouTube 임베드(PostContent.tsx), 다음 우편번호 레이어.
    "frame-src": ["'self'", "https://www.youtube.com", "https://www.youtube-nocookie.com", "https://*.daum.net", "https://*.daumcdn.net"],
    "object-src": ["'none'"],
    "base-uri": ["'self'"],
    "form-action": ["'self'"],
    "frame-ancestors": ["'self'"],
  };
  return Object.entries(directives)
    .map(([k, v]) => `${k} ${v.join(" ")}`)
    .join("; ");
}

const nextConfig = (phase) => ({
  images: {
    remotePatterns: [
      {
        protocol: parsed.protocol.replace(":", ""),
        hostname: parsed.hostname,
        ...(parsed.port ? { port: parsed.port } : {}),
      },
    ],
  },
  allowedDevOrigins: ["dev.green-office.uk"],
  async headers() {
    // CSP 는 Report-Only 로만 적용(강제 전환은 위반 리포트 확인 후 후속 과제).
    return [
      {
        source: "/:path*",
        headers: [
          { key: "X-Content-Type-Options", value: "nosniff" },
          { key: "Referrer-Policy", value: "strict-origin-when-cross-origin" },
          { key: "X-Frame-Options", value: "SAMEORIGIN" },
          { key: "Content-Security-Policy-Report-Only", value: buildCsp(phase === "phase-development-server") },
          { key: "Permissions-Policy", value: "camera=(self), microphone=(), geolocation=()" },
        ],
      },
    ];
  },
});

module.exports = nextConfig;
