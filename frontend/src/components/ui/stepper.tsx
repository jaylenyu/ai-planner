import * as React from 'react';
import { Check } from 'lucide-react';

import { cn } from '@/lib/utils';

export interface StepperProps extends React.HTMLAttributes<HTMLElement> {
  /** 단계 라벨. 막대형에서는 현재 단계 라벨만 보인다. */
  steps: string[];
  /** 0부터 시작하는 현재 단계 */
  current: number;
  /** numbered: 번호 원(완료는 체크), bar: "n / N" + 분할 막대 */
  variant?: 'numbered' | 'bar';
  /** 막대형 오른쪽 "n / N" 앞에 붙는 말 (예: "회원가입 2 / 4") */
  prefix?: string;
}

/** 단계 표시. 현재 단계는 aria-current="step", 완료/예정은 텍스트로도 구분한다(sr-only). */
export function Stepper({ steps, current, variant = 'numbered', prefix, className, ...props }: StepperProps) {
  if (variant === 'bar') {
    return (
      <nav aria-label="진행 단계" className={cn('grid gap-2', className)} {...props}>
        <p className="flex items-baseline justify-between text-caption font-bold">
          <span>{steps[current]}</span>
          <span className="tnum text-fg-muted">
            {prefix ? `${prefix} ` : ''}
            {current + 1} / {steps.length}
          </span>
        </p>
        <ol className="grid gap-1" style={{ gridTemplateColumns: `repeat(${steps.length}, minmax(0, 1fr))` }}>
          {steps.map((label, i) => (
            <li
              key={label}
              aria-current={i === current ? 'step' : undefined}
              className={cn('h-1.5 rounded-pill', i <= current ? 'bg-brand-500' : 'bg-border')}
            >
              <span className="sr-only">
                {label} {i < current ? '완료' : i === current ? '진행 중' : '예정'}
              </span>
            </li>
          ))}
        </ol>
      </nav>
    );
  }
  return (
    <nav aria-label="진행 단계" className={className} {...props}>
      <ol className="flex items-start gap-1">
        {steps.map((label, i) => {
          const done = i < current;
          const active = i === current;
          return (
            <li
              key={label}
              aria-current={active ? 'step' : undefined}
              className="flex min-w-0 flex-1 flex-col items-center gap-1.5 text-center"
            >
              <span
                className={cn(
                  'tnum grid size-9 place-items-center rounded-full border-(length:--bw) text-caption font-extrabold',
                  done && 'border-brand-600 bg-brand-600 text-on-brand',
                  active && 'border-brand-600 bg-brand-100 text-brand-700',
                  !done && !active && 'border-border-strong bg-surface text-fg-muted',
                )}
              >
                {done ? <Check aria-hidden="true" className="size-4.5" /> : i + 1}
              </span>
              <span className={cn('text-label font-bold', active ? 'text-fg' : 'text-fg-muted')}>
                {label}
                <span className="sr-only"> {done ? '완료' : active ? '진행 중' : '예정'}</span>
              </span>
            </li>
          );
        })}
      </ol>
    </nav>
  );
}
