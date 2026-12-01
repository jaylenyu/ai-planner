import Link from 'next/link';

type Size = 'sm' | 'md' | 'lg';

const SIZE: Record<Size, { px: number; text: string; sub: string }> = {
  sm: { px: 32, text: 'text-base font-extrabold', sub: 'text-label' },
  md: { px: 36, text: 'text-lg font-extrabold', sub: 'text-label' },
  lg: { px: 48, text: 'text-2xl font-extrabold', sub: 'text-caption' },
};

interface AppLogoProps {
  size?: Size;
  showSubtitle?: boolean;
  href?: string;
  className?: string;
}

/** 시스템의 i-logo 심볼(단색 로즈 + 핀 + 점선 경로). 그라데이션 없음, 색은 토큰이라 다크에서 자동으로 바뀐다. */
function LogoMark({ px }: { px: number }) {
  return (
    <svg width={px} height={px} viewBox="0 0 48 48" aria-hidden="true" className="shrink-0">
      <rect x="2" y="2" width="44" height="44" rx="16" fill="var(--brand-600)" />
      <path
        d="M24 11c-5.5 0-9.5 4-9.5 9.2 0 6.3 6.6 11.3 9.5 15.3 2.9-4 9.5-9 9.5-15.3C33.5 15 29.5 11 24 11z"
        fill="var(--on-brand)"
      />
      <circle cx="24" cy="20.5" r="3.6" fill="var(--brand-600)" />
      <path
        d="M9 38c5-4 9 1 14-1.5"
        fill="none"
        stroke="var(--accent)"
        strokeWidth="3"
        strokeLinecap="round"
        strokeDasharray="0.5 5.5"
      />
    </svg>
  );
}

export function AppLogo({ size = 'md', showSubtitle, href = '/', className = '' }: AppLogoProps) {
  const s = SIZE[size];

  return (
    <Link
      href={href}
      aria-label="DatePlanner 홈"
      className={`inline-flex min-h-11 items-center gap-2.5 rounded-sm ${className}`}
    >
      <LogoMark px={s.px} />
      {showSubtitle ? (
        <span className="flex flex-col leading-tight">
          <span className={`${s.text} tracking-tight text-fg`}>DatePlanner</span>
          <span className={`${s.sub} font-medium text-fg-muted`}>AI 일정 플래너</span>
        </span>
      ) : (
        <span className={`${s.text} tracking-tight text-fg`}>DatePlanner</span>
      )}
    </Link>
  );
}
