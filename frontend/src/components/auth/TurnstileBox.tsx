"use client";

import { Turnstile } from "@marsidev/react-turnstile";

// 사이트키가 없으면 Cloudflare 테스트 키(항상 통과)로 동작한다. 클라이언트는 토큰이 있어야 가입 요청을 보내므로
// 위젯을 숨기면 가입이 막히고, 백엔드는 시크릿 키가 없으면 검증을 우회하는 현재 prod 흐름과 호환되게 유지한다.
// 프로덕션에서 키가 없으면 경고만 남기고, 실패시키는 빌드 검사는 REQUIRE_PUBLIC_ENV=1 일 때 next.config.ts 가 한다.
const TEST_SITE_KEY = "1x00000000000000000000AA";
const TURNSTILE_SITE_KEY = process.env.NEXT_PUBLIC_TURNSTILE_SITE_KEY || TEST_SITE_KEY;
if (
  typeof window !== "undefined" &&
  process.env.NODE_ENV === "production" &&
  !process.env.NEXT_PUBLIC_TURNSTILE_SITE_KEY
) {
  console.warn("[turnstile] NEXT_PUBLIC_TURNSTILE_SITE_KEY 가 없어 테스트 사이트키를 사용합니다.");
}

interface TurnstileBoxProps {
  onToken: (token: string) => void;
}

/**
 * Cloudflare Turnstile 위젯 자리. 위젯(높이 65px)이 뜨기 전에도 78px 를 예약해 레이아웃이 밀리지 않게 한다.
 * 테마는 auto(시스템/수동 다크 따름). 위젯을 다시 그리려면 부모에서 key 를 바꾼다.
 */
export function TurnstileBox({ onToken }: TurnstileBoxProps) {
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
