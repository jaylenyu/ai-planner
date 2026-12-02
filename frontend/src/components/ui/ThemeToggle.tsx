'use client';

import { useRef } from 'react';
import { Monitor, Moon, Sun } from 'lucide-react';
import { useTheme } from '@/hooks/useTheme';
import type { ThemePreference } from '@/lib/theme';

const OPTIONS: { value: ThemePreference; label: string; Icon: typeof Sun }[] = [
  { value: 'system', label: '시스템', Icon: Monitor },
  { value: 'light', label: '라이트', Icon: Sun },
  { value: 'dark', label: '다크', Icon: Moon },
];

/**
 * 기본: 시스템/라이트/다크 라디오 3개. 마우스 포인터에서는 32px(WCAG 2.5.8 최소 24px 충족), 터치(pointer: coarse)에서는 44px 로 커진다. compact: 좁은 모바일 헤더용 한 개짜리 순환 버튼(44px, 누를 때마다 시스템 -> 라이트 -> 다크).
 */
export function ThemeToggle({ className = '', compact = false }: { className?: string; compact?: boolean }) {
  const { theme, setTheme } = useTheme();
  const refs = useRef<(HTMLButtonElement | null)[]>([]);

  if (compact) {
    const index = OPTIONS.findIndex((o) => o.value === theme);
    const current = OPTIONS[index];
    const next = OPTIONS[(index + 1) % OPTIONS.length];
    return (
      <button
        type="button"
        onClick={() => setTheme(next.value)}
        aria-label={`화면 테마: ${current.label}. 누르면 ${next.label}`}
        title={`화면 테마: ${current.label}`}
        className={`flex size-11 items-center justify-center rounded-pill text-fg-muted transition-colors hover:bg-surface-2 ${className}`}
      >
        <current.Icon className="size-5" aria-hidden="true" />
      </button>
    );
  }

  const onKeyDown = (e: React.KeyboardEvent, index: number) => {
    const step =
      e.key === 'ArrowRight' || e.key === 'ArrowDown'
        ? 1
        : e.key === 'ArrowLeft' || e.key === 'ArrowUp'
          ? -1
          : 0;
    if (!step) return;
    e.preventDefault();
    const next = (index + step + OPTIONS.length) % OPTIONS.length;
    setTheme(OPTIONS[next].value);
    refs.current[next]?.focus();
  };

  return (
    <div
      role="radiogroup"
      aria-label="화면 테마"
      className={`inline-flex items-center gap-1 rounded-pill border border-border bg-surface p-1 ${className}`}
    >
      {OPTIONS.map(({ value, label, Icon }, i) => {
        const selected = theme === value;
        return (
          <button
            key={value}
            ref={(el) => {
              refs.current[i] = el;
            }}
            type="button"
            role="radio"
            aria-checked={selected}
            aria-label={label}
            title={label}
            tabIndex={selected ? 0 : -1}
            onClick={() => setTheme(value)}
            onKeyDown={(e) => onKeyDown(e, i)}
            className={`flex h-8 w-8 items-center justify-center rounded-pill transition-colors pointer-coarse:size-11 ${
              selected ? 'bg-brand-600 text-on-brand' : 'text-fg-muted hover:bg-surface-2'
            }`}
          >
            <Icon className="h-4 w-4" aria-hidden="true" />
          </button>
        );
      })}
    </div>
  );
}
