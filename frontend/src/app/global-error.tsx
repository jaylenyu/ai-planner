'use client';

import { useEffect } from 'react';
import * as Sentry from '@sentry/nextjs';
import './globals.css';

// 루트 레이아웃 자체가 실패했을 때의 최후 화면. 레이아웃이 렌더링되지 않으므로 html/body 를 직접 그린다.
// 다크 모드는 시스템 설정(prefers-color-scheme)만 따른다(테마 초기화 스크립트가 돌지 않는다).
export default function GlobalError({
  error,
  unstable_retry,
}: {
  error: Error & { digest?: string };
  unstable_retry: () => void;
}) {
  useEffect(() => {
    Sentry.captureException(error);
  }, [error]);

  return (
    <html lang="ko" className="h-full antialiased font-sans">
      <body className="flex min-h-full items-center justify-center bg-bg px-4 text-fg">
        <main id="main" className="grid w-full max-w-md gap-4 py-10">
          <div role="alert" className="grid gap-1 rounded-md border border-danger bg-danger-bg px-4 py-3">
            <h1 className="text-h3 font-extrabold">문제가 발생했습니다</h1>
            <p>일시적인 오류일 수 있어요. 다시 시도해도 계속되면 잠시 후 이용해 주세요.</p>
            {error.digest ? <p className="text-caption text-fg-muted">오류 코드: {error.digest}</p> : null}
          </div>
          <div className="flex flex-wrap gap-2">
            <button
              type="button"
              onClick={() => unstable_retry()}
              className="min-h-11 cursor-pointer rounded-btn bg-brand-600 px-5 font-bold text-on-brand hover:bg-brand-hover"
            >
              다시 시도
            </button>
            {/* 루트 레이아웃이 깨진 상태라 클라이언트 라우팅 대신 전체 새로고침으로 이동한다 */}
            {/* eslint-disable-next-line @next/next/no-html-link-for-pages */}
            <a
              href="/"
              className="inline-flex min-h-11 items-center rounded-btn border border-border-strong px-5 font-bold hover:bg-surface-2"
            >
              홈으로
            </a>
          </div>
        </main>
      </body>
    </html>
  );
}
