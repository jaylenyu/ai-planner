'use client';

import { useMutation, useQuery, useQueryClient } from '@tanstack/react-query';
import {
  Bar,
  BarChart,
  Cell,
  LabelList,
  Tooltip,
  XAxis,
  YAxis,
  ResponsiveContainer,
} from 'recharts';
import { RefreshCw } from 'lucide-react';
import { Alert } from '@/components/ui/alert';
import { Button } from '@/components/ui/button';
import { adminApi } from '@/lib/api';
import { AdminPageHeader } from '../../_components/AdminPageHeader';
import { AdminSectionCard } from '../../_components/AdminSectionCard';
import { AdminLoading } from '../../_components/AdminLoading';
import { ChartTooltipBox, chartTick } from '../../_components/ChartTooltip';

// 서비스 순서대로 --chart-1..6 을 돌려 쓴다. 막대마다 서비스명(축)과 금액(직접 라벨)이 있어 색에만 의존하지 않는다.
const CHART_COLORS = [1, 2, 3, 4, 5, 6].map((n) => `var(--chart-${n})`);

function CostTooltip({
  active,
  payload,
}: {
  active?: boolean;
  payload?: Array<{ name: string; value: number; payload: { name: string } }>;
}) {
  if (!active || !payload?.length) return null;
  const { value, payload: item } = payload[0];
  return <ChartTooltipBox title={item.name} lines={[`$${value.toFixed(2)}`]} />;
}

function shortName(name: string) {
  return name.length > 20 ? `${name.slice(0, 19)}…` : name;
}

export default function AdminCostPage() {
  const queryClient = useQueryClient();
  const query = useQuery({
    queryKey: ['admin', 'cost'],
    queryFn: () => adminApi.cost(),
  });
  const refreshMutation = useMutation({
    mutationFn: () => adminApi.cost(true),
    onSuccess: async (data) => {
      queryClient.setQueryData(['admin', 'cost'], data);
    },
  });

  const chartData = Object.entries(query.data?.byService ?? {})
    .filter(([, v]) => v > 0)
    .sort(([, a], [, b]) => b - a)
    .map(([name, value], i) => ({
      name,
      value,
      fill: CHART_COLORS[i % CHART_COLORS.length],
    }));

  const barHeight = 36;
  const chartHeight = Math.max(180, chartData.length * barHeight + 24);

  return (
    <>
      <AdminPageHeader
        breadcrumb="운영 모니터링 / 비용"
        title="AWS 비용"
        description="Cost Explorer가 붙기 전에는 API 사용량 기반의 비용 추정을 보여줍니다."
      />

      <AdminSectionCard
        title="월 누적 비용"
        description="Cost Explorer 설정 전에는 API 사용량 기반 추정치를 보여줍니다."
        action={
          <Button
            type="button"
            variant="primary"
            size="sm"
            disabled={refreshMutation.isPending}
            onClick={() => refreshMutation.mutate()}
          >
            <RefreshCw aria-hidden="true" className="size-4" />
            지금 새로고침
          </Button>
        }
      >
        {query.isLoading ? (
          <AdminLoading label="비용 데이터 불러오는 중..." />
        ) : (
          <>
            {query.data?.source === 'fallback' ? (
              <Alert variant="warn">
                {query.data.error ?? 'Cost Explorer 대신 API 사용량 기반 추정치를 보여줍니다.'}
              </Alert>
            ) : null}
            <div>
              <p className="text-cell text-fg-muted">월 누적</p>
              <p className="tnum text-[2rem] leading-tight font-(weight:--fw-heading)">
                ${(query.data?.monthly ?? 0).toFixed(2)}
              </p>
            </div>
          </>
        )}
      </AdminSectionCard>

      <AdminSectionCard title="서비스별 분해" description="비용 비중이 높은 영역을 빠르게 확인합니다.">
        {query.isLoading ? (
          <AdminLoading />
        ) : chartData.length === 0 ? (
          <p className="text-cell text-fg-muted">표시할 비용 데이터가 없습니다.</p>
        ) : (
          <ResponsiveContainer width="100%" height={chartHeight}>
            <BarChart layout="vertical" data={chartData} margin={{ top: 0, right: 56, left: 8, bottom: 0 }}>
              <XAxis
                type="number"
                tickFormatter={(v: number) => `$${v.toFixed(2)}`}
                tick={chartTick}
                axisLine={false}
                tickLine={false}
              />
              <YAxis
                type="category"
                dataKey="name"
                tick={chartTick}
                tickFormatter={shortName}
                axisLine={false}
                tickLine={false}
                width={150}
              />
              <Tooltip content={<CostTooltip />} cursor={{ fill: 'var(--surface-2)' }} />
              <Bar dataKey="value" radius={[0, 4, 4, 0]} barSize={20}>
                {chartData.map((entry) => (
                  <Cell key={entry.name} fill={entry.fill} />
                ))}
                <LabelList
                  dataKey="value"
                  position="right"
                  formatter={(v: unknown) => `$${Number(v).toFixed(2)}`}
                  style={{ fontSize: 12, fill: 'var(--fg)', fontVariantNumeric: 'tabular-nums' }}
                />
              </Bar>
            </BarChart>
          </ResponsiveContainer>
        )}
      </AdminSectionCard>
    </>
  );
}
