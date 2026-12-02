'use client';

import * as React from 'react';
import { Check } from 'lucide-react';

import { cn } from '@/lib/utils';

export interface RadioCardOption {
  value: string;
  label: React.ReactNode;
  description?: React.ReactNode;
  icon?: React.ReactNode;
  disabled?: boolean;
}

export interface RadioCardGroupProps {
  legend: React.ReactNode;
  name: string;
  options: RadioCardOption[];
  value: string;
  onValueChange: (value: string) => void;
  /** 숨겨진 legend 로만 쓰고 싶을 때 */
  hideLegend?: boolean;
  /** 세그먼트처럼 한 줄에 균등 분할 */
  columns?: 1 | 2 | 3;
  className?: string;
}

/**
 * 모드 선택(데이트/여행), 결제 수단 같은 단일 선택 카드. 네이티브 radio 라 방향키/그룹 이동이 기본 동작한다.
 * 선택은 색 + 체크 아이콘 + 두꺼운 테두리로 표시한다.
 */
export function RadioCardGroup({
  legend,
  name,
  options,
  value,
  onValueChange,
  hideLegend,
  columns = 2,
  className,
}: RadioCardGroupProps) {
  return (
    <fieldset className={cn('min-w-0', className)}>
      <legend className={cn('mb-2 text-[0.9375rem] font-bold', hideLegend && 'sr-only')}>{legend}</legend>
      <div
        className={cn(
          'grid gap-2',
          columns === 1 && 'grid-cols-1',
          columns === 2 && 'grid-cols-1 sm:grid-cols-2',
          columns === 3 && 'grid-cols-1 sm:grid-cols-3',
        )}
      >
        {options.map((o) => {
          const selected = o.value === value;
          return (
            <label
              key={o.value}
              className={cn(
                'relative flex min-h-11 cursor-pointer items-start gap-3 rounded-md border-(length:--bw) border-border bg-surface p-3.5 transition-colors duration-(--dur-fast)',
                'hover:border-border-strong',
                'has-focus-visible:outline-2 has-focus-visible:outline-offset-2 has-focus-visible:outline-focus',
                'has-disabled:cursor-not-allowed has-disabled:bg-surface-2 has-disabled:text-fg-muted',
                selected && 'border-brand-500 bg-brand-50 ring-1 ring-brand-500',
              )}
            >
              <input
                type="radio"
                name={name}
                value={o.value}
                checked={selected}
                disabled={o.disabled}
                onChange={() => onValueChange(o.value)}
                className="peer sr-only"
              />
              {o.icon ? <span className="mt-0.5 shrink-0 text-brand-700">{o.icon}</span> : null}
              <span className="min-w-0 flex-1">
                <span className="block font-bold">{o.label}</span>
                {o.description ? <span className="mt-0.5 block text-caption text-fg-muted">{o.description}</span> : null}
              </span>
              <span
                aria-hidden="true"
                className={cn(
                  'grid size-5.5 shrink-0 place-items-center rounded-full border-(length:--bw) border-border-strong',
                  selected && 'border-brand-600 bg-brand-600 text-on-brand',
                )}
              >
                {selected ? <Check className="size-3.5" /> : null}
              </span>
            </label>
          );
        })}
      </div>
    </fieldset>
  );
}
