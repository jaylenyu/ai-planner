import * as React from 'react';
import { TrendingDown, TrendingUp } from 'lucide-react';

import { cn } from '@/lib/utils';

export interface KpiCardProps extends React.HTMLAttributes<HTMLDivElement> {
  label: React.ReactNode;
  value: React.ReactNode;
  /** 증감 텍스트(예: "+12.4%"). 방향은 아이콘 + 색으로 함께 표시한다. */
  delta?: string;
  trend?: 'up' | 'down';
  /** 증감이 좋은 방향인지. 기본은 up=좋음. 비용처럼 down 이 좋으면 invert. */
  invert?: boolean;
}

export function KpiCard({ label, value, delta, trend, invert, className, ...props }: KpiCardProps) {
  const good = trend ? (trend === 'up') !== Boolean(invert) : undefined;
  const Icon = trend === 'down' ? TrendingDown : TrendingUp;
  return (
    <div
      className={cn(
        'grid min-w-0 gap-1.5 rounded-lg border-(length:--bw) border-border bg-surface p-(--pad-card) shadow-card',
        className,
      )}
      {...props}
    >
      <div className="text-caption font-bold text-fg-muted">{label}</div>
      <div className="tnum text-[1.75rem] leading-[1.1] font-(weight:--fw-heading) tracking-tight">{value}</div>
      {delta ? (
        <div
          className={cn(
            'tnum inline-flex items-center gap-1 text-caption font-bold',
            good === undefined ? 'text-fg-muted' : good ? 'text-success' : 'text-danger',
          )}
        >
          {trend ? <Icon aria-hidden="true" className="size-4" /> : null}
          {delta}
        </div>
      ) : null}
    </div>
  );
}
