'use client';

import { usePathname } from 'next/navigation';

import { AppLogo } from '@/components/custom/AppLogo';

/** 인증 화면 공통 링크(본문 안 텍스트 링크). 터치 영역 44px 이상. */
export const authLinkClass =
  'inline-flex min-h-11 items-center font-bold text-brand-700 underline underline-offset-3 hover:text-brand-hover';

const TAGLINES: Record<string, string> = {
  '/login': '다시 오셨네요! 오늘은 어디로 가볼까요?',
  '/register': '나만의 일정을 만들어보세요',
  '/auth/oauth/complete': '소셜 가입을 완료해주세요',
};

/** 비밀번호 찾기/재설정에서는 로고가 로그인 화면으로 돌아간다(기존 동작). */
const LOGO_TO_LOGIN = new Set(['/forgot-password', '/reset-password']);

/**
 * 로그인/가입/비밀번호/소셜 콜백이 공유하는 중앙 카드 셸. (auth) 라우트 그룹 layout 에서 한 번만 마운트된다.
 * 데스크톱은 440px 카드, 모바일은 테두리 없이 풀폭.
 */
export function AuthShell({ children }: { children: React.ReactNode }) {
  const pathname = usePathname();
  const tagline = TAGLINES[pathname];

  return (
    <main id="main" className="flex flex-1 justify-center px-4 py-8 sm:items-center sm:py-14">
      <div className="w-full max-w-110">
        <div className="mb-6 text-center sm:mb-8">
          <AppLogo size="lg" href={LOGO_TO_LOGIN.has(pathname) ? '/login' : '/'} className="justify-center" />
          {tagline ? <p className="mt-1 text-[0.9375rem] text-fg-muted">{tagline}</p> : null}
        </div>
        <div className="sm:rounded-lg sm:border-(length:--bw) sm:border-border sm:bg-surface sm:p-8 sm:shadow-card">
          {children}
        </div>
      </div>
    </main>
  );
}

/** 카드 상단 제목 + 한 줄 설명. */
export function AuthHeading({ title, description }: { title: React.ReactNode; description?: React.ReactNode }) {
  return (
    <div className="mb-6">
      <h1 className="text-[1.5rem] leading-snug font-extrabold tracking-tight text-balance">{title}</h1>
      {description ? <p className="mt-1.5 text-[0.9375rem] text-fg-muted">{description}</p> : null}
    </div>
  );
}

/** 완료 화면의 아이콘 원. brand: 가입 완료, success: 메일 전송/비밀번호 변경. */
export function AuthHeroIcon({ tone = 'brand', children }: { tone?: 'brand' | 'success'; children: React.ReactNode }) {
  return (
    <div
      aria-hidden="true"
      className={`mx-auto grid size-18 place-items-center rounded-full [&>svg]:size-9 ${
        tone === 'brand' ? 'bg-brand-100 text-brand-700' : 'bg-success-bg text-success'
      }`}
    >
      {children}
    </div>
  );
}

/** "또는" 구분선. */
export function AuthDivider() {
  return (
    <div className="my-6 flex items-center gap-3 text-caption text-fg-muted">
      <span aria-hidden="true" className="h-px flex-1 bg-border" />
      또는
      <span aria-hidden="true" className="h-px flex-1 bg-border" />
    </div>
  );
}
