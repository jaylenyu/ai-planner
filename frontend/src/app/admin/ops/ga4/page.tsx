'use client';

import { useQuery } from '@tanstack/react-query';
import {
  Bar,
  BarChart,
  CartesianGrid,
  Line,
  LineChart,
  ResponsiveContainer,
  Tooltip,
  XAxis,
  YAxis,
} from 'recharts';
import { Alert } from '@/components/ui/alert';
import { adminApi } from '@/lib/api';
import { AdminPageHeader } from '../../_components/AdminPageHeader';
import { AdminSectionCard } from '../../_components/AdminSectionCard';
import { AdminLoading } from '../../_components/AdminLoading';
import { AdminTable } from '../../_components/AdminTable';
import { ChartTooltipBox, chartTick } from '../../_components/ChartTooltip';

function formatNumber(value: number) {
  return new Intl.NumberFormat('ko-KR').format(Math.round(value));
}

function ChartTooltip({
  active,
  payload,
  label,
}: {
  active?: boolean;
  payload?: Array<{ name: string; value: number }>;
  label?: string;
}) {
  if (!active || !payload?.length) return null;
  return (
    <ChartTooltipBox title={label} lines={payload.map((item) => `${item.name}: ${formatNumber(item.value)}`)} />
  );
}

export default function AdminGa4Page() {
  const query = useQuery({
    queryKey: ['admin', 'ga4'],
    queryFn: () => adminApi.ga4(),
  });

  const data = query.data;
  const hasTrend = (data?.trend.length ?? 0) > 0;
  const hasAcquisition = (data?.acquisition.length ?? 0) > 0;
  const hasTopPages = (data?.topPages.length ?? 0) > 0;

  return (
    <>
      <AdminPageHeader
        breadcrumb="운영 모니터링 / GA4"
        title="GA4 Analytics"
        description="마케팅 유입, 활성 사용자, 인기 페이지를 GA4 Data API에서 조회합니다."
      />

      {query.isLoading ? <AdminLoading label="GA4 데이터 불러오는 중..." /> : null}

      {!query.isLoading && !data?.available ? (
        <Alert variant="warn">{data?.error ?? 'GA4 데이터를 불러오지 못했습니다.'}</Alert>
      ) : null}

      {!query.isLoading ? (
        <>
          <AdminSectionCard title="30일 DAU 트렌드" description="일자별 활성 사용자 추이를 확인합니다.">
            {hasTrend ? (
              <ResponsiveContainer width="100%" height={280}>
                <LineChart data={data?.trend ?? []} margin={{ top: 8, right: 16, left: 0, bottom: 0 }}>
                  <CartesianGrid stroke="var(--chart-grid)" strokeDasharray="3 3" />
                  <XAxis dataKey="date" tick={chartTick} axisLine={false} tickLine={false} />
                  <YAxis tick={chartTick} axisLine={false} tickLine={false} width={44} />
                  <Tooltip content={<ChartTooltip />} />
                  <Line
                    type="monotone"
                    dataKey="activeUsers"
                    name="활성유저"
                    stroke="var(--chart-1)"
                    strokeWidth={2}
                    dot={{ r: 2.5, fill: 'var(--chart-1)', stroke: 'var(--chart-1)' }}
                    activeDot={{ r: 4 }}
                  />
                </LineChart>
              </ResponsiveContainer>
            ) : (
              <p className="text-cell text-fg-muted">표시할 DAU 데이터가 없습니다.</p>
            )}
          </AdminSectionCard>

          <AdminSectionCard title="채널별 유입" description="최근 30일 세션을 유입 채널별로 비교합니다.">
            {hasAcquisition ? (
              <ResponsiveContainer width="100%" height={280}>
                <BarChart data={data?.acquisition ?? []} margin={{ top: 8, right: 16, left: 0, bottom: 0 }}>
                  <CartesianGrid stroke="var(--chart-grid)" strokeDasharray="3 3" />
                  <XAxis dataKey="channel" tick={chartTick} axisLine={false} tickLine={false} />
                  <YAxis tick={chartTick} axisLine={false} tickLine={false} width={44} />
                  <Tooltip content={<ChartTooltip />} cursor={{ fill: 'var(--surface-2)' }} />
                  <Bar dataKey="sessions" name="세션" fill="var(--chart-2)" radius={[4, 4, 0, 0]} />
                </BarChart>
              </ResponsiveContainer>
            ) : (
              <p className="text-cell text-fg-muted">표시할 유입 데이터가 없습니다.</p>
            )}
          </AdminSectionCard>

          <AdminSectionCard title="인기 페이지 TOP 10" description="최근 30일 페이지뷰가 많은 경로입니다.">
            {hasTopPages ? (
              <AdminTable
                rows={data?.topPages ?? []}
                rowKey={(page) => page.path}
                columns={[
                  { header: '페이지', className: 'max-w-[520px] truncate font-mono', cell: (page) => page.path },
                  { header: '조회수', align: 'right', cell: (page) => formatNumber(page.views) },
                ]}
              />
            ) : (
              <p className="text-cell text-fg-muted">표시할 페이지 데이터가 없습니다.</p>
            )}
          </AdminSectionCard>
        </>
      ) : null}
    </>
  );
}
