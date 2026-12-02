'use client';

import { Suspense, useSyncExternalStore } from 'react';
import Link from 'next/link';
import { Bell, Calendar, SlidersHorizontal, Users } from 'lucide-react';
import { Badge } from '@/components/ui/badge';
import { Button } from '@/components/ui/button';
import { Card, CardTitle } from '@/components/ui/card';
import { Skeleton } from '@/components/ui/skeleton';
import { useMe } from '@/hooks/useMe';
import { useSubscriptionStatus } from '@/hooks/useSubscriptionStatus';
import { useWorkspace } from '@/hooks/useWorkspace';
import { useNotifications } from '@/hooks/useNotifications';
import { usePlanList } from '@/hooks/usePlanList';
import { CancelSubscriptionDialogs, useSubscriptionActions } from '@/components/subscription/CancelSubscription';
import { formatDate, planName, subscriptionView } from '@/components/subscription/labels';
import { notificationIcon, notificationLabel, notificationSummary } from '@/components/notification/meta';

function SkeletonCard({ rows = 3 }: { rows?: number }) {
  return (
    <Card aria-busy="true" className="grid gap-3">
      <span className="sr-only">불러오는 중</span>
      <Skeleton className="h-4 w-1/3" />
      {Array.from({ length: rows }).map((_, i) => (
        <Skeleton key={i} className="h-3" />
      ))}
    </Card>
  );
}

function CardHeading({ icon: Icon, children }: { icon?: React.ComponentType<{ className?: string; 'aria-hidden'?: boolean | 'true' }>; children: React.ReactNode }) {
  return (
    <CardTitle className="flex items-center gap-2">
      {Icon ? <Icon aria-hidden="true" className="size-4.5 text-brand-700" /> : null}
      {children}
    </CardTitle>
  );
}

const noopSubscribe = () => () => {};

function MypageContent() {
  // 하이드레이션 중에는 false, 끝난 뒤 true. 알림 같은 공유 쿼리 캐시가 하이드레이션 전에 채워지면
  // 클라이언트 첫 렌더가 서버 HTML(스켈레톤)과 달라지므로, 첫 렌더는 항상 스켈레톤으로 맞춘다.
  const hydrated = useSyncExternalStore(noopSubscribe, () => true, () => false);
  const { data: me, isLoading: meQueryLoading } = useMe();
  const { status: subStatus, loading: subQueryLoading, refetch } = useSubscriptionStatus();
  const { workspace, loading: wsQueryLoading } = useWorkspace();
  const { items: notifications, loading: notiQueryLoading } = useNotifications();
  const { plans, loading: plansQueryLoading } = usePlanList('personal');
  const meLoading = meQueryLoading || !hydrated;
  const subLoading = subQueryLoading || !hydrated;
  const wsLoading = wsQueryLoading || !hydrated;
  const notiLoading = notiQueryLoading || !hydrated;
  const plansLoading = plansQueryLoading || !hydrated;
  const actions = useSubscriptionActions(subStatus, refetch);

  const recentPlans = plans?.slice(0, 3) ?? [];
  const view = subscriptionView(subStatus);

  return (
    <div data-density="compact" className="bg-bg">
      <main id="main" className="mx-auto max-w-3xl px-4 py-6 sm:px-6 sm:py-8">
        <h1 className="mb-6 text-h2 font-extrabold">마이페이지</h1>

        <div className="grid gap-4 sm:grid-cols-2">
          {/* 계정 요약 */}
          {meLoading ? (
            <SkeletonCard />
          ) : (
            <Card className="grid content-start gap-4">
              <div className="flex items-start justify-between gap-3">
                <div className="min-w-0">
                  <CardHeading>계정</CardHeading>
                  <p className="mt-2 text-body font-bold break-all">{me?.nickname ?? '-'}</p>
                  <p className="text-body break-all text-fg-muted">{me?.email ?? '이메일 미등록'}</p>
                </div>
                <Button asChild variant="ghost" size="sm" className="shrink-0">
                  <Link href="/settings">
                    <SlidersHorizontal aria-hidden="true" className="size-4" />
                    설정
                  </Link>
                </Button>
              </div>
              <div className="grid gap-1 text-body text-fg-muted">
                <p>가입일 {me?.createdAt ? formatDate(me.createdAt) : '-'}</p>
                <p>마지막 로그인 {me?.lastLoginAt ? formatDate(me.lastLoginAt) : '정보 없음'}</p>
              </div>
            </Card>
          )}

          {/* 구독 카드 */}
          {subLoading ? (
            <SkeletonCard />
          ) : (
            <Card className="grid content-start gap-4">
              <div>
                <CardHeading>구독</CardHeading>
                <p className="mt-2 text-body font-bold">{planName(subStatus)}</p>
              </div>
              <div className="grid gap-1.5 text-body text-fg-muted">
                <p className="flex flex-wrap items-center gap-2">
                  <span>상태</span>
                  {view === 'cancelled' ? (
                    <Badge variant="warn">취소됨 (기간 만료 전)</Badge>
                  ) : view === 'grace' ? (
                    <Badge variant="warn">유예 기간</Badge>
                  ) : view === 'active' ? (
                    <Badge variant="ok">활성</Badge>
                  ) : (
                    <Badge variant="neutral">비활성</Badge>
                  )}
                </p>
                {subStatus?.subscription.currentPeriodEnd && (
                  <p>
                    {view === 'cancelled' ? '이용 가능 기간' : '다음 결제일'}{' '}
                    <span className="tnum">{formatDate(subStatus.subscription.currentPeriodEnd)}</span>
                  </p>
                )}
              </div>
              {view === 'cancelled' ? (
                <Button
                  type="button"
                  size="sm"
                  className="justify-self-start"
                  loading={actions.resubscribeLoading}
                  onClick={() => void actions.handleResubscribe()}
                >
                  다시 구독하기
                </Button>
              ) : view !== 'none' ? (
                <Button
                  type="button"
                  variant="ghost"
                  size="sm"
                  className="justify-self-start"
                  onClick={() => actions.setCancelOpen(true)}
                >
                  구독 취소
                </Button>
              ) : (
                <Button asChild size="sm" className="justify-self-start">
                  <Link href="/subscribe">구독 관리</Link>
                </Button>
              )}
            </Card>
          )}

          {/* 커플 플랜 카드 */}
          {wsLoading ? (
            <SkeletonCard />
          ) : (
            <Card className="grid content-start gap-4">
              <CardHeading icon={Users}>커플 플랜</CardHeading>
              {workspace ? (
                <div className="grid gap-1 text-body">
                  <p className="font-bold">{workspace.name}</p>
                  <p className="text-fg-muted">멤버 {workspace.members.length}명</p>
                  {workspace.members
                    .filter((m) => m.role !== 'owner')
                    .slice(0, 1)
                    .map((m) => (
                      <p key={m.id} className="text-fg-muted">
                        파트너: {m.user.nickname}
                      </p>
                    ))}
                </div>
              ) : (
                <p className="text-body text-fg-muted">파트너 없음</p>
              )}
              <Button asChild variant="ghost" size="sm" className="justify-self-start">
                <Link href="/workspace/settings">공유설정</Link>
              </Button>
            </Card>
          )}

          {/* 알림 카드 */}
          {notiLoading ? (
            <SkeletonCard />
          ) : (
            <Card className="grid content-start gap-3">
              <CardHeading icon={Bell}>알림</CardHeading>
              {notifications.length === 0 ? (
                <p className="text-body text-fg-muted">읽지 않은 알림이 없습니다.</p>
              ) : (
                <div className="grid gap-2">
                  <p className="text-body font-bold">읽지 않은 알림 {notifications.length}개</p>
                  <ul className="divide-y divide-border">
                    {notifications.slice(0, 3).map((n) => {
                      const Icon = notificationIcon(n.type);
                      return (
                        <li key={n.id} className="flex min-w-0 items-center gap-2 py-2 text-body">
                          <Icon aria-hidden="true" className="size-4 shrink-0 text-brand-700" />
                          <span className="shrink-0 font-bold">{notificationLabel(n.type)}</span>
                          <span className="truncate text-fg-muted">{notificationSummary(n.payload)}</span>
                        </li>
                      );
                    })}
                  </ul>
                </div>
              )}
            </Card>
          )}

          {/* 최근 일정 */}
          <Card className="grid content-start gap-3 sm:col-span-2">
            <div className="flex items-center justify-between gap-3">
              <CardHeading icon={Calendar}>최근 일정</CardHeading>
              <Link
                href="/library"
                className="inline-flex min-h-11 items-center text-caption font-bold text-brand-700 underline underline-offset-2 hover:text-brand-600"
              >
                보관함 전체 보기
              </Link>
            </div>
            {plansLoading ? (
              <div aria-busy="true" className="grid gap-2">
                <span className="sr-only">불러오는 중</span>
                {[1, 2, 3].map((i) => (
                  <Skeleton key={i} className="h-12" />
                ))}
              </div>
            ) : recentPlans.length === 0 ? (
              <p className="text-body text-fg-muted">저장된 일정이 없습니다.</p>
            ) : (
              <ul className="divide-y divide-border overflow-hidden rounded-md border-(length:--bw) border-border">
                {recentPlans.map((plan) => (
                  <li key={plan.id}>
                    <Link
                      href={`/library/plans/${plan.id}`}
                      className="block min-h-11 bg-surface px-4 py-3 text-body no-underline transition-colors hover:bg-surface-2"
                    >
                      <p className="truncate font-bold">{plan.summary ?? plan.rawInput}</p>
                      <p className="tnum mt-0.5 text-caption text-fg-muted">{formatDate(plan.createdAt)}</p>
                    </Link>
                  </li>
                ))}
              </ul>
            )}
          </Card>
        </div>
      </main>

      <CancelSubscriptionDialogs actions={actions} />
    </div>
  );
}

export default function MypagePage() {
  return (
    <Suspense fallback={null}>
      <MypageContent />
    </Suspense>
  );
}
