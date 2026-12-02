import { withSentryConfig } from '@sentry/nextjs';
import type { NextConfig } from 'next';

// 공개 빌드 변수 누락 검사. CI 의 frontend build 는 이 값들 없이 빌드하므로 기본은 검사하지 않고,
// 배포 이미지를 만드는 frontend/Dockerfile 에서만 REQUIRE_PUBLIC_ENV=1 로 켠다.
if (process.env.REQUIRE_PUBLIC_ENV === '1') {
  const missing = ['NEXT_PUBLIC_TURNSTILE_SITE_KEY', 'NEXT_PUBLIC_SITE_URL'].filter(
    (name) => !process.env[name]?.trim(),
  );
  if (missing.length > 0) {
    throw new Error(
      `REQUIRE_PUBLIC_ENV=1 인데 필수 빌드 변수가 없습니다: ${missing.join(', ')} (Docker build-arg 로 전달하세요)`,
    );
  }
}

const rawApiUrl = process.env.NEXT_PUBLIC_API_URL ?? 'http://localhost:4000';
const normalizedApiUrl = rawApiUrl.replace(/\/+$/, '');
const backendApiBaseUrl = normalizedApiUrl.endsWith('/api')
  ? normalizedApiUrl
  : `${normalizedApiUrl}/api`;

// 자체 API 출처(절대 URL 일 때만 connect-src 에 추가). 상대/로컬 값이면 'self' 로 충분하다.
const apiOrigin = (() => {
  try {
    return new URL(normalizedApiUrl).origin;
  } catch {
    return null;
  }
})();

const isDev = process.env.NODE_ENV === 'development';

/**
 * Content-Security-Policy-Report-Only (enforce 아님). 위반은 /api/csp-report 로 수집한다.
 *
 * script-src/style-src 의 'unsafe-inline' 은 Report-Only 단계의 임시 허용이다.
 * 레이아웃의 테마 초기화·GA 인라인 스크립트와 JSON-LD 가 인라인이다. Next 16 문서상 nonce 는
 * proxy 에서 요청마다 생성하고 "모든 페이지를 동적 렌더링"해야 적용된다(정적 페이지는 빌드 시점에
 * 헤더가 없어 nonce 를 못 넣는다). 지금은 랜딩/약관 등이 정적이라 비용이 크다.
 * enforce 전환 시 할 일: (1) proxy matcher 를 전 페이지로 넓히고 nonce + 'strict-dynamic' 적용,
 *   페이지들을 동적 렌더링으로 전환(또는 인라인 스크립트를 해시로 허용), (2) 'unsafe-inline' 제거,
 *   (3) style-src 의 인라인 스타일(React style 속성) 사용처 점검, (4) 위반 리포트가 0 에 수렴하는지 확인.
 * 'unsafe-eval' 은 dev(React 디버깅)에서만 허용한다.
 */
const contentSecurityPolicy = [
  "default-src 'self'",
  // Toss SDK(js.tosspayments.com), Naver 지도(oapi.map.naver.com 및 하위 로더 *.pstatic.net),
  // Turnstile(challenges.cloudflare.com), GA4(googletagmanager.com)
  `script-src 'self' 'unsafe-inline'${isDev ? " 'unsafe-eval'" : ''} https://js.tosspayments.com https://oapi.map.naver.com https://*.pstatic.net https://challenges.cloudflare.com https://www.googletagmanager.com`,
  "style-src 'self' 'unsafe-inline'",
  // 지도 타일/마커 이미지(*.pstatic.net, *.naver.com, *.naver.net), GA 비콘
  "img-src 'self' data: blob: https://*.pstatic.net https://*.naver.com https://*.naver.net https://www.googletagmanager.com https://*.google-analytics.com",
  // Pretendard 는 자체 호스팅
  "font-src 'self' data:",
  [
    "connect-src 'self'",
    apiOrigin,
    'https://*.ingest.sentry.io https://*.ingest.us.sentry.io', // Sentry
    'https://*.google-analytics.com https://*.analytics.google.com https://www.googletagmanager.com', // GA4
    'https://*.tosspayments.com', // Toss API/이벤트
    'https://oapi.map.naver.com https://*.naver.com https://*.naver.net https://*.pstatic.net', // 지도
    'https://challenges.cloudflare.com',
  ]
    .filter(Boolean)
    .join(' '),
  // Toss 결제창 iframe, Turnstile 위젯 iframe
  'frame-src https://*.tosspayments.com https://challenges.cloudflare.com',
  "worker-src 'self' blob:",
  "object-src 'none'",
  "base-uri 'self'",
  "form-action 'self'",
  "frame-ancestors 'none'",
  'report-uri /api/csp-report',
  'report-to csp-endpoint',
].join('; ');

const nextConfig: NextConfig = {
  output: 'standalone',
  poweredByHeader: false,
  // 클라이언트 번들 소스맵을 공개 배포하지 않는다(Sentry 업로드는 withSentryConfig 가 별도 처리).
  productionBrowserSourceMaps: false,
  images: {
    unoptimized: true,
  },
  async rewrites() {
    return {
      fallback: [
        {
          source: '/api/:path*',
          destination: `${backendApiBaseUrl}/:path*`,
        },
      ],
    };
  },
  headers: async () => [
    {
      source: '/(.*)',
      headers: [
        { key: 'X-Content-Type-Options', value: 'nosniff' },
        { key: 'X-Frame-Options', value: 'DENY' },
        { key: 'Referrer-Policy', value: 'strict-origin-when-cross-origin' },
        // 프록시(nginx)가 이미 HSTS 를 내보내면 중복이지만 동일 값이라 무해하다.
        {
          key: 'Strict-Transport-Security',
          value: 'max-age=31536000; includeSubDomains',
        },
        {
          key: 'Permissions-Policy',
          value:
            'camera=(), microphone=(), geolocation=(), payment=(self "https://*.tosspayments.com"), usb=(), bluetooth=(), serial=(), midi=(), accelerometer=(), gyroscope=(), magnetometer=(), interest-cohort=()',
        },
        { key: 'Reporting-Endpoints', value: 'csp-endpoint="/api/csp-report"' },
        { key: 'Content-Security-Policy-Report-Only', value: contentSecurityPolicy },
      ],
    },
  ],
};

export default withSentryConfig(nextConfig, {
  sourcemaps: { deleteSourcemapsAfterUpload: true },
});
