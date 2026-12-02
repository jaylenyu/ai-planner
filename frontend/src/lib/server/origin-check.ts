import "server-only";
import { NextRequest, NextResponse } from "next/server";

const STATE_CHANGING_METHODS = new Set(["POST", "PUT", "PATCH", "DELETE"]);

function normalizeOrigin(value: string | undefined | null) {
  if (!value) return null;
  try {
    return new URL(value).origin;
  } catch {
    return null;
  }
}

function getForwardedOrigin(request: NextRequest) {
  const host =
    request.headers.get("x-forwarded-host") ?? request.headers.get("host");
  if (!host) return null;

  const proto =
    request.headers.get("x-forwarded-proto")?.split(",")[0]?.trim() ??
    request.nextUrl.protocol.replace(":", "");
  return normalizeOrigin(`${proto}://${host.split(",")[0]?.trim()}`);
}

function allowedOrigins(request: NextRequest) {
  return new Set(
    [
      request.nextUrl.origin,
      getForwardedOrigin(request),
      normalizeOrigin(process.env.FRONTEND_URL),
      normalizeOrigin(process.env.APP_URL),
      normalizeOrigin(process.env.NEXT_PUBLIC_SITE_URL),
    ].filter((v): v is string => Boolean(v)),
  );
}

/**
 * 상태 변경 메서드(POST/PUT/PATCH/DELETE)의 CSRF 방어(fail-closed).
 * - Origin 이 있으면 허용 목록과 정확히 일치해야 한다.
 * - Origin 이 없으면 `Sec-Fetch-Site: same-origin` 일 때만 통과한다. 그 외(헤더 없음 포함)는 거부.
 * GET/HEAD/OPTIONS 는 검사하지 않는다.
 */
export function isTrustedOrigin(request: NextRequest) {
  if (!STATE_CHANGING_METHODS.has(request.method)) return true;

  const origin = request.headers.get("origin");
  if (origin) return allowedOrigins(request).has(origin);

  return request.headers.get("sec-fetch-site") === "same-origin";
}

/** 신뢰할 수 없으면 403 응답을, 통과면 null 을 돌려준다. */
export function rejectUntrustedOrigin(request: NextRequest) {
  if (isTrustedOrigin(request)) return null;
  return NextResponse.json(
    { message: "허용되지 않은 요청입니다." },
    { status: 403 },
  );
}
