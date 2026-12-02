'use client';

import { useState, Suspense } from 'react';
import { useRouter, useSearchParams } from 'next/navigation';
import Link from 'next/link';
import { Check } from 'lucide-react';
import { api } from '../../../lib/api';
import { AuthHeading, AuthHeroIcon, authLinkClass } from '@/components/auth/AuthShell';
import { Alert } from '@/components/ui/alert';
import { Button } from '@/components/ui/button';
import { Field, Input } from '@/components/ui/field';
import { Skeleton } from '@/components/ui/skeleton';

function ResetPasswordForm() {
  const [password, setPassword] = useState('');
  const [confirm, setConfirm] = useState('');
  const [loading, setLoading] = useState(false);
  const [done, setDone] = useState(false);
  const [error, setError] = useState<string | null>(null);
  const router = useRouter();
  const searchParams = useSearchParams();
  const token = searchParams.get('token');

  const handleSubmit = async (e: React.FormEvent) => {
    e.preventDefault();
    if (password !== confirm) {
      setError('비밀번호가 일치하지 않습니다.');
      return;
    }
    if (!token) {
      setError('유효하지 않은 링크입니다.');
      return;
    }
    setLoading(true);
    setError(null);
    try {
      await api.post('/auth/reset-password', { token, password });
      setDone(true);
      setTimeout(() => router.push('/login'), 2000);
    } catch (err) {
      setError(err instanceof Error ? err.message : '오류가 발생했습니다.');
    } finally {
      setLoading(false);
    }
  };

  if (done) {
    return (
      <div className="grid justify-items-center gap-4 text-center">
        <AuthHeroIcon tone="success">
          <Check />
        </AuthHeroIcon>
        <h1 className="text-[1.5rem] font-extrabold tracking-tight">비밀번호가 변경되었습니다</h1>
        <p className="text-[0.9375rem] text-fg-muted">로그인 페이지로 이동합니다...</p>
      </div>
    );
  }

  return (
    <>
      <AuthHeading title="새 비밀번호 설정" description="새로 사용할 비밀번호를 입력하세요." />
      <form onSubmit={handleSubmit} className="grid gap-5">
        <Field label="새 비밀번호">
          <Input
            type="password"
            autoComplete="new-password"
            value={password}
            onChange={(e) => setPassword(e.target.value)}
            placeholder="6자 이상 입력하세요"
            minLength={6}
            required
          />
        </Field>
        <Field label="비밀번호 확인">
          <Input
            type="password"
            autoComplete="new-password"
            value={confirm}
            onChange={(e) => setConfirm(e.target.value)}
            placeholder="비밀번호를 다시 입력하세요"
            required
          />
        </Field>
        {error && <Alert variant="bad">{error}</Alert>}
        <Button type="submit" size="lg" loading={loading} className="w-full">
          {loading ? '변경 중...' : '비밀번호 변경'}
        </Button>
      </form>
    </>
  );
}

export default function ResetPasswordPage() {
  return (
    <>
      <Suspense
        fallback={
          <div role="status" aria-label="불러오는 중" className="grid gap-3">
            <Skeleton className="h-8 w-1/2" />
            <Skeleton className="h-11 w-full" />
            <Skeleton className="h-11 w-full" />
          </div>
        }
      >
        <ResetPasswordForm />
      </Suspense>
      <p className="mt-6 text-center text-[0.9375rem]">
        <Link href="/login" className={authLinkClass}>
          로그인으로 돌아가기
        </Link>
      </p>
    </>
  );
}
