'use client';

import { useState } from 'react';
import { Button } from '@/components/ui/button';
import { Field, Input } from '@/components/ui/field';
import { TurnstileBox } from '@/components/auth/TurnstileBox';
import { useInvalidateMe } from '@/hooks/useMe';
import { useAuthStore } from '@/stores/authStore';
import { ApiError, authApi, updateEmail, type MeResponse } from '@/lib/api';
import type { ShowToast } from '../_hooks/useSettingsToast';

/** 이메일이 없는 계정의 이메일 등록: Turnstile + 코드 2단계. */
export function EmailRegisterBox({ me, showToast }: { me: MeResponse | undefined; showToast: ShowToast }) {
  const invalidateMe = useInvalidateMe();
  const [emailStep, setEmailStep] = useState<'idle' | 'code-sent'>('idle');
  const [emailInput, setEmailInput] = useState('');
  const [emailCode, setEmailCode] = useState('');
  const [currentPassword, setCurrentPassword] = useState('');
  const [emailCaptchaToken, setEmailCaptchaToken] = useState('');
  const [emailCaptchaKey, setEmailCaptchaKey] = useState(0);
  const [emailLoading, setEmailLoading] = useState(false);
  const [emailError, setEmailError] = useState<string | null>(null);

  const handleRequestEmailCode = async () => {
    const nextEmail = emailInput.trim().toLowerCase();
    if (!nextEmail) {
      setEmailError('이메일을 입력해주세요.');
      return;
    }
    if (!emailCaptchaToken) {
      setEmailError('보안 인증을 완료해주세요.');
      return;
    }
    setEmailLoading(true);
    setEmailError(null);
    try {
      await authApi.requestEmailCode(nextEmail, emailCaptchaToken);
      setEmailStep('code-sent');
      setEmailInput(nextEmail);
      setEmailCaptchaToken('');
      setEmailCaptchaKey((key) => key + 1);
      showToast('인증 코드를 전송했습니다.');
    } catch (err) {
      setEmailError(err instanceof ApiError ? err.message : '코드 전송에 실패했습니다.');
    } finally {
      setEmailLoading(false);
    }
  };

  const handleVerifyAndSaveEmail = async () => {
    const nextEmail = emailInput.trim().toLowerCase();
    if (!nextEmail || emailCode.length !== 6) return;
    if (me?.hasPassword && !currentPassword) {
      setEmailError('현재 비밀번호를 입력해주세요.');
      return;
    }
    setEmailLoading(true);
    setEmailError(null);
    try {
      await authApi.verifyEmailCode(nextEmail, emailCode);
      const tokens = await updateEmail({
        email: nextEmail,
        ...(me?.hasPassword ? { currentPassword } : {}),
      });
      useAuthStore.getState().setTokens(tokens.access_token, tokens.refresh_token);
      setEmailStep('idle');
      setEmailInput('');
      setEmailCode('');
      setCurrentPassword('');
      void invalidateMe();
      showToast('이메일이 등록되었습니다.');
    } catch (err) {
      setEmailError(err instanceof ApiError ? err.message : '이메일 등록에 실패했습니다.');
    } finally {
      setEmailLoading(false);
    }
  };

  return (
    <div className="grid gap-3 rounded-md border-(length:--bw) border-border bg-surface-2 p-4">
      <div>
        <h3 className="text-body font-extrabold">이메일 등록</h3>
        <p className="mt-0.5 text-caption text-fg-muted">
          안내 메일과 비밀번호 설정을 사용하려면 이메일 인증이 필요합니다.
        </p>
      </div>
      <Field label="이메일" error={emailError}>
        <Input
          type="email"
          autoComplete="email"
          value={emailInput}
          onChange={(e) => setEmailInput(e.target.value)}
          placeholder="example@email.com"
          disabled={emailStep === 'code-sent'}
        />
      </Field>
      {emailStep === 'idle' ? (
        <>
          <TurnstileBox key={`email-turnstile-${emailCaptchaKey}`} onToken={setEmailCaptchaToken} />
          <Button
            type="button"
            size="sm"
            className="justify-self-start"
            loading={emailLoading}
            disabled={!emailInput.trim()}
            onClick={() => void handleRequestEmailCode()}
          >
            인증코드 전송
          </Button>
        </>
      ) : (
        <div className="grid gap-3">
          {me?.hasPassword && (
            <Field label="현재 비밀번호" help="본인 확인을 위해 현재 비밀번호가 필요합니다.">
              <Input
                type="password"
                autoComplete="current-password"
                value={currentPassword}
                onChange={(e) => setCurrentPassword(e.target.value)}
                placeholder="현재 비밀번호"
              />
            </Field>
          )}
          <div className="flex flex-col gap-2 sm:flex-row sm:items-end">
            <Field label="인증 코드" className="flex-1">
              <Input
                type="text"
                inputMode="numeric"
                autoComplete="one-time-code"
                maxLength={6}
                value={emailCode}
                onChange={(e) => setEmailCode(e.target.value.replace(/\D/g, '').slice(0, 6))}
                placeholder="6자리 코드"
              />
            </Field>
            <Button
              type="button"
              size="sm"
              loading={emailLoading}
              disabled={emailCode.length !== 6}
              onClick={() => void handleVerifyAndSaveEmail()}
            >
              이메일 등록
            </Button>
          </div>
        </div>
      )}
    </div>
  );
}
