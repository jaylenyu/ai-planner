'use client';

import { useEffect, useRef, Suspense } from 'react';
import { useRouter, useSearchParams } from 'next/navigation';
import { event } from '@/lib/ga4';
import { authApi } from '@/lib/api';
import { useAuthStore } from '../../../stores/authStore';

function CallbackHandler() {
  const router = useRouter();
  const searchParams = useSearchParams();
  // 1회용 코드라 effect가 두 번 실행되면(StrictMode) 두 번째 교환이 실패한다
  const exchanged = useRef(false);

  useEffect(() => {
    if (exchanged.current) return;
    exchanged.current = true;

    const code = searchParams.get('code');
    if (!code) {
      router.replace('/login?error=oauth_failed');
      return;
    }

    authApi
      .exchangeOAuthCode(code)
      .then((res) => {
        useAuthStore.getState().setTokens(res.access_token, res.refresh_token);
        event('login', { method: 'oauth' });
        router.replace('/plan');
      })
      .catch(() => {
        router.replace('/login?error=oauth_failed');
      });
  }, [router, searchParams]);

  return (
    <div className="flex min-h-screen items-center justify-center hero-pattern">
      <div className="text-center">
        <div className="mx-auto mb-4 h-10 w-10 animate-spin rounded-full border-4 border-stone-200 border-t-orange-500" />
        <p className="text-sm text-stone-500">로그인 처리 중...</p>
      </div>
    </div>
  );
}

export default function AuthCallbackPage() {
  return (
    <Suspense fallback={
      <div className="flex min-h-screen items-center justify-center hero-pattern">
        <div className="text-center">
          <div className="mx-auto mb-4 h-10 w-10 animate-spin rounded-full border-4 border-stone-200 border-t-orange-500" />
          <p className="text-sm text-stone-500">로그인 처리 중...</p>
        </div>
      </div>
    }>
      <CallbackHandler />
    </Suspense>
  );
}
