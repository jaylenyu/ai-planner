import * as Sentry from "@sentry/nextjs";
import { NextRequest, NextResponse } from "next/server";

export const runtime = "nodejs";

// CSP Report-Only 위반 수집 엔드포인트. 인증 없이 누구나 호출할 수 있으므로
// 본문 크기·전체/IP 호출 빈도를 제한하고, 로그와 샘플링된 Sentry 이벤트만 남긴다.
const MAX_BODY_BYTES = 8 * 1024;
const WINDOW_MS = 60_000;
const MAX_PER_IP = 20;
const MAX_GLOBAL = 300;
const MAX_TRACKED_IPS = 5_000;
const SENTRY_SAMPLE_RATE = 0.1;

const hits = new Map<string, { count: number; resetAt: number }>();
let globalWindow = { count: 0, resetAt: 0 };

function allow(ip: string, now: number) {
  if (now >= globalWindow.resetAt) globalWindow = { count: 0, resetAt: now + WINDOW_MS };
  if (globalWindow.count >= MAX_GLOBAL) return false;

  const entry = hits.get(ip);
  if (!entry || now >= entry.resetAt) {
    if (hits.size >= MAX_TRACKED_IPS) {
      for (const [key, value] of hits) if (now >= value.resetAt) hits.delete(key);
      if (hits.size >= MAX_TRACKED_IPS) return false;
    }
    hits.set(ip, { count: 1, resetAt: now + WINDOW_MS });
  } else if (entry.count >= MAX_PER_IP) {
    return false;
  } else {
    entry.count += 1;
  }
  globalWindow.count += 1;
  return true;
}

function clip(value: unknown, max = 300) {
  return typeof value === "string" ? value.slice(0, max) : undefined;
}

// report-uri(`csp-report` 객체)와 report-to(`body` 의 camelCase)를 같은 모양으로 정규화한다.
function normalize(raw: unknown) {
  const reports = Array.isArray(raw) ? raw : [raw];
  return reports.slice(0, 10).flatMap((item) => {
    if (!item || typeof item !== "object") return [];
    const record = item as Record<string, unknown>;
    const body = (record["csp-report"] ?? record.body) as Record<string, unknown> | undefined;
    if (!body || typeof body !== "object") return [];
    const line = body["line-number"] ?? body.lineNumber;
    return [
      {
        directive: clip(
          body["effective-directive"] ?? body.effectiveDirective ?? body["violated-directive"],
        ),
        blocked: clip(body["blocked-uri"] ?? body.blockedURL),
        document: clip(body["document-uri"] ?? body.documentURL),
        source: clip(body["source-file"] ?? body.sourceFile),
        line: typeof line === "number" ? line : undefined,
        disposition: clip(body.disposition),
      },
    ];
  });
}

export async function POST(request: NextRequest) {
  const declared = Number(request.headers.get("content-length") ?? "0");
  if (declared > MAX_BODY_BYTES) {
    return new NextResponse(null, { status: 413 });
  }

  const ip = request.headers.get("x-forwarded-for")?.split(",")[0]?.trim() || "unknown";
  if (!allow(ip, Date.now())) {
    return new NextResponse(null, { status: 429 });
  }

  // content-length 가 없거나 거짓일 수 있어 읽은 바이트도 제한한다.
  const reader = request.body?.getReader();
  const chunks: Uint8Array[] = [];
  let total = 0;
  if (reader) {
    for (;;) {
      const { done, value } = await reader.read();
      if (done) break;
      total += value.byteLength;
      if (total > MAX_BODY_BYTES) {
        await reader.cancel();
        return new NextResponse(null, { status: 413 });
      }
      chunks.push(value);
    }
  }

  let parsed: unknown;
  try {
    parsed = JSON.parse(Buffer.concat(chunks).toString("utf8"));
  } catch {
    return new NextResponse(null, { status: 400 });
  }

  for (const report of normalize(parsed)) {
    console.warn("[csp-report]", JSON.stringify(report));
    if (Math.random() < SENTRY_SAMPLE_RATE) {
      Sentry.captureMessage(`CSP violation: ${report.directive ?? "unknown"}`, {
        level: "warning",
        tags: { kind: "csp-report", directive: report.directive },
        extra: report,
      });
    }
  }

  return new NextResponse(null, { status: 204 });
}
