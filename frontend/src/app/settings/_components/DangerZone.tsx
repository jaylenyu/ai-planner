'use client';

import { useState } from 'react';
import { useRouter } from 'next/navigation';
import { ConfirmDialog } from '@/components/custom/ConfirmDialog';
import { Button } from '@/components/ui/button';
import { Card, CardTitle } from '@/components/ui/card';
import { useAuthStore } from '@/stores/authStore';
import { ApiError, logoutAll, type MeResponse } from '@/lib/api';
import type { ShowToast } from '../_hooks/useSettingsToast';
import { DeleteAccountDialog } from './DeleteAccountDialog';

const dangerGhost = 'border-danger text-danger hover:bg-danger-bg';

/** 모든 기기 로그아웃 + 회원탈퇴. 탭과 무관하게 항상 같은 자리에 둔다. */
export function DangerZone({ me, showToast }: { me: MeResponse | undefined; showToast: ShowToast }) {
  const router = useRouter();
  const [logoutAllOpen, setLogoutAllOpen] = useState(false);
  const [logoutAllLoading, setLogoutAllLoading] = useState(false);
  const [deleteOpen, setDeleteOpen] = useState(false);

  const handleLogoutAll = async () => {
    setLogoutAllLoading(true);
    try {
      await logoutAll();
      useAuthStore.getState().clearTokens();
      router.replace('/login');
    } catch (err) {
      showToast(err instanceof ApiError ? err.message : '로그아웃에 실패했습니다.', 'error');
    } finally {
      setLogoutAllLoading(false);
      setLogoutAllOpen(false);
    }
  };

  return (
    <>
      <Card className="grid gap-4 border-danger bg-danger-bg">
        <CardTitle className="text-danger">위험 영역</CardTitle>
        <div className="flex flex-col gap-3 sm:flex-row sm:items-center sm:justify-between">
          <div>
            <p className="text-body font-bold">모든 기기 로그아웃</p>
            <p className="mt-0.5 text-caption text-fg-muted">현재 기기를 포함한 모든 기기에서 로그아웃합니다.</p>
          </div>
          <Button
            type="button"
            variant="ghost"
            size="sm"
            className={`shrink-0 ${dangerGhost}`}
            onClick={() => setLogoutAllOpen(true)}
          >
            로그아웃
          </Button>
        </div>
        <hr className="border-danger/30" />
        <div className="flex flex-col gap-3 sm:flex-row sm:items-center sm:justify-between">
          <div>
            <p className="text-body font-bold">회원탈퇴</p>
            <p className="mt-0.5 text-caption text-fg-muted">
              계정이 비활성화되고 30일 후 영구 삭제됩니다. 활성 구독도 함께 취소됩니다.
            </p>
          </div>
          <Button
            type="button"
            variant="ghost"
            size="sm"
            className={`shrink-0 ${dangerGhost}`}
            onClick={() => setDeleteOpen(true)}
          >
            탈퇴
          </Button>
        </div>
      </Card>

      {/* 모든 기기 로그아웃 확인 */}
      <ConfirmDialog
        open={logoutAllOpen}
        onOpenChange={setLogoutAllOpen}
        title="모든 기기에서 로그아웃할까요?"
        description="현재 기기를 포함한 모든 기기에서 로그아웃됩니다."
        confirmLabel="로그아웃"
        destructive
        loading={logoutAllLoading}
        onConfirm={() => void handleLogoutAll()}
      />

      <DeleteAccountDialog open={deleteOpen} onOpenChange={setDeleteOpen} me={me} showToast={showToast} />
    </>
  );
}
