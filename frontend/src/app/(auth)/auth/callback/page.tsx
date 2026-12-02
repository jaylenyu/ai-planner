'use client';

import { useEffect, useRef, Suspense } from 'react';
import { useRouter, useSearchParams } from 'next/navigation';
import { event } from '@/lib/ga4';
import { authApi } from '@/lib/api';
import { useAuthStore } from '@/stores/authStore';
import { Spinner } from '@/components/ui/spinner';

function Processing() {
  return (
    <div role="status" className="grid justify-items-center gap-4 py-8 text-center">
      <Spinner className="size-10 text-brand-600" />
      <p className="text-[0.9375rem] text-fg-muted">로그인 처리 중...</p>
    </div>
  );
}

function CallbackHandler() {
  const router = useRouter();
  const searchParams = useSearchParams();
  // 1회용 코드라 effect가 두 번 실행되면(StrictMode) 두 번째 교환이 실패한다
  const exchanged = useRef(false);

  useEffect(() => {
    if (exchanged.current) return;
    exchanged.current = true;

    const code = searchParams.get('code');
    // 1회용 코드를 읽은 직후 주소창/히스토리에서 제거한다(뒤로가기·새로고침·Referer·분석 도구로 유출 방지).
    if (code) window.history.replaceState(null, '', window.location.pathname);
    if (!code) {
      // 새로고침 등으로 코드가 이미 지워졌다면, 교환이 끝나 로그인된 상태일 때 오류 없이 이어간다.
      router.replace(useAuthStore.getState().accessToken ? '/plan' : '/login?error=oauth_failed');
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

  return <Processing />;
}

export default function AuthCallbackPage() {
  return (
    <Suspense fallback={<Processing />}>
      <CallbackHandler />
    </Suspense>
  );
}
