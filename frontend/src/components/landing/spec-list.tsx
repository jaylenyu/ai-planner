import * as React from 'react';

import { cn } from '@/lib/utils';

export interface SpecRow {
  label: string;
  value: string;
  detail: string;
  /** 유료 항목은 값만 브랜드 색으로 구분한다 */
  paid?: boolean;
}

/** 3열 스펙 행 리스트(표가 아님). 좁은 화면에서는 라벨/설명이 왼쪽, 값이 오른쪽 2열이 된다. */
export function SpecList({ rows }: { rows: SpecRow[] }) {
  return (
    <ul className="overflow-hidden rounded-lg border-(length:--bw) border-border bg-surface">
      {rows.map((r) => (
        <li
          key={r.label}
          className="grid min-h-(--row-h) grid-cols-[minmax(0,1fr)_auto] items-center gap-x-4 gap-y-0.5 px-4 py-4.5 not-first:border-t-(length:--bw) not-first:border-border sm:grid-cols-[1.1fr_0.7fr_1.4fr] sm:gap-4 sm:px-7 sm:py-5"
        >
          <span className="col-start-1 row-start-1 font-bold sm:col-auto sm:row-auto">{r.label}</span>
          <span
            className={cn(
              'tnum col-start-2 row-span-2 row-start-1 text-right text-[1.5rem] font-extrabold tracking-[-0.02em] sm:col-auto sm:row-auto sm:row-span-1 sm:text-left',
              r.paid && 'text-brand-700',
            )}
          >
            {r.value}
          </span>
          <span className="col-start-1 row-start-2 text-[0.9375rem] text-fg-muted sm:col-auto sm:row-auto">{r.detail}</span>
        </li>
      ))}
    </ul>
  );
}
