'use client';

import { Card } from '@/components/ui/card';
import { Skeleton } from '@/components/ui/skeleton';

/** 결과 화면의 요약 카드 자리. PlanResultLayout 의 summary 슬롯에 들어간다. */
export function SummarySkeleton() {
  return (
    <Card>
      <Skeleton className="mb-3 h-4 w-11/12" />
      <Skeleton className="mb-4 h-4 w-2/3" />
      <div className="flex gap-2">
        <Skeleton className="h-6 w-24 rounded-pill" />
        <Skeleton className="h-6 w-20 rounded-pill" />
      </div>
    </Card>
  );
}

/** 결과 화면의 일정 목록 자리. 스크린리더에는 숨기고 상위 영역이 aria-busy 로 알린다. */
export function ScheduleSkeleton() {
  return (
    <div className="grid gap-3">
      {[1, 2, 3, 4].map((i) => (
        <div key={i} className="grid grid-cols-[3.5rem_minmax(0,1fr)] gap-3">
          <Skeleton className="mt-4 h-5 w-12" />
          <Card>
            <div className="mb-3 flex items-center gap-2">
              <Skeleton className="size-6 rounded-full" />
              <Skeleton className="h-6 w-16 rounded-pill" />
            </div>
            <Skeleton className="mb-2 h-5 w-2/3" />
            <Skeleton className="h-3 w-1/2" />
          </Card>
        </div>
      ))}
    </div>
  );
}
