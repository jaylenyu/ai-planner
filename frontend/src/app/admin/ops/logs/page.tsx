'use client';

import { useState } from 'react';
import { useQuery } from '@tanstack/react-query';
import { RefreshCw } from 'lucide-react';
import { Alert } from '@/components/ui/alert';
import { Badge } from '@/components/ui/badge';
import { Button } from '@/components/ui/button';
import { Input, Select } from '@/components/ui/field';
import { adminApi } from '@/lib/api';
import { AdminPageHeader } from '../../_components/AdminPageHeader';
import { AdminSectionCard } from '../../_components/AdminSectionCard';
import { AdminLoading } from '../../_components/AdminLoading';
import { AdminTable } from '../../_components/AdminTable';

function LevelBadge({ level }: { level: string }) {
  const l = level.toLowerCase();
  if (l === 'error' || l === 'fatal') return <Badge variant="bad">{level}</Badge>;
  if (l === 'warn' || l === 'warning') return <Badge variant="warn">{level}</Badge>;
  return <Badge variant="neutral">{level}</Badge>;
}

export default function AdminLogsPage() {
  const [container, setContainer] = useState<'backend' | 'frontend'>('backend');
  const [search, setSearch] = useState('');
  const query = useQuery({
    queryKey: ['admin', 'logs', container, search],
    queryFn: () => adminApi.logs(container, search || undefined),
  });

  return (
    <>
      <AdminPageHeader
        breadcrumb="운영 모니터링 / 로그"
        title="실시간 로그"
        description="CloudWatch 연동 전에는 DB 기반 액세스 로그를 tail 형태로 보여줍니다."
      />

      <AdminSectionCard
        title="실시간 로그"
        description="컨테이너와 검색어 기준으로 최근 로그를 조회합니다."
        action={
          <Button type="button" variant="ghost" size="sm" onClick={() => void query.refetch()}>
            <RefreshCw aria-hidden="true" className="size-4" />
            새로고침
          </Button>
        }
      >
        {query.isLoading ? <AdminLoading label="로그 불러오는 중..." /> : null}
        {!query.isLoading && query.data?.source === 'fallback' ? (
          <Alert variant="warn">
            {query.data.error ?? 'CloudWatch 로그가 설정되지 않아 DB 기반 액세스 로그를 보여줍니다.'}
          </Alert>
        ) : null}
        <div className="grid gap-3 md:grid-cols-[160px_1fr]">
          <Select
            value={container}
            onChange={(e) => setContainer(e.target.value as 'backend' | 'frontend')}
            aria-label="컨테이너"
          >
            <option value="backend">backend</option>
            <option value="frontend">frontend</option>
          </Select>
          <Input
            value={search}
            onChange={(e) => setSearch(e.target.value)}
            placeholder="검색어"
            aria-label="검색어"
          />
        </div>
        {query.data ? (
          <AdminTable
            rows={query.data.lines}
            rowKey={(line, idx) => `${line.timestamp}-${idx}`}
            empty="표시할 로그가 없습니다."
            columns={[
              {
                header: '시각',
                className: 'whitespace-nowrap text-fg-muted',
                cell: (line) => new Date(line.timestamp).toLocaleString('ko-KR'),
              },
              { header: '레벨', cell: (line) => <LevelBadge level={line.level} /> },
              { header: '메시지', className: 'py-2 break-words', cell: (line) => line.message },
            ]}
          />
        ) : null}
      </AdminSectionCard>
    </>
  );
}
