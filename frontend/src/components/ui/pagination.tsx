'use client';

import * as React from 'react';
import { ChevronLeft, ChevronRight } from 'lucide-react';

import { cn } from '@/lib/utils';

export interface PaginationProps {
  /** 1부터 */
  page: number;
  pageCount: number;
  onPageChange: (page: number) => void;
  /** "총 128건" 같은 요약. 좁은 화면에서는 숨기지 않고 줄바꿈된다. */
  summary?: React.ReactNode;
  className?: string;
}

/** 1 … 4 5 [6] 7 8 … 20 형태. 현재 페이지 앞뒤 2개와 처음/끝을 보인다. */
export function pageItems(page: number, pageCount: number): (number | 'gap-start' | 'gap-end')[] {
  const keep = new Set([1, pageCount, page - 2, page - 1, page, page + 1, page + 2].filter((n) => n >= 1 && n <= pageCount));
  const sorted = [...keep].sort((a, b) => a - b);
  const out: (number | 'gap-start' | 'gap-end')[] = [];
  sorted.forEach((n, i) => {
    if (i > 0 && n - sorted[i - 1] > 1) out.push(i === 1 ? 'gap-start' : 'gap-end');
    out.push(n);
  });
  return out;
}

const pg =
  'tnum inline-grid min-h-(--ctl-sm) min-w-(--ctl-sm) cursor-pointer place-items-center rounded-btn border-(length:--bw) border-transparent px-2 text-(length:--fs-btn) font-bold text-fg transition-colors hover:bg-surface-2 disabled:cursor-not-allowed disabled:bg-transparent disabled:text-fg-muted';

export function Pagination({ page, pageCount, onPageChange, summary, className }: PaginationProps) {
  return (
    <nav
      aria-label="페이지 이동"
      className={cn('flex flex-wrap items-center justify-between gap-x-4 gap-y-2 border-t border-border px-3 py-2.5', className)}
    >
      {summary ? <p className="tnum text-caption text-fg-muted">{summary}</p> : <span />}
      <ul className="flex flex-wrap items-center gap-1">
        <li>
          <button type="button" className={pg} disabled={page <= 1} onClick={() => onPageChange(page - 1)} aria-label="이전 페이지">
            <ChevronLeft aria-hidden="true" className="size-5" />
          </button>
        </li>
        {pageItems(page, pageCount).map((item) =>
          typeof item === 'number' ? (
            <li key={item}>
              <button
                type="button"
                onClick={() => onPageChange(item)}
                aria-label={`${item}페이지`}
                aria-current={item === page ? 'page' : undefined}
                className={cn(pg, item === page && 'bg-brand-600 text-on-brand hover:bg-brand-600')}
              >
                {item}
              </button>
            </li>
          ) : (
            <li key={item} aria-hidden="true" className="inline-grid min-w-(--ctl-sm) place-items-center text-fg-muted">
              …
            </li>
          ),
        )}
        <li>
          <button
            type="button"
            className={pg}
            disabled={page >= pageCount}
            onClick={() => onPageChange(page + 1)}
            aria-label="다음 페이지"
          >
            <ChevronRight aria-hidden="true" className="size-5" />
          </button>
        </li>
      </ul>
    </nav>
  );
}
