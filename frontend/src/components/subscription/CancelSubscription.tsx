'use client';

import { useState } from 'react';
import { ConfirmDialog } from '@/components/custom/ConfirmDialog';
import { Button } from '@/components/ui/button';
import { Dialog } from '@/components/ui/dialog';
import { billingApi } from '@/lib/api';
import type { SubscriptionStatusResponse } from '@/lib/types';
import { formatDate } from './labels';

/** 구독 취소/재구독 상태와 핸들러. 구독 페이지와 마이페이지가 같은 흐름을 쓴다(호출 순서는 기존 그대로). */
export function useSubscriptionActions(
  status: SubscriptionStatusResponse | null,
  refetch: () => Promise<unknown>,
) {
  const [cancelOpen, setCancelOpen] = useState(false);
  const [cancelLoading, setCancelLoading] = useState(false);
  const [cancelSuccessOpen, setCancelSuccessOpen] = useState(false);
  const [cancelledUntil, setCancelledUntil] = useState<string | null>(null);
  const [resubscribeLoading, setResubscribeLoading] = useState(false);

  const handleResubscribe = async () => {
    setResubscribeLoading(true);
    try {
      await billingApi.resubscribe();
      await refetch();
    } finally {
      setResubscribeLoading(false);
    }
  };

  const handleCancelSubscription = async () => {
    setCancelLoading(true);
    try {
      const endDate = status?.subscription.currentPeriodEnd ?? null;
      await billingApi.cancel();
      await refetch();
      setCancelledUntil(endDate);
      setCancelOpen(false);
      setCancelSuccessOpen(true);
    } finally {
      setCancelLoading(false);
    }
  };

  return {
    cancelOpen,
    setCancelOpen,
    cancelLoading,
    cancelSuccessOpen,
    setCancelSuccessOpen,
    cancelledUntil,
    resubscribeLoading,
    handleResubscribe,
    handleCancelSubscription,
  };
}

type Actions = ReturnType<typeof useSubscriptionActions>;

export function CancelSubscriptionDialogs({ actions }: { actions: Actions }) {
  return (
    <>
      <ConfirmDialog
        open={actions.cancelOpen}
        onOpenChange={actions.setCancelOpen}
        title="구독을 취소할까요?"
        description="취소 후에도 현재 결제 기간이 끝날 때까지 서비스를 이용할 수 있습니다."
        confirmLabel="구독 취소"
        cancelLabel="돌아가기"
        destructive
        loading={actions.cancelLoading}
        onConfirm={() => void actions.handleCancelSubscription()}
      />
      <Dialog
        open={actions.cancelSuccessOpen}
        onOpenChange={actions.setCancelSuccessOpen}
        title="구독이 취소되었습니다"
        description={
          actions.cancelledUntil
            ? `${formatDate(actions.cancelledUntil)}까지 서비스를 계속 이용하실 수 있습니다.`
            : '구독이 정상적으로 취소되었습니다.'
        }
        hideClose
        footer={
          <Button type="button" size="sm" onClick={() => actions.setCancelSuccessOpen(false)}>
            확인
          </Button>
        }
      />
    </>
  );
}
