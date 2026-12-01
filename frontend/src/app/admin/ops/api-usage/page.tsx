'use client';

import { useQuery } from '@tanstack/react-query';
import Link from 'next/link';
import { adminApi } from '@/lib/api';
import { AdminPageHeader } from '../../_components/AdminPageHeader';
import { AdminSectionCard } from '../../_components/AdminSectionCard';
import { AdminLoading } from '../../_components/AdminLoading';
import { AdminTable } from '../../_components/AdminTable';

export default function AdminApiUsagePage() {
  const query = useQuery({
    queryKey: ['admin', 'api-usage'],
    queryFn: () => adminApi.apiUsage(),
  });

  const or = query.data?.openrouter;

  return (
    <>
      <AdminPageHeader
        breadcrumb="운영 모니터링 / API 사용량"
        title="API 사용량 & 비용"
        description="일별 사용량과 비용, 그리고 상위 사용자 목록을 보여줍니다."
      />

      <AdminSectionCard
        title="OpenRouter 실제 지출"
        description="OPENROUTER_API_KEY 기준 누적 크레딧 사용액입니다."
      >
        {query.isLoading ? (
          <AdminLoading />
        ) : !or ? (
          <p className="text-cell text-fg-muted">로딩 중...</p>
        ) : !or.configured ? (
          <p className="text-cell text-fg-muted">OPENROUTER_API_KEY가 설정되지 않았습니다.</p>
        ) : or.usage === null ? (
          <p className="text-cell font-bold text-danger">오류: {or.error}</p>
        ) : (
          <p className="tnum text-[1.75rem] leading-tight font-(weight:--fw-heading)">
            ${or.usage.toFixed(4)}
            <span className="ml-2 text-cell font-normal text-fg-muted">USD (누적)</span>
          </p>
        )}
      </AdminSectionCard>

      <AdminSectionCard
        title="Top 10 사용자"
        description="요청 수와 비용 기준 상위 사용자를 빠르게 찾습니다."
      >
        {query.isLoading ? (
          <AdminLoading />
        ) : (
          <AdminTable
            rows={query.data?.topUsers ?? []}
            rowKey={(item) => item.userId}
            empty="표시할 사용자가 없습니다."
            columns={[
              {
                header: '사용자',
                cell: (item) => (
                  <Link href={`/admin/users/${item.userId}`} className="font-bold break-all text-brand-700 hover:underline">
                    {item.userId}
                  </Link>
                ),
              },
              { header: '요청', align: 'right', cell: (item) => `${item._count._all}회` },
              { header: '비용', align: 'right', cell: (item) => `$${(item._sum.cost ?? 0).toFixed(3)}` },
            ]}
          />
        )}
      </AdminSectionCard>

      <AdminSectionCard title="일별 집계" description="최근 일자별 요청 수와 비용을 요약합니다.">
        {query.isLoading ? (
          <AdminLoading />
        ) : (
          <AdminTable
            rows={Object.entries(query.data?.totalsByDay ?? {}).slice(-9)}
            rowKey={([date]) => date}
            empty="표시할 집계가 없습니다."
            columns={[
              { header: '일자', cell: ([date]) => date },
              { header: '요청', align: 'right', cell: ([, v]) => `${v.count} requests` },
              { header: '비용', align: 'right', cell: ([, v]) => `$${v.cost.toFixed(3)}` },
            ]}
          />
        )}
      </AdminSectionCard>
    </>
  );
}
