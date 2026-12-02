import { cookies } from "next/headers";
import { NextRequest, NextResponse } from "next/server";
import { ADMIN_ACCESS_COOKIE, ADMIN_REFRESH_COOKIE } from "@/lib/admin-cookie";
import {
  ADMIN_ACCESS_COOKIE_MAX_AGE,
  ADMIN_REFRESH_COOKIE_MAX_AGE,
  getAdminCookieOptions,
  verifyAdminAccessToken,
} from "@/lib/server/admin-session";
import { getBackendInternalUrl } from "@/lib/server/api-url";
import { rejectUntrustedOrigin } from "@/lib/server/origin-check";

export const runtime = "nodejs";

async function refreshAdminSession(refreshToken: string | undefined) {
  if (!refreshToken) {
    return null;
  }

  const backendUrl = getBackendInternalUrl();
  const response = await fetch(`${backendUrl}/auth/refresh`, {
    method: "POST",
    headers: { "Content-Type": "application/json" },
    body: JSON.stringify({ refresh_token: refreshToken }),
    cache: "no-store",
  });

  if (!response.ok) {
    return null;
  }

  const data = (await response.json()) as {
    access_token: string;
    refresh_token: string;
  };
  const payload = verifyAdminAccessToken(data.access_token);
  if (!payload) {
    return null;
  }

  return data;
}

// 세그먼트 허용 문자. `.`/`..`, 빈 값, `/`, `\\`, 제어문자, 퍼센트 인코딩 잔여물은 모두 여기서 걸러진다.
const SAFE_SEGMENT = /^[A-Za-z0-9_~-]+(?:\.[A-Za-z0-9_~-]+)*$/;
// 원본 경로에 인코딩된 점/슬래시/역슬래시/NUL 이 있으면 라우터가 디코딩한 값과 무관하게 거부한다.
const ENCODED_TRAVERSAL = /%(?:2e|2f|5c|00)/i;

function buildAdminTarget(request: NextRequest, path: string[]) {
  if (path.length === 0 || ENCODED_TRAVERSAL.test(request.nextUrl.pathname)) {
    return null;
  }
  if (!path.every((segment) => SAFE_SEGMENT.test(segment))) {
    return null;
  }

  const base = new URL(`${getBackendInternalUrl()}/admin/`);
  const target = new URL(path.join("/"), base);
  // 최종 확인: 같은 오리진이고 pathname 이 백엔드 admin 접두 아래여야 한다.
  if (target.origin !== base.origin || !target.pathname.startsWith(base.pathname)) {
    return null;
  }
  target.search = request.nextUrl.search;
  return target;
}

async function forwardAdminRequest(
  request: NextRequest,
  target: URL,
  accessToken: string,
  body: string | undefined,
) {

  return fetch(target, {
    method: request.method,
    headers: {
      "Content-Type": request.headers.get("content-type") ?? "application/json",
      Authorization: `Bearer ${accessToken}`,
    },
    ...(body !== undefined ? { body } : {}),
    cache: "no-store",
  });
}

async function handle(request: NextRequest, params: { path: string[] }) {
  const untrusted = rejectUntrustedOrigin(request);
  if (untrusted) return untrusted;

  const target = buildAdminTarget(request, params.path);
  if (!target) {
    return NextResponse.json(
      { message: "잘못된 요청 경로입니다." },
      { status: 400 },
    );
  }

  const cookieStore = await cookies();
  const accessToken = cookieStore.get(ADMIN_ACCESS_COOKIE)?.value;
  const refreshToken = cookieStore.get(ADMIN_REFRESH_COOKIE)?.value;

  const body =
    request.method === "GET" || request.method === "HEAD"
      ? undefined
      : await request.text();

  let refreshedTokens: { access_token: string; refresh_token: string } | null =
    null;
  let tokenForRequest = accessToken;

  if (!tokenForRequest) {
    refreshedTokens = await refreshAdminSession(refreshToken);
    tokenForRequest = refreshedTokens?.access_token;
  }

  if (!tokenForRequest) {
    const unauthorized = NextResponse.json(
      { message: "관리자 인증이 필요합니다." },
      { status: 401 },
    );
    unauthorized.cookies.set(ADMIN_ACCESS_COOKIE, "", getAdminCookieOptions(0));
    unauthorized.cookies.set(
      ADMIN_REFRESH_COOKIE,
      "",
      getAdminCookieOptions(0),
    );
    return unauthorized;
  }

  let response = await forwardAdminRequest(
    request,
    target,
    tokenForRequest,
    body,
  );

  if (response.status === 401) {
    refreshedTokens = await refreshAdminSession(refreshToken);
    if (!refreshedTokens) {
      const unauthorized = NextResponse.json(
        { message: "관리자 인증이 만료되었습니다." },
        { status: 401 },
      );
      unauthorized.cookies.set(
        ADMIN_ACCESS_COOKIE,
        "",
        getAdminCookieOptions(0),
      );
      unauthorized.cookies.set(
        ADMIN_REFRESH_COOKIE,
        "",
        getAdminCookieOptions(0),
      );
      return unauthorized;
    }

    response = await forwardAdminRequest(
      request,
      target,
      refreshedTokens.access_token,
      body,
    );
  }

  const text = await response.text();
  const nextResponse = new NextResponse(text, {
    status: response.status,
    headers: {
      "Content-Type":
        response.headers.get("content-type") ?? "application/json",
    },
  });

  if (refreshedTokens) {
    nextResponse.cookies.set(
      ADMIN_ACCESS_COOKIE,
      refreshedTokens.access_token,
      getAdminCookieOptions(ADMIN_ACCESS_COOKIE_MAX_AGE),
    );
    nextResponse.cookies.set(
      ADMIN_REFRESH_COOKIE,
      refreshedTokens.refresh_token,
      getAdminCookieOptions(ADMIN_REFRESH_COOKIE_MAX_AGE),
    );
  }

  return nextResponse;
}

export async function GET(
  request: NextRequest,
  { params }: { params: Promise<{ path: string[] }> },
) {
  return handle(request, await params);
}

export async function POST(
  request: NextRequest,
  { params }: { params: Promise<{ path: string[] }> },
) {
  return handle(request, await params);
}

export async function PATCH(
  request: NextRequest,
  { params }: { params: Promise<{ path: string[] }> },
) {
  return handle(request, await params);
}

export async function DELETE(
  request: NextRequest,
  { params }: { params: Promise<{ path: string[] }> },
) {
  return handle(request, await params);
}
