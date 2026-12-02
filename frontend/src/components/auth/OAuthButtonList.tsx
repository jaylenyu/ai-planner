'use client';

import { useEffect, useState, type ReactElement } from 'react';
import { useRouter, useSearchParams } from 'next/navigation';
import { Alert } from '@/components/ui/alert';
import { cn } from '@/lib/utils';
import { API_LINK_BASE_URL } from '../../lib/api';

interface OAuthProviderMeta {
  id: 'google' | 'kakao' | 'naver';
  /** 버튼에 보이는 짧은 이름. 접근성 이름(aria-label)은 "{name}로 {actionLabel}" 로 따로 붙는다. */
  name: string;
  /** 브랜드 색은 globals.css 의 .oauth-brand 변수(다크 값 포함). */
  className: string;
  icon: ReactElement;
}

const providers: OAuthProviderMeta[] = [
  {
    id: 'google',
    name: 'Google',
    className: 'border-(--g-bd) bg-(--g-bg) text-(--g-fg)',
    icon: (
      <svg className="size-5 shrink-0" viewBox="0 0 24 24" aria-hidden="true">
        <path
          d="M22.56 12.25c0-.78-.07-1.53-.2-2.25H12v4.26h5.92c-.26 1.37-1.04 2.53-2.21 3.31v2.77h3.57c2.08-1.92 3.28-4.74 3.28-8.09z"
          fill="#4285F4"
        />
        <path
          d="M12 23c2.97 0 5.46-.98 7.28-2.66l-3.57-2.77c-.98.66-2.23 1.06-3.71 1.06-2.86 0-5.29-1.93-6.16-4.53H2.18v2.84C3.99 20.53 7.7 23 12 23z"
          fill="#34A853"
        />
        <path
          d="M5.84 14.09c-.22-.66-.35-1.36-.35-2.09s.13-1.43.35-2.09V7.07H2.18C1.43 8.55 1 10.22 1 12s.43 3.45 1.18 4.93l2.85-2.22.81-.62z"
          fill="#FBBC05"
        />
        <path
          d="M12 5.38c1.62 0 3.06.56 4.21 1.64l3.15-3.15C17.45 2.09 14.97 1 12 1 7.7 1 3.99 3.47 2.18 7.07l3.66 2.84c.87-2.6 3.3-4.53 6.16-4.53z"
          fill="#EA4335"
        />
      </svg>
    ),
  },
  {
    id: 'kakao',
    name: '카카오',
    className: 'border-(--k-bg) bg-(--k-bg) text-(--k-fg)',
    icon: (
      <svg className="size-5 shrink-0" viewBox="0 0 24 24" fill="currentColor" aria-hidden="true">
        <path d="M12 4C6.99 4 3 7.229 3 11.218c0 2.121 1.19 3.994 3.09 5.264L5.4 21l4.118-2.256c.816.144 1.482.232 2.482.232 5.01 0 9-3.229 9-7.218C21 7.229 17.01 4 12 4z" />
      </svg>
    ),
  },
  {
    id: 'naver',
    name: '네이버',
    className: 'border-(--n-bg) bg-(--n-bg) text-(--n-fg)',
    icon: (
      <svg className="size-5 shrink-0" viewBox="0 0 24 24" fill="currentColor" aria-hidden="true">
        <path d="M5 4h4.5l5 7.4V4H19v16h-4.5l-5-7.4V20H5z" />
      </svg>
    ),
  },
];

interface OAuthButtonListProps {
  actionLabel: string;
  className?: string;
}

interface Notice {
  variant: 'warn' | 'bad';
  title: string;
  message: string;
  /** ms 후 자동으로 닫힌다. 없으면 직접 닫을 때까지 유지. */
  autoDismiss?: number;
}

export function OAuthButtonList({ actionLabel, className }: OAuthButtonListProps) {
  const searchParams = useSearchParams();
  const router = useRouter();
  const [notice, setNotice] = useState<Notice | null>(null);

  useEffect(() => {
    const error = searchParams.get('error');
    const provider = searchParams.get('provider') as OAuthProviderMeta['id'] | null;
    if (error !== 'oauth_local_conflict' && error !== 'oauth_failed') return;

    let next: Notice;
    if (error === 'oauth_failed') {
      next = { variant: 'bad', title: '소셜 로그인 실패', message: '소셜 로그인에 실패했습니다. 다시 시도해주세요.' };
    } else {
      const providerName = providers.find((p) => p.id === provider)?.name ?? '해당 소셜';
      next = {
        variant: 'warn',
        title: '소셜 계정 안내',
        message: `${providerName} 계정은 이미 이메일/비밀번호 로그인과 연결되어 있습니다. 먼저 로그인을 완료한 뒤 설정 화면에서 소셜 계정을 연동해주세요.`,
        autoDismiss: 6000,
      };
    }

    const timer = window.setTimeout(() => {
      setNotice(next);
    }, 0);

    const currentUrl = new URL(window.location.href);
    currentUrl.searchParams.delete('error');
    currentUrl.searchParams.delete('provider');
    router.replace(`${currentUrl.pathname}${currentUrl.search}`, { scroll: false });

    return () => {
      clearTimeout(timer);
    };
  }, [router, searchParams]);

  useEffect(() => {
    if (!notice?.autoDismiss) return;
    const timer = setTimeout(() => setNotice(null), notice.autoDismiss);
    return () => clearTimeout(timer);
  }, [notice]);

  return (
    <div className={cn('oauth-brand grid gap-3', className)}>
      {notice && (
        <Alert variant={notice.variant} title={notice.title} onDismiss={() => setNotice(null)}>
          <p>{notice.message}</p>
        </Alert>
      )}
      <div className="grid grid-cols-3 gap-2">
        {providers.map((provider) => (
          <a
            key={provider.id}
            href={`${API_LINK_BASE_URL}/auth/${provider.id}`}
            aria-label={`${provider.name}로 ${actionLabel}`}
            className={cn(
              'inline-flex min-h-(--ctl-md) min-w-0 items-center justify-center gap-1.5 rounded-btn border-(length:--bw) px-2 text-[0.9375rem] font-bold whitespace-nowrap no-underline',
              'transition duration-(--dur-fast) hover:brightness-95 active:translate-y-px sm:gap-2.5 sm:px-3.5',
              provider.className,
            )}
          >
            {provider.icon}
            {provider.name}
          </a>
        ))}
      </div>
    </div>
  );
}
