'use client';

import { useState } from 'react';
import { ConfirmDialog } from '@/components/custom/ConfirmDialog';
import { Badge } from '@/components/ui/badge';
import { Button } from '@/components/ui/button';
import { Card, CardTitle } from '@/components/ui/card';
import { useInvalidateMe } from '@/hooks/useMe';
import { API_BASE_URL, ApiError, requestOAuthLinkToken, unlinkOAuth, type MeResponse } from '@/lib/api';
import type { ShowToast } from '../_hooks/useSettingsToast';

export type Provider = 'google' | 'kakao' | 'naver';

export const providerNames: Record<Provider, string> = {
  google: 'Google',
  kakao: '카카오',
  naver: '네이버',
};

const providers: Provider[] = ['google', 'kakao', 'naver'];

/** google·kakao·naver 연결/해제 + 해제 확인 다이얼로그. */
export function SocialSection({ me, showToast }: { me: MeResponse | undefined; showToast: ShowToast }) {
  const invalidateMe = useInvalidateMe();
  const [unlinkTarget, setUnlinkTarget] = useState<Provider | null>(null);
  const [unlinkLoading, setUnlinkLoading] = useState(false);

  const handleLinkOAuth = async (provider: Provider) => {
    try {
      await requestOAuthLinkToken(provider);
      window.location.href = `${API_BASE_URL}/auth/${provider}`;
    } catch (err) {
      showToast(err instanceof ApiError ? err.message : '소셜 연결 시작에 실패했습니다.', 'error');
    }
  };

  const handleUnlinkOAuth = async () => {
    if (!unlinkTarget) return;
    setUnlinkLoading(true);
    try {
      await unlinkOAuth(unlinkTarget);
      void invalidateMe();
      showToast(`${providerNames[unlinkTarget]} 연결이 해제되었습니다.`);
    } catch (err) {
      showToast(err instanceof ApiError ? err.message : '연결 해제에 실패했습니다.', 'error');
    } finally {
      setUnlinkLoading(false);
      setUnlinkTarget(null);
    }
  };

  return (
    <Card className="grid gap-2">
      <CardTitle>소셜 연동</CardTitle>
      <ul className="divide-y divide-border">
        {providers.map((provider) => {
          const connected = me?.providers[provider] ?? false;
          return (
            <li key={provider} className="flex min-h-14 items-center justify-between gap-3 py-2">
              <div className="flex items-center gap-2">
                <span className="text-body font-bold">{providerNames[provider]}</span>
                {connected && <Badge variant="ok">연결됨</Badge>}
              </div>
              {connected ? (
                <Button
                  type="button"
                  variant="ghost"
                  size="sm"
                  aria-label={`${providerNames[provider]} 연결 해제`}
                  onClick={() => setUnlinkTarget(provider)}
                >
                  해제
                </Button>
              ) : (
                <Button
                  type="button"
                  variant="ghost"
                  size="sm"
                  aria-label={`${providerNames[provider]} 연결`}
                  onClick={() => void handleLinkOAuth(provider)}
                >
                  연결
                </Button>
              )}
            </li>
          );
        })}
      </ul>

      <ConfirmDialog
        open={!!unlinkTarget}
        onOpenChange={(open) => {
          if (!open) setUnlinkTarget(null);
        }}
        title={`${unlinkTarget ? providerNames[unlinkTarget] : ''} 연결을 해제할까요?`}
        description="해제 후 해당 소셜 계정으로 로그인할 수 없습니다."
        confirmLabel="해제"
        destructive
        loading={unlinkLoading}
        onConfirm={() => void handleUnlinkOAuth()}
      />
    </Card>
  );
}
