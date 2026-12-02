'use client';

import { Suspense, useState } from 'react';
import Link from 'next/link';
import { useRouter, useSearchParams } from 'next/navigation';
import { useAuth } from '../../../hooks/useAuth';
import { OAuthButtonList } from '../../../components/auth/OAuthButtonList';
import { AuthDivider, AuthHeading, authLinkClass } from '@/components/auth/AuthShell';
import { Alert } from '@/components/ui/alert';
import { Button } from '@/components/ui/button';
import { Field, Input } from '@/components/ui/field';
import { safeRedirectPath } from '@/lib/safe-redirect';

function LoginPageContent() {
  const router = useRouter();
  const searchParams = useSearchParams();
  const [email, setEmail] = useState('');
  const [password, setPassword] = useState('');
  const { login, loading, error, errorStatus } = useAuth();
  const isLocked = Boolean(error && errorStatus === 403 && error.includes('제한'));
  const redirectPath = safeRedirectPath(searchParams.get('redirect'));

  const handleSubmit = async (e: React.FormEvent) => {
    e.preventDefault();
    const ok = await login(email, password);
    if (ok) router.replace(redirectPath);
  };

  return (
    <>
      <AuthHeading title="로그인" />
      <form onSubmit={handleSubmit} className="grid gap-5">
        <Field label="이메일">
          <Input
            type="email"
            autoComplete="email"
            value={email}
            onChange={(e) => setEmail(e.target.value)}
            placeholder="example@email.com"
            required
          />
        </Field>
        <Field label="비밀번호">
          <Input
            type="password"
            autoComplete="current-password"
            value={password}
            onChange={(e) => setPassword(e.target.value)}
            placeholder="비밀번호를 입력하세요"
            required
          />
        </Field>
        {error && (
          <Alert variant="bad">
            <p>{error}</p>
            {isLocked && <p className="mt-1 text-caption font-bold">10분 후 다시 시도해주세요.</p>}
          </Alert>
        )}
        <div className="-my-2 flex justify-end">
          <Link
            href="/forgot-password"
            className="inline-flex min-h-11 items-center text-[0.9375rem] text-fg-muted hover:text-brand-700 hover:underline"
          >
            비밀번호를 잊으셨나요?
          </Link>
        </div>
        <Button type="submit" size="lg" loading={loading} className="w-full">
          {loading ? '로그인 중...' : '로그인'}
        </Button>
      </form>

      <AuthDivider />

      <Suspense fallback={null}>
        <OAuthButtonList actionLabel="로그인" />
      </Suspense>

      <p className="mt-6 text-center text-[0.9375rem] text-fg-muted">
        아직 계정이 없으신가요?{' '}
        <Link
          href={`/register${redirectPath ? `?redirect=${encodeURIComponent(redirectPath)}` : ''}`}
          className={authLinkClass}
        >
          회원가입
        </Link>
      </p>
    </>
  );
}

export default function LoginPage() {
  return (
    <Suspense fallback={null}>
      <LoginPageContent />
    </Suspense>
  );
}
