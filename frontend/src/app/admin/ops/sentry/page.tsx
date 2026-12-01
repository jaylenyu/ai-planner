'use client';

import { useQuery } from '@tanstack/react-query';
import Link from 'next/link';
import { Check, Minus } from 'lucide-react';
import { Alert } from '@/components/ui/alert';
import { Badge } from '@/components/ui/badge';
import { adminApi } from '@/lib/api';
import { AdminPageHeader } from '../../_components/AdminPageHeader';
import { AdminSectionCard } from '../../_components/AdminSectionCard';
import { AdminLoading } from '../../_components/AdminLoading';
import { AdminTable } from '../../_components/AdminTable';

export default function AdminSentryPage() {
  const query = useQuery({
    queryKey: ['admin', 'sentry'],
    queryFn: () => adminApi.sentry(),
  });

  return (
    <>
      <AdminPageHeader
        breadcrumb="운영 모니터링 / Sentry"
        title="최근 unresolved 이슈"
        description="외부 연동이 없으면 빈 상태로 유지되고, 설정되면 최근 이슈만 읽어옵니다."
      />

      <AdminSectionCard
        title="최근 unresolved 이슈"
        description="설정이 있으면 Sentry 최근 이슈를 읽고, 없으면 빈 상태를 유지합니다."
      >
        {query.isLoading ? (
          <AdminLoading label="Sentry 이슈 불러오는 중..." />
        ) : (
          <>
            <div className="flex items-center gap-2 text-cell">
              {query.data?.available ? (
                <Badge variant="ok" icon={Check}>Sentry 연결됨</Badge>
              ) : (
                <Badge variant="neutral" icon={Minus}>Sentry가 아직 설정되지 않았습니다.</Badge>
              )}
            </div>
            {!query.data?.available && query.data?.error ? (
              <Alert variant="warn">{query.data.error}</Alert>
            ) : null}
            <AdminTable
              rows={query.data?.issues ?? []}
              rowKey={(issue) => issue.id}
              empty="표시할 이슈가 없습니다."
              columns={[
                { header: '이슈', className: 'py-2 font-bold break-words', cell: (i) => i.title },
                { header: '건수', align: 'right', cell: (i) => `${i.count} hits` },
                {
                  header: '처음',
                  className: 'whitespace-nowrap text-fg-muted',
                  cell: (i) => new Date(i.firstSeen).toLocaleString('ko-KR'),
                },
                {
                  header: '마지막',
                  className: 'whitespace-nowrap text-fg-muted',
                  cell: (i) => new Date(i.lastSeen).toLocaleString('ko-KR'),
                },
                {
                  header: '링크',
                  cell: (i) => (
                    <Link href={i.permalink} className="font-bold whitespace-nowrap text-brand-700 hover:underline">
                      원본 링크
                    </Link>
                  ),
                },
              ]}
            />
          </>
        )}
      </AdminSectionCard>
    </>
  );
}
