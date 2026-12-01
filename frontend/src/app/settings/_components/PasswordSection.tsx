'use client';

import { useState } from 'react';
import { Button } from '@/components/ui/button';
import { Card, CardTitle } from '@/components/ui/card';
import { Field, FieldError, Input } from '@/components/ui/field';
import { Stepper } from '@/components/ui/stepper';
import { useInvalidateMe } from '@/hooks/useMe';
import { useAuthStore } from '@/stores/authStore';
import {
  ApiError,
  changePassword,
  requestPasswordSetup,
  verifyPasswordSetup,
  type MeResponse,
} from '@/lib/api';
import type { ShowToast } from '../_hooks/useSettingsToast';

const SETUP_STEPS = ['이메일 인증', '코드 확인', '비밀번호 설정'];
const STEP_INDEX = { idle: 0, 'code-sent': 1, 'code-verified': 2 } as const;

/** 비밀번호 보유 계정은 변경 폼, 소셜 전용 계정은 이메일 인증 3단계 후 설정. */
export function PasswordSection({ me, showToast }: { me: MeResponse | undefined; showToast: ShowToast }) {
  const invalidateMe = useInvalidateMe();
  const [pwStep, setPwStep] = useState<'idle' | 'code-sent' | 'code-verified'>('idle');
  const [currentPw, setCurrentPw] = useState('');
  const [newPw, setNewPw] = useState('');
  const [confirmPw, setConfirmPw] = useState('');
  const [pwCode, setPwCode] = useState('');
  const [verifyToken, setVerifyToken] = useState('');
  const [pwLoading, setPwLoading] = useState(false);
  const [pwError, setPwError] = useState<string | null>(null);

  const handlePasswordChange = async () => {
    if (newPw !== confirmPw) {
      setPwError('새 비밀번호가 일치하지 않습니다.');
      return;
    }
    if (newPw.length < 8) {
      setPwError('비밀번호는 8자 이상이어야 합니다.');
      return;
    }
    setPwLoading(true);
    setPwError(null);
    try {
      const payload = me?.hasPassword
        ? { currentPassword: currentPw, newPassword: newPw }
        : { verifyToken, newPassword: newPw };
      const result = await changePassword(payload);
      useAuthStore.getState().setTokens(result.access_token, result.refresh_token);
      showToast('비밀번호가 변경되었습니다.');
      setCurrentPw('');
      setNewPw('');
      setConfirmPw('');
      setPwStep('idle');
      setVerifyToken('');
      void invalidateMe();
    } catch (err) {
      setPwError(err instanceof ApiError ? err.message : '비밀번호 변경에 실패했습니다.');
    } finally {
      setPwLoading(false);
    }
  };

  const handleRequestSetupCode = async () => {
    setPwLoading(true);
    setPwError(null);
    try {
      await requestPasswordSetup();
      setPwStep('code-sent');
      showToast('이메일로 인증 코드를 전송했습니다.');
    } catch (err) {
      setPwError(err instanceof ApiError ? err.message : '코드 전송에 실패했습니다.');
    } finally {
      setPwLoading(false);
    }
  };

  const handleVerifySetupCode = async () => {
    if (!pwCode.trim()) return;
    setPwLoading(true);
    setPwError(null);
    try {
      const result = await verifyPasswordSetup(pwCode);
      setVerifyToken(result.verifyToken);
      setPwStep('code-verified');
    } catch (err) {
      setPwError(err instanceof ApiError ? err.message : '코드 인증에 실패했습니다.');
    } finally {
      setPwLoading(false);
    }
  };

  const newPasswordFields = (
    <>
      <Field label="새 비밀번호">
        <Input
          type="password"
          autoComplete="new-password"
          value={newPw}
          onChange={(e) => setNewPw(e.target.value)}
          placeholder="새 비밀번호 (8자 이상)"
        />
      </Field>
      <Field label="새 비밀번호 확인">
        <Input
          type="password"
          autoComplete="new-password"
          value={confirmPw}
          onChange={(e) => setConfirmPw(e.target.value)}
          placeholder="새 비밀번호 재입력"
        />
      </Field>
    </>
  );

  return (
    <Card className="grid gap-4">
      <CardTitle>비밀번호</CardTitle>

      {me?.hasPassword ? (
        /* 비밀번호 보유 유저: 변경 폼 */
        <div className="grid gap-3">
          <Field label="현재 비밀번호">
            <Input
              type="password"
              autoComplete="current-password"
              value={currentPw}
              onChange={(e) => setCurrentPw(e.target.value)}
              placeholder="현재 비밀번호"
            />
          </Field>
          {newPasswordFields}
          {pwError && <FieldError>{pwError}</FieldError>}
          <Button
            type="button"
            size="sm"
            className="justify-self-start"
            loading={pwLoading}
            disabled={!currentPw || !newPw || !confirmPw}
            onClick={() => void handlePasswordChange()}
          >
            비밀번호 변경
          </Button>
        </div>
      ) : (
        /* OAuth-only 유저: 3단계 이메일 인증 */
        <div className="grid gap-4">
          <Stepper steps={SETUP_STEPS} current={STEP_INDEX[pwStep]} />
          {pwStep === 'idle' && (
            <div className="grid gap-3">
              <p className="text-body text-fg-muted">
                소셜 로그인 계정입니다. 비밀번호를 설정하려면 이메일 인증이 필요합니다.
              </p>
              {pwError && <FieldError>{pwError}</FieldError>}
              <Button
                type="button"
                variant="ghost"
                size="sm"
                className="justify-self-start"
                loading={pwLoading}
                onClick={() => void handleRequestSetupCode()}
              >
                이메일 인증 코드 전송
              </Button>
            </div>
          )}
          {pwStep === 'code-sent' && (
            <div className="grid gap-3">
              <Field label="인증 코드" help="이메일로 전송된 6자리 코드를 입력하세요.">
                <Input
                  type="text"
                  inputMode="numeric"
                  autoComplete="one-time-code"
                  value={pwCode}
                  onChange={(e) => setPwCode(e.target.value)}
                  placeholder="인증 코드 6자리"
                  maxLength={6}
                />
              </Field>
              {pwError && <FieldError>{pwError}</FieldError>}
              <Button
                type="button"
                size="sm"
                className="justify-self-start"
                loading={pwLoading}
                disabled={pwCode.length < 6}
                onClick={() => void handleVerifySetupCode()}
              >
                확인
              </Button>
            </div>
          )}
          {pwStep === 'code-verified' && (
            <div className="grid gap-3">
              <p className="text-body text-fg-muted">인증이 완료되었습니다. 사용할 비밀번호를 입력하세요.</p>
              {newPasswordFields}
              {pwError && <FieldError>{pwError}</FieldError>}
              <Button
                type="button"
                size="sm"
                className="justify-self-start"
                loading={pwLoading}
                disabled={!newPw || !confirmPw}
                onClick={() => void handlePasswordChange()}
              >
                비밀번호 설정
              </Button>
            </div>
          )}
        </div>
      )}
    </Card>
  );
}
