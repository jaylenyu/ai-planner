import { Check, CircleAlert, Clock, Minus, TriangleAlert, X } from 'lucide-react';
import { Badge } from '@/components/ui/badge';

/** 구독/결제 상태를 색 + 아이콘 + 원문 라벨로 표시한다. 모르는 값은 중립 배지. */
export function SubscriptionBadge({ status }: { status: string }) {
  switch (status.toLowerCase()) {
    case 'active':
      return <Badge variant="ok" icon={Check}>{status}</Badge>;
    case 'grace':
      return <Badge variant="warn" icon={TriangleAlert}>{status}</Badge>;
    case 'cancelled':
    case 'canceled':
      return <Badge variant="bad" icon={X}>{status}</Badge>;
    default:
      return <Badge variant="neutral" icon={Minus}>{status}</Badge>;
  }
}

export function PaymentBadge({ status }: { status: string }) {
  switch (status.toUpperCase()) {
    case 'DONE':
      return <Badge variant="ok" icon={Check}>{status}</Badge>;
    case 'FAILED':
      return <Badge variant="bad" icon={CircleAlert}>{status}</Badge>;
    case 'READY':
      return <Badge variant="warn" icon={Clock}>{status}</Badge>;
    default:
      return <Badge variant="neutral" icon={Minus}>{status}</Badge>;
  }
}
