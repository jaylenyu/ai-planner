'use client';

import * as React from 'react';
import { Slot } from '@radix-ui/react-slot';
import { cva, type VariantProps } from 'class-variance-authority';

import { cn } from '@/lib/utils';
import { Spinner } from '@/components/ui/spinner';

/**
 * 높이/radius/굵기는 data-density 토큰(--ctl-*, --r-btn, --fs-btn, --fw-btn, --bw)을 따른다.
 * 터치 기기와 좁은 화면에서는 토큰이 알아서 44px 이상이 된다.
 */
const buttonVariants = cva(
  [
    'inline-flex items-center justify-center gap-2 whitespace-nowrap select-none',
    'min-h-(--h) px-[calc(var(--h)*0.45)] rounded-btn border-(length:--bw) border-transparent',
    'text-(length:--fs-btn) font-(weight:--fw-btn) leading-tight no-underline cursor-pointer',
    'transition duration-(--dur-fast) ease-inout-soft',
    'active:translate-y-px active:scale-[0.985]',
    'disabled:cursor-not-allowed disabled:border-border disabled:bg-surface-2 disabled:text-fg-muted disabled:shadow-none disabled:translate-y-0 disabled:scale-100',
    'aria-disabled:cursor-not-allowed aria-disabled:border-border aria-disabled:bg-surface-2 aria-disabled:text-fg-muted aria-disabled:shadow-none',
  ],
  {
    variants: {
      variant: {
        primary:
          'bg-brand-600 text-on-brand shadow-btn hover:bg-brand-hover active:shadow-(--sh-btn-active)',
        secondary: 'bg-brand-100 text-brand-700 hover:bg-brand-200 active:bg-brand-300 active:text-fg',
        ghost: 'border-border-strong text-fg hover:bg-surface-2 active:bg-border',
        /** 테두리 없는 보조 동작. 목록 안에서 반복되는 링크성 버튼에 쓴다. */
        quiet: 'text-brand-700 hover:bg-brand-100 active:bg-brand-200',
        danger:
          'bg-danger text-on-danger hover:shadow-[inset_0_0_0_999px_rgb(0_0_0/0.14)] active:shadow-[inset_0_0_0_999px_rgb(0_0_0/0.24)]',
      },
      size: {
        sm: '[--h:var(--ctl-sm)]',
        md: '[--h:var(--ctl-md)]',
        lg: '[--h:var(--ctl-lg)] text-[calc(var(--fs-btn)+1px)]',
      },
      iconOnly: {
        true: 'w-(--h) px-0',
        false: '',
      },
    },
    defaultVariants: { variant: 'primary', size: 'md', iconOnly: false },
  },
);

export interface ButtonProps
  extends React.ButtonHTMLAttributes<HTMLButtonElement>,
    VariantProps<typeof buttonVariants> {
  asChild?: boolean;
  /** 진행 중: 스피너를 보이고 클릭을 막는다. disabled 와 달리 포커스는 유지한다. */
  loading?: boolean;
}

const Button = React.forwardRef<HTMLButtonElement, ButtonProps>(
  (
    { className, variant, size, iconOnly, asChild = false, loading = false, type, onClick, children, ...props },
    ref,
  ) => {
    const classes = cn(buttonVariants({ variant, size, iconOnly }), loading && 'cursor-progress', className);
    if (asChild) {
      return (
        <Slot ref={ref} className={classes} {...props}>
          {children}
        </Slot>
      );
    }
    return (
      <button
        ref={ref}
        type={type ?? 'button'}
        className={classes}
        aria-busy={loading || undefined}
        onClick={(e) => {
          if (loading) {
            e.preventDefault();
            return;
          }
          onClick?.(e);
        }}
        {...props}
      >
        {loading ? <Spinner /> : null}
        {children}
      </button>
    );
  },
);
Button.displayName = 'Button';

export { Button, buttonVariants };
