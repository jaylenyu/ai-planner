import * as React from 'react';

import { cn } from '@/lib/utils';
import { Chip } from '@/components/ui/badge';
import type { PlanItemType } from '@/components/ui/type-icon';

export function Timeline({ className, ...props }: React.OlHTMLAttributes<HTMLOListElement>) {
  return <ol className={cn('grid list-none gap-0', className)} {...props} />;
}

export interface TimelineStopProps {
  time: React.ReactNode;
  name: React.ReactNode;
  type: PlanItemType;
  /** 주소, 거리 등 한 줄 부가 정보 */
  meta?: React.ReactNode;
  selected?: boolean;
  /** 주면 본문 전체가 버튼이 된다(지도와 연동하는 목록용). */
  onSelect?: () => void;
}

/** 일정 한 건. 유형은 색 + 아이콘 + 라벨 칩으로 표시한다. 시간은 tabular-nums. */
export function TimelineStop({ time, name, type, meta, selected, onSelect }: TimelineStopProps) {
  const body = (
    <>
      <Chip type={type} />
      <span className="my-1.5 block text-[1.0625rem] font-extrabold text-balance">{name}</span>
      {meta ? <span className="flex flex-wrap items-center gap-x-2.5 gap-y-1.5 text-caption text-fg-muted">{meta}</span> : null}
    </>
  );
  const bodyClass = cn(
    'block w-full min-w-0 rounded-md border-(length:--bw) border-border bg-surface px-4 py-3 text-left transition-colors duration-(--dur-fast)',
    selected && 'border-brand-500 bg-brand-50',
  );
  return (
    <li className="grid grid-cols-[3.5rem_minmax(0,1fr)] gap-3">
      <span className="tnum pt-4 text-[1.0625rem] font-extrabold">{time}</span>
      {onSelect ? (
        <button
          type="button"
          onClick={onSelect}
          aria-pressed={selected}
          className={cn(bodyClass, 'cursor-pointer', !selected && 'hover:bg-surface-2')}
        >
          {body}
        </button>
      ) : (
        <div className={bodyClass}>{body}</div>
      )}
    </li>
  );
}

/** 일정 사이 이동 구간(점선 + 거리/시간 텍스트). 장식 선과 함께 반드시 텍스트를 둔다. */
export function TimelineHop({ children }: { children: React.ReactNode }) {
  return (
    <li className="grid min-h-7 grid-cols-[3.5rem_minmax(0,1fr)] items-center gap-3">
      <span className="tnum col-start-2 flex items-center gap-2 pl-1.5 text-caption font-bold text-fg-muted">
        <span aria-hidden="true" className="h-5 border-l-2 border-dashed border-brand-500" />
        {children}
      </span>
    </li>
  );
}
