"use client";

import { Turnstile } from "@marsidev/react-turnstile";

const TURNSTILE_SITE_KEY =
  process.env.NEXT_PUBLIC_TURNSTILE_SITE_KEY ?? "1x00000000000000000000AA";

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
