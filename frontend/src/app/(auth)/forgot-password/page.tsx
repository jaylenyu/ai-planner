'use client';

import { useState } from 'react';
import Link from 'next/link';
import { Check } from 'lucide-react';
import { api } from '../../../lib/api';
import { AuthHeading, AuthHeroIcon, authLinkClass } from '@/components/auth/AuthShell';
import { Alert } from '@/components/ui/alert';
import { Button } from '@/components/ui/button';
import { Field, Input } from '@/components/ui/field';
import { TurnstileBox } from '@/components/auth/TurnstileBox';

export default function ForgotPasswordPage() {
  const [email, setEmail] = useState('');
  const [loading, setLoading] = useState(false);
  const [sent, setSent] = useState(false);
  const [error, setError] = useState<string | null>(null);
  const [captchaToken, setCaptchaToken] = useState('');
  const [captchaKey, setCaptchaKey] = useState(0);

  const handleSubmit = async (e: React.FormEvent) => {
    e.preventDefault();
    setLoading(true);
    setError(null);
    try {
      // 토큰이 없으면(사이트키 미설정/위젯 실패) 필드를 생략한다. 서버는 TURNSTILE_REQUIRED 일 때만 필수로 본다.
      await api.post('/auth/forgot-password', captchaToken ? { email, captchaToken } : { email });
      setSent(true);
    } catch (err) {
      setError(err instanceof Error ? err.message : '오류가 발생했습니다.');
      // Turnstile 토큰은 1회용이라 실패 후에는 위젯을 다시 그린다.
      setCaptchaToken('');
      setCaptchaKey((key) => key + 1);
    } finally {
      setLoading(false);
    }
  };

  return (
    <>
      {sent ? (
        <div className="grid justify-items-center gap-4 text-center">
          <AuthHeroIcon tone="success">
            <Check />
          </AuthHeroIcon>
          <h1 className="text-[1.5rem] font-extrabold tracking-tight">이메일을 전송했습니다</h1>
          <p className="text-[0.9375rem] text-fg-muted">
            <span className="font-bold break-all text-fg">{email}</span>로 비밀번호 재설정 링크를 보냈어요.
            <br />
            메일함을 확인해주세요. (1시간 내 유효)
          </p>
        </div>
      ) : (
        <>
          <AuthHeading title="비밀번호 재설정" description="가입한 이메일 주소를 입력하면 재설정 링크를 보내드려요." />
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
            <TurnstileBox key={`forgot-turnstile-${captchaKey}`} onToken={setCaptchaToken} />
            {error && <Alert variant="bad">{error}</Alert>}
            <Button type="submit" size="lg" loading={loading} className="w-full">
              {loading ? '전송 중...' : '재설정 링크 보내기'}
            </Button>
          </form>
        </>
      )}

      <p className="mt-6 text-center text-[0.9375rem]">
        <Link href="/login" className={authLinkClass}>
          로그인으로 돌아가기
        </Link>
      </p>
    </>
  );
}
