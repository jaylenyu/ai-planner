import type { SubscriptionStatusResponse } from '@/lib/types';

/** 서버 planCode 원문 대신 화면에 보이는 이름 */
const PLAN_LABEL: Record<string, string> = {
  couple_monthly: '커플 공유 일정',
};

export function planName(status: SubscriptionStatusResponse | null) {
  if (!status?.hasAccess) return '무료 플랜';
  return PLAN_LABEL[status.subscription.planCode] ?? '커플 공유 일정';
}

export type SubscriptionView = 'none' | 'active' | 'cancelled' | 'grace';

/** 화면 분기용 상태. 기존 분기(hasAccess + cancelledAt, status === 'grace')를 한 곳에 모은다. */
export function subscriptionView(status: SubscriptionStatusResponse | null): SubscriptionView {
  if (!status?.hasAccess) return 'none';
  if (status.subscription.cancelledAt) return 'cancelled';
  if (status.subscription.status === 'grace') return 'grace';
  return 'active';
}

export function formatDate(iso: string) {
  return new Date(iso).toLocaleDateString('ko-KR', { year: 'numeric', month: 'long', day: 'numeric' });
}
