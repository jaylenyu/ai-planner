import * as React from 'react';
import { ArrowDown, ArrowUp, ArrowUpDown } from 'lucide-react';

import { cn } from '@/lib/utils';

/** 가로 스크롤 래퍼 + 둥근 테두리. 좁은 화면에서는 안쪽만 스크롤된다. */
export function TableContainer({ className, ...props }: React.HTMLAttributes<HTMLDivElement>) {
  return (
    <div
      className={cn('overflow-hidden rounded-lg border-(length:--bw) border-border bg-surface', className)}
      {...props}
    />
  );
}

export const Table = React.forwardRef<HTMLTableElement, React.TableHTMLAttributes<HTMLTableElement>>(
  ({ className, ...props }, ref) => (
    <div className="overflow-x-auto">
      <table
        ref={ref}
        className={cn('w-full min-w-180 border-separate border-spacing-0 text-cell', className)}
        {...props}
      />
    </div>
  ),
);
Table.displayName = 'Table';

export function Tr({
  className,
  selected,
  ...props
}: React.HTMLAttributes<HTMLTableRowElement> & { selected?: boolean }) {
  return <tr className={cn('hover:bg-surface-2', selected && 'bg-brand-50', className)} {...props} />;
}

export interface ThProps extends React.ThHTMLAttributes<HTMLTableCellElement> {
  /** 정렬 가능한 열이면 현재 방향. 없으면 일반 헤더. */
  sort?: 'asc' | 'desc' | 'none';
  onSort?: () => void;
  align?: 'left' | 'right';
}

export function Th({ className, sort, onSort, align = 'left', children, ...props }: ThProps) {
  const SortIcon = sort === 'asc' ? ArrowUp : sort === 'desc' ? ArrowDown : ArrowUpDown;
  return (
    <th
      scope="col"
      aria-sort={sort ? (sort === 'asc' ? 'ascending' : sort === 'desc' ? 'descending' : 'none') : undefined}
      className={cn(
        'sticky top-0 h-9 border-b border-border-strong bg-surface-2 px-3 text-label font-bold whitespace-nowrap text-fg-muted',
        align === 'right' ? 'text-right' : 'text-left',
        className,
      )}
      {...props}
    >
      {onSort ? (
        <button
          type="button"
          onClick={onSort}
          className="inline-flex min-h-(--ctl-sm) cursor-pointer items-center gap-1 rounded-xs font-bold"
        >
          {children}
          <SortIcon aria-hidden="true" className="size-3.5" />
        </button>
      ) : (
        children
      )}
    </th>
  );
}

export function Td({
  className,
  align = 'left',
  ...props
}: React.TdHTMLAttributes<HTMLTableCellElement> & { align?: 'left' | 'right' }) {
  return (
    <td
      className={cn(
        'h-(--row-h) border-b border-border px-3 align-middle',
        align === 'right' && 'tnum text-right',
        className,
      )}
      {...props}
    />
  );
}
