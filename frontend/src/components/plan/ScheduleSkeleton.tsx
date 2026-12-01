'use client';

import { Card } from '@/components/ui/card';
import { Skeleton } from '@/components/ui/skeleton';

/** 결과 화면과 같은 배치(목록 + 오른쪽 요약)의 스켈레톤. 스크린리더에는 숨기고 상위 영역이 aria-busy 로 알린다. */
export function ScheduleSkeleton() {
  return (
    <div className="grid gap-5 lg:grid-cols-[minmax(0,1fr)_22rem] lg:items-start">
      <Card className="lg:col-start-2">
        <Skeleton className="mb-3 h-4 w-11/12" />
        <Skeleton className="mb-4 h-4 w-2/3" />
        <div className="flex gap-2">
          <Skeleton className="h-6 w-24 rounded-pill" />
          <Skeleton className="h-6 w-20 rounded-pill" />
        </div>
      </Card>
      <div className="grid gap-3 lg:col-start-1 lg:row-start-1">
        {[1, 2, 3].map((i) => (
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
    </div>
  );
}
