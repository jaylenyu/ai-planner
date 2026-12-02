"use client";

import { Turnstile } from "@marsidev/react-turnstile";

// Cloudflare 테스트 사이트키(항상 통과)는 개발/테스트에서만 쓴다. 프로덕션 빌드에 키가 없으면
// 테스트 키로 조용히 동작하지 않고 위젯을 렌더하지 않는다(빌드 단계 검사는 next.config.ts 의 REQUIRE_PUBLIC_ENV).
const TURNSTILE_SITE_KEY =
  process.env.NEXT_PUBLIC_TURNSTILE_SITE_KEY ||
  (process.env.NODE_ENV === "production" ? "" : "1x00000000000000000000AA");

interface TurnstileBoxProps {
  onToken: (token: string) => void;
}

/**
 * Cloudflare Turnstile 위젯 자리. 위젯(높이 65px)이 뜨기 전에도 78px 를 예약해 레이아웃이 밀리지 않게 한다.
 * 테마는 auto(시스템/수동 다크 따름). 위젯을 다시 그리려면 부모에서 key 를 바꾼다.
 */
export function TurnstileBox({ onToken }: TurnstileBoxProps) {
  if (!TURNSTILE_SITE_KEY) return null;

  return (
    <div className="h-19.5 w-full overflow-hidden">
      <Turnstile
        siteKey={TURNSTILE_SITE_KEY}
        onSuccess={(token) => onToken(token)}
        onError={() => onToken("")}
        onExpire={() => onToken("")}
        options={{
          theme: "auto",
          refreshExpired: "auto",
          size: "flexible",
        }}
      />
    </div>
  );
}
