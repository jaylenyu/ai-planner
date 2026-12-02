'use client';

import { useEffect } from 'react';
import * as Sentry from '@sentry/nextjs';

import { Alert } from '@/components/ui/alert';
import { Button } from '@/components/ui/button';
import { cn } from '@/lib/utils';

export interface RouteErrorProps {
  error: Error & { digest?: string };
  /** error.tsx 의 unstable_retry: 세그먼트를 다시 가져와 렌더링한다. */
  onRetry: () => void;
  /** 되돌아갈 화면. 기본은 홈. */
  homeHref?: string;
  homeLabel?: string;
  /** 이미 <main> 안에 렌더링되는 화면(admin)이면 true: div 로 그린다. */
  embedded?: boolean;
  className?: string;
}

/**
 * error.tsx 공통 화면. 오류 문구는 서버 오류 상세를 노출하지 않고(digest 만 참고용),
 * 재시도 버튼과 홈 링크를 둔다. role="alert" 는 ui/alert 가 붙인다.
 */
export function RouteError({
  error,
  onRetry,
  homeHref = '/',
  homeLabel = '홈으로',
  embedded = false,
  className,
}: RouteErrorProps) {
  useEffect(() => {
    Sentry.captureException(error);
  }, [error]);

  const Wrapper = embedded ? 'div' : 'main';
  return (
    <Wrapper
      id={embedded ? undefined : 'main'}
      className={cn('mx-auto flex min-h-[50vh] w-full max-w-190 items-center px-4 py-10 sm:px-6', className)}
    >
      <div className="grid w-full gap-4">
        <Alert variant="bad" title="문제가 발생했습니다">
          <p className="mt-1">일시적인 오류일 수 있어요. 다시 시도해도 계속되면 잠시 후 이용해 주세요.</p>
          {error.digest ? <p className="mt-1 text-caption text-fg-muted">오류 코드: {error.digest}</p> : null}
        </Alert>
        <div className="flex flex-wrap gap-2">
          <Button type="button" onClick={onRetry}>
            다시 시도
          </Button>
          <Button asChild variant="ghost">
            <a href={homeHref}>{homeLabel}</a>
          </Button>
        </div>
      </div>
    </Wrapper>
  );
}
