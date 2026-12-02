import type { SubscriptionStatus } from './types';

/** 알림 type 원문 → 화면 라벨. NotificationBell 의 목록과 같은 값이다. */
export const NOTIFICATION_TYPE_LABEL: Record<string, string> = {
  plan_created: '플랜 생성됨',
  plan_edited: '플랜 수정됨',
  plan_shared: '플랜 공유됨',
  plan_deleted: '플랜 삭제됨',
  plan_item_added: '일정 추가됨',
  plan_item_updated: '일정 수정됨',
  plan_item_deleted: '일정 삭제됨',
  memo_added: '메모 추가됨',
  invite_received: '초대 받음',
  workspace_joined: '커플플랜 합류',
  workspace_dissolved: '커플플랜 해체됨',
};

export const SUBSCRIPTION_STATUS_LABEL: Record<
  SubscriptionStatus,
  { label: string; variant: 'ok' | 'warn' | 'bad' | 'neutral' }
> = {
  active: { label: '이용 중', variant: 'ok' },
  inactive: { label: '미구독', variant: 'neutral' },
  grace: { label: '유예 기간', variant: 'warn' },
  expired: { label: '만료', variant: 'bad' },
  cancelled: { label: '해지됨', variant: 'neutral' },
};
