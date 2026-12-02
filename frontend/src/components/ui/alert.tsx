'use client';

import * as React from 'react';
import { cva, type VariantProps } from 'class-variance-authority';
import { CircleAlert, CircleCheck, Info, TriangleAlert, X, type LucideIcon } from 'lucide-react';

import { cn } from '@/lib/utils';

const alertVariants = cva(
  'flex items-start gap-3 rounded-md border bg-(--a-bg) px-4 py-3 text-body text-fg border-(--a-fg)',
  {
    variants: {
      variant: {
        ok: '[--a-bg:var(--success-bg)] [--a-fg:var(--success)]',
        warn: '[--a-bg:var(--warning-bg)] [--a-fg:var(--warning)]',
        bad: '[--a-bg:var(--danger-bg)] [--a-fg:var(--danger)]',
        info: '[--a-bg:var(--brand-50)] [--a-fg:var(--brand-700)]',
        neutral: '[--a-bg:var(--surface-2)] [--a-fg:var(--border-strong)]',
      },
    },
    defaultVariants: { variant: 'info' },
  },
);

type AlertVariant = NonNullable<VariantProps<typeof alertVariants>['variant']>;

const ICONS: Record<AlertVariant, LucideIcon> = {
  ok: CircleCheck,
  warn: TriangleAlert,
  bad: CircleAlert,
  info: Info,
  neutral: Info,
};

export interface AlertProps extends Omit<React.HTMLAttributes<HTMLDivElement>, 'title'>, VariantProps<typeof alertVariants> {
  title?: React.ReactNode;
  /** 있으면 닫기(X) 버튼(44px)을 보인다. */
  onDismiss?: () => void;
}

/** 오류/경고(bad, warn)는 role="alert", 나머지는 role="status". 색 + 아이콘 + 문구를 함께 쓴다. */
export function Alert({ className, variant = 'info', title, onDismiss, children, ...props }: AlertProps) {
  const v = variant ?? 'info';
  const Icon = ICONS[v];
  return (
    <div
      role={v === 'bad' || v === 'warn' ? 'alert' : 'status'}
      className={cn(alertVariants({ variant: v }), className)}
      {...props}
    >
      <Icon aria-hidden="true" className="mt-0.5 size-5 shrink-0 text-(--a-fg)" />
      <div className="min-w-0 flex-1">
        {title ? <b className="block font-bold">{title}</b> : null}
        {children}
      </div>
      {onDismiss ? (
        <button
          type="button"
          onClick={onDismiss}
          aria-label="알림 닫기"
          className="-my-2.5 -mr-3 grid size-11 shrink-0 cursor-pointer place-items-center rounded-btn text-fg-muted transition-colors hover:text-fg"
        >
          <X aria-hidden="true" className="size-5" />
        </button>
      ) : null}
    </div>
  );
}

/* ---------- Toast ---------- */

export interface ToastOptions {
  message: React.ReactNode;
  /** 되돌리기 같은 한 가지 동작. */
  action?: { label: string; onClick: () => void };
  /** ms. 기본 5000. 0 이면 직접 닫을 때까지 유지. */
  duration?: number;
}

interface ToastItem extends ToastOptions {
  id: number;
}

const ToastContext = React.createContext<((options: ToastOptions) => void) | null>(null);

export function useToast() {
  const toast = React.useContext(ToastContext);
  if (!toast) throw new Error('useToast 는 <ToastProvider> 안에서만 쓸 수 있다.');
  return toast;
}

/** 표시용 토스트. 가운데 정렬/위치는 ToastProvider 가 잡는다. */
export function Toast({
  message,
  action,
  onClose,
  className,
}: {
  message: React.ReactNode;
  action?: { label: string; onClick: () => void };
  onClose?: () => void;
  className?: string;
}) {
  return (
    <div
      className={cn(
        'flex max-w-105 animate-toast-in items-center gap-3 rounded-md bg-fg py-2.5 pr-3 pl-4 font-semibold text-bg shadow-pop',
        className,
      )}
    >
      <span className="min-w-0 flex-1">{message}</span>
      {action ? (
        <button
          type="button"
          onClick={() => {
            action.onClick();
            onClose?.();
          }}
          className="min-h-11 cursor-pointer rounded-btn px-3 font-extrabold underline underline-offset-4 focus-visible:outline-bg"
        >
          {action.label}
        </button>
      ) : null}
    </div>
  );
}

/** 앱 루트(또는 화면)에 한 번 감싼다. aria-live 영역이라 스크린리더가 메시지를 읽는다. */
export function ToastProvider({ children }: { children: React.ReactNode }) {
  const [items, setItems] = React.useState<ToastItem[]>([]);
  const nextId = React.useRef(0);

  const dismiss = React.useCallback((id: number) => setItems((prev) => prev.filter((t) => t.id !== id)), []);

  const toast = React.useCallback(
    (options: ToastOptions) => {
      const id = nextId.current++;
      setItems((prev) => [...prev, { ...options, id }]);
      const duration = options.duration ?? 5000;
      if (duration > 0) window.setTimeout(() => dismiss(id), duration);
    },
    [dismiss],
  );

  return (
    <ToastContext.Provider value={toast}>
      {children}
      <div
        role="status"
        aria-live="polite"
        className="pointer-events-none fixed inset-x-0 bottom-4 z-[200] flex flex-col items-center gap-2 px-4 pb-[env(safe-area-inset-bottom)]"
      >
        {items.map((t) => (
          <Toast key={t.id} className="pointer-events-auto" message={t.message} action={t.action} onClose={() => dismiss(t.id)} />
        ))}
      </div>
    </ToastContext.Provider>
  );
}
