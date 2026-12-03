import type { ReactNode } from 'react';
import { Spinner } from '@/components/ui/spinner';
import { cn } from '@/lib/utils';

interface PlanResultLayoutProps {
  /** 제목 줄. 로딩과 결과가 같은 높이를 쓰도록 이 슬롯 안에서만 바뀐다. */
  header: ReactNode;
  /** 왼쪽(데스크톱) 정사각형 지도. */
  map: ReactNode;
  /** 지도 아래 보조 카드(저장 등). 데스크톱에서만 보이게 하려면 호출 쪽에서 hidden lg:block 을 준다. */
  mapFooter?: ReactNode;
  /** 오른쪽 맨 위 가변 안내(워크스페이스 공유, 반영되지 않은 조건). 지도 위치를 밀지 않도록 오른쪽에만 둔다. */
  notices?: ReactNode;
  summary: ReactNode;
  list: ReactNode;
  busy?: boolean;
  className?: string;
}

/**
 * 일정 결과 화면의 공통 뼈대. 로딩(스켈레톤)과 성공 화면이 정확히 같은 그리드를 쓰기 때문에
 * 생성이 끝나도 지도와 목록의 자리가 움직이지 않는다.
 *
 * 데스크톱: [지도(28rem 정사각형, sticky) + 저장] | [안내 · 요약 · 목록]
 * 모바일: 제목 → 지도 → 안내 → 요약 → 목록
 */
export function PlanResultLayout({ header, map, mapFooter, notices, summary, list, busy, className }: PlanResultLayoutProps) {
  return (
    <section aria-busy={busy || undefined} className={cn('flex flex-col gap-5', className)}>
      <div className="flex min-h-9 flex-wrap items-center justify-between gap-3">{header}</div>
      <div className="grid gap-5 lg:grid-cols-[28rem_minmax(0,1fr)] lg:items-start">
        <div className="mx-auto grid w-full max-w-md min-w-0 content-start gap-5 lg:sticky lg:top-20 lg:mx-0 lg:max-w-none">
          {map}
          {mapFooter}
        </div>
        <div className="grid min-w-0 content-start gap-5">
          {notices}
          {summary}
          {list}
        </div>
      </div>
    </section>
  );
}

/** 지도 자리 표시. MapView 와 같은 정사각형이고, 모바일의 툴바 높이만큼 위 여백을 둬서 지도가 뜰 때 밀리지 않는다. */
export function MapSlotSkeleton({ label = '지도를 불러오는 중', children }: { label?: string; children?: ReactNode }) {
  return (
    <div className="grid gap-2">
      <div aria-hidden="true" className="h-(--ctl-sm) lg:hidden" />
      <div className="relative grid aspect-square place-items-center overflow-hidden rounded-lg border-(length:--bw) border-border bg-map-land px-4 text-center text-caption font-bold text-fg-muted">
        {children ?? <Spinner className="size-6" label={label} />}
      </div>
    </div>
  );
}
