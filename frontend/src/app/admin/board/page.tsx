'use client';

import { useQuery } from '@tanstack/react-query';
import { KpiCard } from '@/components/ui/kpi-card';
import { adminApi } from '@/lib/api';
import { AdminPageHeader } from '../_components/AdminPageHeader';
import { AdminSectionCard } from '../_components/AdminSectionCard';
import { AdminTable } from '../_components/AdminTable';
import { PaymentBadge } from '../_components/StatusBadges';

function formatNumber(value: number) {
  return new Intl.NumberFormat('ko-KR').format(Math.round(value));
}

function formatWon(value: number) {
  return new Intl.NumberFormat('ko-KR').format(Math.round(value));
}

export default function AdminBoardPage() {
  const summaryQuery = useQuery({
    queryKey: ['admin', 'summary'],
    queryFn: () => adminApi.summary(),
  });

  const data = summaryQuery.data;

  return (
    <>
      <AdminPageHeader
        breadcrumb="보드"
        title="운영 대시보드"
        description="가입자, 구독, 결제, 비용, 이슈를 한 화면에서 확인합니다."
      />

      {summaryQuery.isLoading ? (
        <p role="status" className="text-cell text-fg-muted">관리 지표를 불러오는 중...</p>
      ) : null}

      <div className="grid gap-3 sm:grid-cols-2 xl:grid-cols-3">
        <KpiCard label="전체 가입자" value={formatNumber(data?.kpis.totalUsers ?? 0)} />
        <KpiCard label="활성 구독자" value={formatNumber(data?.kpis.activeSubscriptions ?? 0)} />
        <KpiCard label="MRR" value={`₩${formatNumber(data?.kpis.mrr ?? 0)}`} />
        <KpiCard label="오늘 생성된 Plan" value={formatNumber(data?.kpis.plansToday ?? 0)} />
        <KpiCard label="금월 AWS 비용" value={`$${(data?.kpis.monthlyAwsCost ?? 0).toFixed(2)}`} />
        <KpiCard label="Sentry unresolved" value={formatNumber(data?.kpis.unresolvedSentryCount ?? 0)} />
      </div>

      <div className="grid min-w-0 gap-5 2xl:grid-cols-[1.1fr_0.9fr]">
        <AdminSectionCard title="최근 결제 실패" description="실패한 최근 결제를 빠르게 확인합니다.">
          <AdminTable
            rows={(data?.recentFailures ?? []).slice(0, 5)}
            rowKey={(p) => p.id}
            empty="최근 결제 실패가 없습니다."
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
              { header: '금액', align: 'right', cell: (p) => `₩${formatWon(p.amount)}` },
              { header: '상태', cell: (p) => <PaymentBadge status={p.status} /> },
            ]}
          />
        </AdminSectionCard>

        <AdminSectionCard title="최근 가입자" description="신규 유입과 최근 접속 상태를 봅니다.">
          <AdminTable
            rows={(data?.recentUsers ?? []).slice(0, 5)}
            rowKey={(u) => u.id}
            empty="최근 가입자가 없습니다."
            columns={[
              { header: '이메일', cell: (u) => <span className="font-bold break-all">{u.email}</span> },
              { header: '역할', cell: (u) => <span className="whitespace-nowrap text-fg-muted">{u.role}</span> },
              { header: '가입일', align: 'right', cell: (u) => new Date(u.createdAt).toLocaleDateString('ko-KR') },
              {
                header: '최근 접속',
                align: 'right',
                cell: (u) => (u.lastLoginAt ? new Date(u.lastLoginAt).toLocaleDateString('ko-KR') : '-'),
              },
            ]}
          />
        </AdminSectionCard>
      </div>
    </>
  );
}
