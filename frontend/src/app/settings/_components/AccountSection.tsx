'use client';

import { useState } from 'react';
import { Button } from '@/components/ui/button';
import { Card, CardTitle } from '@/components/ui/card';
import { Field, Input } from '@/components/ui/field';
import { useInvalidateMe } from '@/hooks/useMe';
import { useAuthStore } from '@/stores/authStore';
import { ApiError, updateNickname, type MeResponse } from '@/lib/api';
import type { ShowToast } from '../_hooks/useSettingsToast';
import { EmailRegisterBox } from './EmailRegisterBox';

const NICKNAME_ALLOWED =
  /^[가-힣ㄱ-ㅎㅏ-ㅣa-zA-Z0-9]([가-힣ㄱ-ㅎㅏ-ㅣa-zA-Z0-9 _-]*[가-힣ㄱ-ㅎㅏ-ㅣa-zA-Z0-9])?$/;
const NICKNAME_HAS_LETTER = /[가-힣ㄱ-ㅎㅏ-ㅣa-zA-Z]/;

/** 닉네임 보기/편집 + 이메일 표시(없으면 등록 박스). */
export function AccountSection({ me, showToast }: { me: MeResponse | undefined; showToast: ShowToast }) {
  const invalidateMe = useInvalidateMe();
  const [nicknameEdit, setNicknameEdit] = useState(false);
  const [nicknameInput, setNicknameInput] = useState('');
  const [nicknameLoading, setNicknameLoading] = useState(false);
  const [nicknameError, setNicknameError] = useState<string | null>(null);

  const handleNicknameChange = async () => {
    const trimmed = nicknameInput.replace(/\s+/g, ' ').trim();
    if (trimmed.length < 2 || trimmed.length > 20) {
      setNicknameError('닉네임은 2자 이상 20자 이하로 입력해주세요.');
      return;
    }
    if (!NICKNAME_ALLOWED.test(trimmed)) {
      setNicknameError('한글·영문·숫자·공백·밑줄·하이픈만 사용 가능하며, 첫/끝 글자는 한글·영문·숫자여야 합니다.');
      return;
    }
    if (!NICKNAME_HAS_LETTER.test(trimmed)) {
      setNicknameError('한글 또는 영문이 하나 이상 포함되어야 합니다.');
      return;
    }
    setNicknameLoading(true);
    setNicknameError(null);
    try {
      const result = await updateNickname(trimmed);
      useAuthStore.getState().setTokens(result.access_token, result.refresh_token);
      void invalidateMe();
      setNicknameEdit(false);
      setNicknameInput('');
      showToast('닉네임이 변경되었습니다.');
    } catch (err) {
      setNicknameError(err instanceof ApiError ? err.message : '닉네임 변경에 실패했습니다.');
    } finally {
      setNicknameLoading(false);
    }
  };

  return (
    <Card className="grid gap-4">
      <CardTitle>계정</CardTitle>
      <div className="grid gap-1">
        <p className="text-caption font-bold text-fg-muted">닉네임</p>
        {nicknameEdit ? (
          <div className="grid gap-2">
            <Field label={<span className="sr-only">새 닉네임</span>} error={nicknameError}>
              <Input
                type="text"
                value={nicknameInput}
                onChange={(e) => {
                  setNicknameInput(e.target.value);
                  setNicknameError(null);
                }}
                maxLength={20}
                placeholder="새 닉네임 입력"
              />
            </Field>
            <div className="flex gap-2">
              <Button
                type="button"
                size="sm"
                loading={nicknameLoading}
                disabled={!nicknameInput.trim()}
                onClick={() => void handleNicknameChange()}
              >
                저장
              </Button>
              <Button
                type="button"
                variant="ghost"
                size="sm"
                onClick={() => {
                  setNicknameEdit(false);
                  setNicknameInput('');
                  setNicknameError(null);
                }}
              >
                취소
              </Button>
            </div>
          </div>
        ) : (
          <div className="flex items-center justify-between gap-3">
            <p className="min-w-0 text-body font-bold break-all">{me?.nickname ?? '-'}</p>
            <Button
              type="button"
              variant="ghost"
              size="sm"
              onClick={() => {
                setNicknameEdit(true);
                setNicknameInput(me?.nickname ?? '');
              }}
            >
              변경
            </Button>
          </div>
        )}
      </div>
      <div className="grid gap-1">
        <p className="text-caption font-bold text-fg-muted">이메일</p>
        <p className="text-body font-bold break-all">{me?.email ?? '등록된 이메일이 없습니다.'}</p>
      </div>
      {!me?.email && <EmailRegisterBox me={me} showToast={showToast} />}
    </Card>
  );
}
