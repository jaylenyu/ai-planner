'use client';

import { useQuery } from '@tanstack/react-query';
import { adminApi } from '@/lib/api';
import { AdminPageHeader } from '../_components/AdminPageHeader';
import { AdminSectionCard } from '../_components/AdminSectionCard';
import { AdminTable } from '../_components/AdminTable';
import { PaymentBadge, SubscriptionBadge } from '../_components/StatusBadges';

function money(value: number) {
  return `₩${new Intl.NumberFormat('ko-KR').format(value)}`;
}

export default function AdminBillingPage() {
  const query = useQuery({
    queryKey: ['admin', 'billing'],
    queryFn: () => adminApi.billing(),
  });

  const statusCounts = query.data?.statusCounts ?? {};
  const subscriptions = query.data?.subscriptions ?? [];
  const payments = query.data?.payments ?? [];
  const failedPayments = query.data?.failedPayments ?? [];

  return (
    <>
      <AdminPageHeader
        breadcrumb="구독·결제"
        title="구독과 결제 추적"
        description="상태별 구독 현황과 실패한 결제를 빠르게 확인합니다."
      />

      <AdminSectionCard title="구독 상태 분포" description="상태별 구독자 수를 요약합니다.">
        <div className="grid gap-3 sm:grid-cols-2 lg:grid-cols-4">
          {Object.entries(statusCounts).map(([status, count]) => (
            <div key={status} className="grid gap-1.5 rounded-md bg-surface-2 px-3 py-3">
              <span className="justify-self-start">
                <SubscriptionBadge status={status} />
              </span>
              <p className="tnum text-[1.5rem] leading-none font-(weight:--fw-heading)">{count}</p>
            </div>
          ))}
        </div>
      </AdminSectionCard>

      <div className="grid min-w-0 gap-5 2xl:grid-cols-2">
        <AdminSectionCard title="활성 구독 테이블" description="현재 활성 상태인 구독과 요금제를 확인합니다.">
          <AdminTable
            rows={subscriptions}
            rowKey={(s) => s.id}
            empty="활성 구독이 없습니다."
            columns={[
              { header: '사용자', cell: (s) => <span className="font-bold break-all">{s.user.email}</span> },
              { header: '요금제', cell: (s) => s.planCode },
              { header: '상태', cell: (s) => <SubscriptionBadge status={s.status} /> },
            ]}
          />
        </AdminSectionCard>

        <AdminSectionCard title="결제 로그" description="실패 결제와 최근 결제 기록을 함께 제공합니다.">
          <AdminTable
            rows={failedPayments}
            rowKey={(p) => p.id}
            empty="실패한 결제가 없습니다."
            columns={[
              {
                header: '사용자',
                cell: (p) => (
                  <div className="min-w-0">
                    <p className="font-bold break-all">{p.user.email}</p>
                    <p className="text-label text-fg-muted">{p.failReason ?? '사유 없음'}</p>
                  </div>
                ),
              },
              { header: '주문', cell: (p) => <span className="whitespace-nowrap">{p.orderId}</span> },
              { header: '금액', align: 'right', cell: (p) => money(p.amount) },
              { header: '상태', cell: (p) => <PaymentBadge status={p.status} /> },
            ]}
          />
          <div className="rounded-md bg-surface-2 px-3 py-2.5 text-cell">
            <p className="font-bold">최근 50건</p>
            <p className="mt-0.5 text-fg-muted">Toss 콘솔 딥링크는 운영용 환경변수 연결 후 활성화됩니다.</p>
          </div>
          <AdminTable
            rows={payments.slice(0, 5)}
            rowKey={(p) => p.id}
            empty="최근 결제가 없습니다."
            columns={[
              { header: '주문', cell: (p) => <span className="whitespace-nowrap">{p.orderId}</span> },
              { header: '금액', align: 'right', cell: (p) => money(p.amount) },
              { header: '상태', cell: (p) => <PaymentBadge status={p.status} /> },
            ]}
          />
        </AdminSectionCard>
      </div>
    </>
  );
}
