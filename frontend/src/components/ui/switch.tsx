'use client';

import * as React from 'react';

import { cn } from '@/lib/utils';

export interface SwitchProps extends Omit<React.ButtonHTMLAttributes<HTMLButtonElement>, 'onChange' | 'role'> {
  checked: boolean;
  /** 눌렀을 때 바뀔 값을 넘긴다. */
  onCheckedChange: (checked: boolean) => void;
}

/**
 * 켜짐/꺼짐 스위치. 트랙은 눈에 보이는 크기(44x26)이고, 버튼 자체는 세로 44px 터치 영역을 갖는다.
 * 켜짐은 색(brand) + 손잡이 위치로 구분한다. 라벨은 aria-label/aria-labelledby 로 연결한다.
 */
export const Switch = React.forwardRef<HTMLButtonElement, SwitchProps>(
  ({ checked, onCheckedChange, className, disabled, ...props }, ref) => (
    <button
      ref={ref}
      type="button"
      role="switch"
      aria-checked={checked}
      disabled={disabled}
      onClick={() => onCheckedChange(!checked)}
      className={cn(
        'group inline-flex min-h-9 shrink-0 pointer-coarse:min-h-11 cursor-pointer items-center disabled:cursor-not-allowed disabled:opacity-60',
        className,
      )}
      {...props}
    >
      <span
        aria-hidden="true"
        className={cn(
          'relative inline-flex h-6.5 w-11 items-center rounded-pill border-(length:--bw) transition-colors duration-(--dur-fast)',
          checked ? 'border-brand-600 bg-brand-600' : 'border-border-strong bg-surface-2',
        )}
      >
        <span
          className={cn(
            'size-5 rounded-full shadow-[0_1px_2px_rgb(var(--shadow-rgb)/0.35)] transition-transform duration-(--dur-fast)',
            checked ? 'translate-x-5.5 bg-on-brand' : 'translate-x-0.5 bg-fg-muted',
          )}
        />
      </span>
    </button>
  ),
);
Switch.displayName = 'Switch';
