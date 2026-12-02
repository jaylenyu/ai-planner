'use client';

import { useMemo, useState } from 'react';
import { useMutation, useQuery, useQueryClient } from '@tanstack/react-query';
import { useParams } from 'next/navigation';
import { Lock } from 'lucide-react';
import { Badge } from '@/components/ui/badge';
import { Button } from '@/components/ui/button';
import { Card } from '@/components/ui/card';
import { Tabs, TabsContent, TabsList, TabsTrigger } from '@/components/ui/tabs';
import { adminApi } from '@/lib/api';
import { useIsMobile } from '@/hooks/useIsMobile';
import { useAdminSession } from '../../_components/AdminSessionContext';
import { AdminPageHeader } from '../../_components/AdminPageHeader';
import { AdminTable } from '../../_components/AdminTable';
import { PaymentBadge, SubscriptionBadge } from '../../_components/StatusBadges';

type TabKey = 'profile' | 'subscription' | 'payments' | 'plans' | 'workspaces';

const tabs: { key: TabKey; label: string }[] = [
  { key: 'profile', label: '프로필' },
  { key: 'subscription', label: '구독' },
  { key: 'payments', label: '결제' },
  { key: 'plans', label: 'Plan' },
  { key: 'workspaces', label: '워크스페이스' },
];

const won = (value: number) => `₩${new Intl.NumberFormat('ko-KR').format(value)}`;

function Kv({ label, children }: { label: string; children: React.ReactNode }) {
  return (
    <div className="min-w-0 rounded-md border-(length:--bw) border-border bg-surface px-3 py-2.5">
      <p className="text-label text-fg-muted">{label}</p>
      <div className="mt-0.5 text-cell font-bold break-words">{children}</div>
    </div>
  );
}

export default function AdminUserDetailPage() {
  const params = useParams<{ id: string }>();
  const queryClient = useQueryClient();
  const isMobile = useIsMobile();
  const { adminReadOnly } = useAdminSession();
  const isReadOnlyAdmin = adminReadOnly;
  const [tab, setTab] = useState<TabKey>('profile');

  const userQuery = useQuery({
    queryKey: ['admin', 'users', params.id],
    queryFn: () => adminApi.user(params.id),
    enabled: !!params.id,
  });

  const roleMutation = useMutation({
    mutationFn: (role: 'USER' | 'ADMIN') => adminApi.updateRole(params.id, role),
    onSuccess: async () => {
      await queryClient.invalidateQueries({ queryKey: ['admin', 'users'] });
      await queryClient.invalidateQueries({ queryKey: ['admin', 'users', params.id] });
    },
  });

  const suspendMutation = useMutation({
    mutationFn: (suspended: boolean) => adminApi.suspendUser(params.id, suspended),
    onSuccess: async () => {
      await queryClient.invalidateQueries({ queryKey: ['admin', 'users'] });
      await queryClient.invalidateQueries({ queryKey: ['admin', 'users', params.id] });
    },
  });

  const user = userQuery.data;
  const provider = useMemo(() => {
    if (!user) return 'Local';
    if (user.googleId) return 'Google';
    if (user.kakaoId) return 'Kakao';
    if (user.naverId) return 'Naver';
    return 'Local';
  }, [user]);
  const mutationDisabledReason = isReadOnlyAdmin
    ? '읽기 전용 관리자 계정입니다.'
    : isMobile
      ? '데스크탑에서 실행해주세요'
      : undefined;
  const canMutate = !isReadOnlyAdmin && !isMobile;

  return (
    <>
      <AdminPageHeader
        breadcrumb="사용자 / 상세"
        title={user?.email ?? '사용자 상세'}
        description={
          isReadOnlyAdmin
            ? '조회 전용 계정으로 열람만 가능합니다.'
            : '프로필, 구독, 결제, 플랜, 워크스페이스 이력을 확인합니다.'
        }
      />

      <Card className="grid min-w-0 gap-4">
        <Tabs variant="underline" className="min-w-0" value={tab} onValueChange={(v) => setTab(v as TabKey)}>
          <TabsList aria-label="사용자 상세 탭">
            {tabs.map((item) => (
              <TabsTrigger key={item.key} value={item.key}>
                {item.label}
              </TabsTrigger>
            ))}
          </TabsList>

          {userQuery.isLoading ? (
            <p role="status" className="mt-4 text-cell text-fg-muted">불러오는 중...</p>
          ) : null}

          {user ? (
            <>
              <TabsContent value="profile" className="mt-4">
                <div className="grid gap-4 md:grid-cols-[1fr_0.8fr]">
                  <div className="grid gap-3">
                    <Kv label="이메일">{user.email}</Kv>
                    <Kv label="Provider">{provider}</Kv>
                    <Kv label="가입일">{new Date(user.createdAt).toLocaleString('ko-KR')}</Kv>
                    <Kv label="최근 접속">{user.lastLoginAt ? new Date(user.lastLoginAt).toLocaleString('ko-KR') : '-'}</Kv>
                  </div>
                  <div className="grid content-start gap-3">
                    <div className="rounded-md bg-surface-2 px-3 py-2.5">
                      <p className="text-label text-fg-muted">Role</p>
                      <p className="text-cell font-bold">{user.role}</p>
                      <p className="mt-1">
                        {user.isSuspended ? (
                          <Badge variant="bad" icon={Lock}>정지된 계정</Badge>
                        ) : (
                          <Badge variant="ok">활성 계정</Badge>
                        )}
                      </p>
                    </div>
                    <div className="flex flex-wrap gap-2">
                      <Button
                        type="button"
                        variant="ghost"
                        size="sm"
                        disabled={!canMutate || roleMutation.isPending}
                        title={mutationDisabledReason}
                        onClick={() => void roleMutation.mutateAsync(user.role === 'ADMIN' ? 'USER' : 'ADMIN')}
                      >
                        {user.role === 'ADMIN' ? 'USER로 변경' : 'ADMIN으로 변경'}
                      </Button>
                      <Button
                        type="button"
                        variant="ghost"
                        size="sm"
                        disabled={!canMutate || suspendMutation.isPending}
                        title={mutationDisabledReason}
                        onClick={() => void suspendMutation.mutateAsync(!user.isSuspended)}
                      >
                        {user.isSuspended ? '정지 해제' : '계정 정지'}
                      </Button>
                    </div>
                    {mutationDisabledReason ? (
                      <p className="flex items-center gap-1.5 text-label text-fg-muted">
                        <Lock aria-hidden="true" className="size-3.5 shrink-0" />
                        {mutationDisabledReason}
                      </p>
                    ) : null}
                  </div>
                </div>
              </TabsContent>

              <TabsContent value="subscription" className="mt-4">
                <div className="grid gap-4">
                  <Kv label="현재 구독">
                    {user.subscription ? <SubscriptionBadge status={user.subscription.status} /> : '없음'}
                  </Kv>
                  {user.subscription && (
                    <div className="grid gap-3 md:grid-cols-2">
                      <Kv label="planCode">{user.subscription.planCode}</Kv>
                      <Kv label="currentPeriodEnd">
                        {user.subscription.currentPeriodEnd
                          ? new Date(user.subscription.currentPeriodEnd).toLocaleString('ko-KR')
                          : '-'}
                      </Kv>
                    </div>
                  )}
                  {user.subscription?.payments.length ? (
                    <AdminTable
                      rows={user.subscription.payments}
                      rowKey={(p) => p.id}
                      columns={[
                        { header: '주문', cell: (p) => <span className="whitespace-nowrap">{p.orderId}</span> },
                        { header: '금액', align: 'right', cell: (p) => won(p.amount) },
                        { header: '상태', cell: (p) => <PaymentBadge status={p.status} /> },
                      ]}
                    />
                  ) : null}
                </div>
              </TabsContent>

              <TabsContent value="payments" className="mt-4">
                <AdminTable
                  rows={user.payments}
                  rowKey={(p) => p.id}
                  empty="결제 내역이 없습니다."
                  columns={[
                    { header: '주문', cell: (p) => <span className="whitespace-nowrap">{p.orderId}</span> },
                    { header: '수단', className: 'text-fg-muted', cell: (p) => p.method },
                    { header: '금액', align: 'right', cell: (p) => won(p.amount) },
                    { header: '상태', cell: (p) => <PaymentBadge status={p.status} /> },
                    {
                      header: '일시',
                      className: 'whitespace-nowrap text-fg-muted',
                      cell: (p) => new Date(p.createdAt).toLocaleString('ko-KR'),
                    },
                  ]}
                />
              </TabsContent>

              <TabsContent value="plans" className="mt-4">
                <AdminTable
                  rows={user.plans}
                  rowKey={(p) => p.id}
                  empty="플랜이 없습니다."
                  columns={[
                    { header: '요약', className: 'py-2 font-bold break-words', cell: (p) => p.summary ?? p.rawInput },
                    {
                      header: '구분',
                      className: 'whitespace-nowrap text-fg-muted',
                      cell: (p) => (p.workspace ? `${p.workspace.name} 공유 플랜` : '개인 플랜'),
                    },
                    {
                      header: '생성일',
                      className: 'whitespace-nowrap text-fg-muted',
                      cell: (p) => new Date(p.createdAt).toLocaleString('ko-KR'),
                    },
                  ]}
                />
              </TabsContent>

              <TabsContent value="workspaces" className="mt-4">
                <div className="grid gap-3">
                  {user.workspaceMembership ? (
                    <Kv label={user.workspaceMembership.workspace.name}>
                      <span className="font-normal text-fg-muted">
                        역할: {user.workspaceMembership.role} · 소유자: {user.workspaceMembership.workspace.owner.email}
                      </span>
                    </Kv>
                  ) : (
                    <p className="text-cell text-fg-muted">현재 소속 워크스페이스가 없습니다.</p>
                  )}
                  {user.ownedWorkspaces.map((workspace) => (
                    <Kv key={workspace.id} label={workspace.name}>
                      <span className="font-normal text-fg-muted">
                        멤버 {workspace.members.length}명 · 플랜 {workspace.plans.length}개
                      </span>
                    </Kv>
                  ))}
                </div>
              </TabsContent>
            </>
          ) : null}
        </Tabs>
      </Card>
    </>
  );
}
