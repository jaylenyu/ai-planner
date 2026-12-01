'use client';

import { useState } from 'react';
import { useRouter } from 'next/navigation';
import { CircleCheck } from 'lucide-react';
import { Button } from '@/components/ui/button';
import { Dialog } from '@/components/ui/dialog';
import { Field, Input } from '@/components/ui/field';
import { useAuthStore } from '@/stores/authStore';
import { ApiError, deleteMe, requestPasswordSetup, verifyPasswordSetup, type MeResponse } from '@/lib/api';
import type { ShowToast } from '../_hooks/useSettingsToast';

interface Props {
  open: boolean;
  onOpenChange: (open: boolean) => void;
  me: MeResponse | undefined;
  showToast: ShowToast;
}

/** 회원탈퇴: 비밀번호 보유 계정은 비밀번호 확인, 소셜 전용 계정은 이메일 코드 인증 후 진행. 640px 미만에서는 바텀시트. */
export function DeleteAccountDialog({ open, onOpenChange, me, showToast }: Props) {
  const router = useRouter();
  const [deleteLoading, setDeleteLoading] = useState(false);
  const [deletePw, setDeletePw] = useState('');
  const [deleteStep, setDeleteStep] = useState<'idle' | 'code-sent' | 'code-verified'>('idle');
  const [deleteCode, setDeleteCode] = useState('');
  const [deleteVerifyToken, setDeleteVerifyToken] = useState('');

  const close = () => {
    onOpenChange(false);
    setDeletePw('');
    setDeleteStep('idle');
    setDeleteCode('');
    setDeleteVerifyToken('');
  };

  const handleDeleteMe = async () => {
    setDeleteLoading(true);
    try {
      const payload = me?.hasPassword ? { password: deletePw } : { verifyToken: deleteVerifyToken };
      await deleteMe(payload);
      useAuthStore.getState().clearTokens();
      router.replace('/login?deleted=1');
    } catch (err) {
      showToast(err instanceof ApiError ? err.message : '탈퇴 처리에 실패했습니다.', 'error');
    } finally {
      setDeleteLoading(false);
    }
  };

  const handleRequestDeleteCode = async () => {
    setDeleteLoading(true);
    try {
      await requestPasswordSetup();
      setDeleteStep('code-sent');
    } catch (err) {
      showToast(err instanceof ApiError ? err.message : '코드 전송에 실패했습니다.', 'error');
    } finally {
      setDeleteLoading(false);
    }
  };

  const handleVerifyDeleteCode = async () => {
    if (!deleteCode.trim()) return;
    setDeleteLoading(true);
    try {
      const result = await verifyPasswordSetup(deleteCode);
      setDeleteVerifyToken(result.verifyToken);
      setDeleteStep('code-verified');
    } catch (err) {
      showToast(err instanceof ApiError ? err.message : '코드 인증에 실패했습니다.', 'error');
    } finally {
      setDeleteLoading(false);
    }
  };

  return (
    <Dialog
      open={open}
      onOpenChange={(next) => {
        if (next) onOpenChange(true);
        else close();
      }}
      title="회원탈퇴"
      description="계정이 비활성화되고 30일 후 영구 삭제됩니다. 이 작업은 되돌릴 수 없습니다."
      footer={
        <>
          <Button type="button" variant="ghost" size="sm" onClick={close}>
            취소
          </Button>
          <Button
            type="button"
            variant="danger"
            size="sm"
            loading={deleteLoading}
            disabled={me?.hasPassword ? !deletePw : deleteStep !== 'code-verified'}
            onClick={() => void handleDeleteMe()}
          >
            탈퇴하기
          </Button>
        </>
      }
    >
      <div className="grid gap-3">
        {me?.hasPassword && deleteStep === 'idle' && (
          <Field label="비밀번호 확인">
            <Input
              type="password"
              autoComplete="current-password"
              value={deletePw}
              onChange={(e) => setDeletePw(e.target.value)}
              placeholder="비밀번호"
            />
          </Field>
        )}

        {!me?.hasPassword && deleteStep === 'idle' && (
          <Button
            type="button"
            variant="ghost"
            size="sm"
            className="justify-self-start"
            loading={deleteLoading}
            onClick={() => void handleRequestDeleteCode()}
          >
            이메일 인증 코드 전송
          </Button>
        )}
        {!me?.hasPassword && deleteStep === 'code-sent' && (
          <div className="grid gap-2">
            <Field label="인증 코드" help="이메일로 전송된 6자리 코드를 입력하세요.">
              <Input
                type="text"
                inputMode="numeric"
                autoComplete="one-time-code"
                value={deleteCode}
                onChange={(e) => setDeleteCode(e.target.value)}
                placeholder="인증 코드 6자리"
                maxLength={6}
              />
            </Field>
            <Button
              type="button"
              variant="ghost"
              size="sm"
              className="justify-self-start"
              loading={deleteLoading}
              disabled={deleteCode.length < 6}
              onClick={() => void handleVerifyDeleteCode()}
            >
              확인
            </Button>
          </div>
        )}
        {!me?.hasPassword && deleteStep === 'code-verified' && (
          <p role="status" className="flex items-center gap-1.5 text-body font-bold text-success">
            <CircleCheck aria-hidden="true" className="size-5 shrink-0" />
            인증 완료. 탈퇴 버튼을 눌러 진행하세요.
          </p>
        )}
      </div>
    </Dialog>
  );
}
