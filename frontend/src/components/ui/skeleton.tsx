import * as React from 'react';

import { cn } from '@/lib/utils';

/**
 * 단색 pulse. 그라데이션 shimmer 는 쓰지 않는다(그라데이션은 랜딩 히어로 전용).
 * prefers-reduced-motion 이면 전역 규칙이 애니메이션을 멈춘다.
 * 감싸는 영역에 aria-busy="true" 와 sr-only 로딩 문구를 두고, 스켈레톤 자체는 스크린리더에서 숨긴다.
 */
export function Skeleton({ className, ...props }: React.HTMLAttributes<HTMLDivElement>) {
  return <div aria-hidden="true" className={cn('animate-pulse rounded-sm bg-border', className)} {...props} />;
}
