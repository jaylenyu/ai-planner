import * as React from 'react';

import { cn } from '@/lib/utils';
import { Chip, typeColor } from '@/components/ui/badge';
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
  /** 유형 칩 앞에 붙는 순서 번호(지도 마커 번호와 같다). */
  index?: number;
  /** 칩 줄 오른쪽 끝에 놓는 보조 표시(출처 배지 등). */
  badge?: React.ReactNode;
  /** 선택 버튼 바깥(카드 안쪽 아래)에 놓는 동작. 버튼 안에 버튼을 중첩하지 않기 위한 자리. */
  actions?: React.ReactNode;
  /** 주면 이 순번(0부터)에 맞춰 순차 등장한다. 목록이 새로 나타날 때만 준다. */
  enterIndex?: number;
}

const enterStyle = (i?: number) => (i === undefined ? undefined : ({ '--i': i } as React.CSSProperties));

/** 일정 한 건. 유형은 색 + 아이콘 + 라벨 칩으로 표시한다. 시간은 tabular-nums. */
export function TimelineStop({
  time,
  name,
  type,
  meta,
  selected,
  onSelect,
  index,
  badge,
  actions,
  enterIndex,
}: TimelineStopProps) {
  const body = (
    <>
      <span className="flex items-center gap-2">
        {index !== undefined ? (
          <span
            className={cn(
              'tnum grid size-6 shrink-0 place-items-center rounded-full bg-(--c) text-caption font-extrabold text-on-type',
              typeColor[type],
            )}
          >
            {index}
          </span>
        ) : null}
        <Chip type={type} />
        {badge ? <span className="ml-auto">{badge}</span> : null}
      </span>
      <span className="my-1.5 block text-[1.0625rem] font-extrabold text-balance">{name}</span>
      {meta ? <span className="flex flex-wrap items-center gap-x-2.5 gap-y-1.5 text-caption text-fg-muted">{meta}</span> : null}
    </>
  );
  return (
    <li
      className={cn('grid grid-cols-[3.5rem_minmax(0,1fr)] gap-3', enterIndex !== undefined && 'animate-stagger-in')}
      style={enterStyle(enterIndex)}
    >
      <span className="tnum pt-4 text-[1.0625rem] font-extrabold">{time}</span>
      <div
        className={cn(
          'min-w-0 rounded-md border-(length:--bw) border-border bg-surface transition-colors duration-(--dur-fast)',
          selected && 'border-brand-500 bg-brand-50',
        )}
      >
        {onSelect ? (
          <button
            type="button"
            onClick={onSelect}
            aria-pressed={selected}
            className={cn(
              'block w-full cursor-pointer rounded-md px-4 py-3 text-left transition-transform duration-(--dur-fast) active:scale-[0.99]',
              !selected && 'hover:bg-surface-2',
            )}
          >
            {body}
          </button>
        ) : (
          <div className="px-4 py-3">{body}</div>
        )}
        {actions ? <div className="px-4 pb-3">{actions}</div> : null}
      </div>
    </li>
  );
}

/** 일정 사이 이동 구간(점선 + 거리/시간 텍스트). 장식 선과 함께 반드시 텍스트를 둔다. */
export function TimelineHop({ children, enterIndex }: { children: React.ReactNode; enterIndex?: number }) {
  return (
    <li
      className={cn('grid min-h-7 grid-cols-[3.5rem_minmax(0,1fr)] items-center gap-3', enterIndex !== undefined && 'animate-stagger-in')}
      style={enterStyle(enterIndex)}
    >
      <span className="tnum col-start-2 flex items-center gap-2 pl-1.5 text-caption font-bold text-fg-muted">
        <span aria-hidden="true" className="h-5 border-l-2 border-dashed border-brand-500" />
        {children}
      </span>
    </li>
  );
}
