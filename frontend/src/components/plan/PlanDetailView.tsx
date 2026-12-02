'use client';

import { useMemo, useState } from 'react';
import { useQuery, useQueryClient } from '@tanstack/react-query';
import dynamic from 'next/dynamic';
import Link from 'next/link';
import { useRouter } from 'next/navigation';
import { ArrowLeft, Pencil, Settings, Trash2, MapPin } from 'lucide-react';
import { Alert } from '@/components/ui/alert';
import { Badge } from '@/components/ui/badge';
import { Button } from '@/components/ui/button';
import { Card } from '@/components/ui/card';
import { Field, Input, Select } from '@/components/ui/field';
import { Skeleton } from '@/components/ui/skeleton';
import { Spinner } from '@/components/ui/spinner';
import { PLAN_ITEM_TYPES, TYPE_META } from '@/components/ui/type-icon';
import { PlaceMapDialog } from '@/components/plan/PlaceMapDialog';
import { EditItemDialog } from '@/components/plan/EditItemDialog';
import { PlanMemoThread } from '@/components/plan/PlanMemoThread';
import { ScheduleList } from '@/components/plan/ScheduleList';
import { NotificationBell } from '@/components/notification/NotificationBell';
import { useCategories } from '@/hooks/useCategories';
import { planApi } from '@/lib/api';
import { getAuthUser } from '@/lib/auth';
import { queryKeys } from '@/lib/query';
import type { PlanItem, PlanSummary } from '@/lib/types';

const MapView = dynamic(() => import('@/components/plan/MapView').then((m) => m.MapView), {
  ssr: false,
  loading: () => (
    <div className="grid h-42 place-items-center rounded-lg bg-surface-2 text-fg-muted lg:h-80">
      <Spinner className="size-6" label="지도를 불러오는 중" />
    </div>
  ),
});

const EMPTY_NEW_ITEM = {
  name: '',
  type: 'activity',
  time: '',
  address: '',
  lat: 37.5665,
  lng: 126.978,
};

interface PlanDetailViewProps {
  planId: string;
  source: 'library' | 'workspace';
}

export function PlanDetailView({ planId, source }: PlanDetailViewProps) {
  const router = useRouter();
  const queryClient = useQueryClient();
  const { categories } = useCategories();
  const [selectedPlace, setSelectedPlace] = useState<PlanItem | null>(null);
  const [editingItem, setEditingItem] = useState<PlanItem | null>(null);
  const [selectedOrder, setSelectedOrder] = useState<number | null>(null);
  const [newItem, setNewItem] = useState(EMPTY_NEW_ITEM);
  const currentUserId = getAuthUser()?.userId ?? null;

  const planQuery = useQuery<PlanSummary>({
    queryKey: queryKeys.plan(planId),
    queryFn: () => planApi.get(planId),
    enabled: !!planId,
    staleTime: 10 * 1000,
  });
  const plan = planQuery.data ?? null;
  const loading = planQuery.isLoading;
  const error = planQuery.error instanceof Error ? planQuery.error.message : null;
  const isWorkspaceSource = source === 'workspace';
  const showCategory = source === 'library' && !plan?.workspace;
  const showMemos = isWorkspaceSource && !!plan?.workspace;
  const routeMismatch =
    !!plan &&
    ((isWorkspaceSource && !plan.workspace) ||
      (!isWorkspaceSource && !!plan.workspace));
  const fallbackHref = isWorkspaceSource ? '/workspace' : '/library';
  const backLabel = isWorkspaceSource ? '커플 플랜으로 돌아가기' : '보관함으로 돌아가기';

  // 상세 응답(PlanSummary)에는 경로선(polyline)이 없다. 장소 순서대로 좌표를 직선으로 잇는다.
  const route = useMemo<[number, number][]>(
    () => (plan?.items ?? []).map((item) => [item.lat, item.lng]),
    [plan?.items],
  );

  const syncPlan = (next: PlanSummary) => {
    queryClient.setQueryData(queryKeys.plan(next.id), next);
    void queryClient.invalidateQueries({ queryKey: ['plans'] });
  };

  const handleBack = () => {
    const referrer = document.referrer;
    const isInternalReferrer =
      !!referrer && referrer.startsWith(window.location.origin);

    if (isInternalReferrer) {
      router.back();
      return;
    }

    router.push(fallbackHref, { scroll: true });
  };

  return (
    <div className="bg-bg">
      <header className="sticky top-0 z-40 border-b-(length:--bw) border-border bg-surface/90 backdrop-blur">
        <div className="mx-auto flex max-w-6xl flex-wrap items-center justify-between gap-x-2 gap-y-1 px-4 py-2 sm:px-6">
          <Button type="button" variant="ghost" size="sm" onClick={handleBack}>
            <ArrowLeft aria-hidden="true" className="size-4" />
            {backLabel}
          </Button>
          <div className="flex items-center gap-2">
            <NotificationBell />
            <Button asChild variant="ghost" size="sm" className="shrink-0">
              <Link href={isWorkspaceSource ? '/workspace/settings' : '/workspace'}>
                {isWorkspaceSource ? (
                  <>
                    <Settings aria-hidden="true" className="size-4" />
                    공유설정
                  </>
                ) : (
                  '커플 플랜'
                )}
              </Link>
            </Button>
          </div>
        </div>
      </header>

      <main id="main" className="mx-auto max-w-6xl px-4 py-6 sm:px-6 sm:py-8">
        {loading && (
          <div aria-busy="true" className="grid gap-5 lg:grid-cols-2">
            <span className="sr-only" role="status">
              플랜을 불러오는 중
            </span>
            <Skeleton className="h-8 w-2/3 lg:col-span-2" />
            <Skeleton className="h-64 rounded-lg" />
            <div className="grid gap-3">
              {[1, 2, 3].map((i) => (
                <Skeleton key={i} className="h-24 rounded-md" />
              ))}
            </div>
          </div>
        )}
        {error && <Alert variant="bad">{error}</Alert>}
        {routeMismatch && (
          <Card className="mx-auto grid max-w-xl justify-items-center gap-2 text-center">
            <p className="text-[1.0625rem] font-extrabold">
              {isWorkspaceSource
                ? '개인 일정은 보관함에서 확인할 수 있습니다.'
                : '공유 일정은 커플 플랜에서 확인할 수 있습니다.'}
            </p>
            <p className="text-body text-fg-muted">
              일정의 보관 위치에 맞는 화면으로 이동해주세요.
            </p>
            <Button asChild size="sm" className="mt-3">
              <Link
                href={
                  isWorkspaceSource
                    ? `/library/plans/${plan.id}`
                    : `/workspace/plans/${plan.id}`
                }
              >
                이동하기
              </Link>
            </Button>
          </Card>
        )}
        {plan && !routeMismatch && (
          <div className="grid gap-6">
            <div className="flex flex-col gap-4 sm:flex-row sm:items-end sm:justify-between">
              <div className="min-w-0 flex-1">
                <Badge variant={plan.workspace ? 'ok' : 'neutral'}>
                  {plan.workspace ? '공유 일정' : '개인 일정'}
                </Badge>
                <h1 className="mt-2 text-balance text-h2">
                  {plan.summary ?? plan.rawInput}
                </h1>
                {plan.workspace && (
                  <p className="mt-1 break-keep text-body text-brand-700">
                    {plan.workspace.name} 커플 플랜에서 공유 중
                  </p>
                )}
              </div>
              {showCategory && (
                <Field label="카테고리" className="w-full sm:max-w-56">
                  <Select
                    value={plan.category?.id ?? ''}
                    onChange={async (event) => {
                      const updated = await planApi.update(plan.id, {
                        updatedAt: plan.updatedAt,
                        categoryId: event.target.value || null,
                      });
                      syncPlan(updated);
                    }}
                  >
                    <option value="">미분류</option>
                    {categories.map((category) => (
                      <option key={category.id} value={category.id}>
                        {category.name}
                      </option>
                    ))}
                  </Select>
                </Field>
              )}
            </div>

            <div className="grid items-start gap-6 lg:grid-cols-2">
              {/* 지도: 모바일에서는 위에서 접고 펼 수 있다. 데스크톱에서는 스크롤 중에도 고정 */}
              <div className="min-w-0 lg:sticky lg:top-20">
                <MapView
                  items={plan.items}
                  polyline={route}
                  selectedOrder={selectedOrder}
                  onSelect={setSelectedOrder}
                />
              </div>

              <div className="grid min-w-0 gap-6">
                <section aria-labelledby="plan-items-title" className="grid gap-3">
                  <h2 id="plan-items-title" className="text-h3">
                    일정
                  </h2>
                  <ScheduleList
                    items={plan.items}
                    selectedOrder={selectedOrder}
                    onSelect={setSelectedOrder}
                    renderActions={(item) => (
                      <div className="flex items-center gap-2">
                        <Button type="button" variant="ghost" size="sm" onClick={() => setSelectedPlace(item)}>
                          <MapPin aria-hidden="true" className="size-4" />
                          지도
                          <span className="sr-only"> ({item.name})</span>
                        </Button>
                        <Button type="button" variant="ghost" size="sm" onClick={() => setEditingItem(item)}>
                          <Pencil aria-hidden="true" className="size-4" />
                          수정
                          <span className="sr-only"> ({item.name})</span>
                        </Button>
                        {item.id && (
                          <Button
                            type="button"
                            variant="ghost"
                            size="sm"
                            iconOnly
                            className="ml-auto shrink-0 text-danger hover:bg-danger-bg"
                            aria-label="장소 삭제"
                            onClick={async () => {
                              const next = await planApi.deleteItem(plan.id, item.id!, {
                                updatedAt: plan.updatedAt,
                              });
                              syncPlan(next);
                            }}
                          >
                            <Trash2 aria-hidden="true" className="size-4" />
                          </Button>
                        )}
                      </div>
                    )}
                  />
                </section>

                <Card className="grid gap-4">
                  <div>
                    <h2 className="text-[1.0625rem] font-extrabold">장소 추가</h2>
                    <p className="mt-1 text-body text-fg-muted">
                      수동으로 장소를 하나 더 넣을 수 있습니다.
                    </p>
                  </div>
                  <div className="grid gap-3 sm:grid-cols-2">
                    <Field label="장소 이름">
                      <Input
                        value={newItem.name}
                        onChange={(e) => setNewItem((prev) => ({ ...prev, name: e.target.value }))}
                        placeholder="장소 이름"
                      />
                    </Field>
                    <Field label="유형">
                      <Select
                        value={newItem.type}
                        onChange={(e) => setNewItem((prev) => ({ ...prev, type: e.target.value }))}
                      >
                        {PLAN_ITEM_TYPES.map((type) => (
                          <option key={type} value={type}>
                            {TYPE_META[type].label}
                          </option>
                        ))}
                      </Select>
                    </Field>
                    <Field label="시간">
                      <Input
                        value={newItem.time}
                        onChange={(e) => setNewItem((prev) => ({ ...prev, time: e.target.value }))}
                        placeholder="19:00 - 20:30"
                      />
                    </Field>
                    <Field label="주소">
                      <Input
                        value={newItem.address}
                        onChange={(e) => setNewItem((prev) => ({ ...prev, address: e.target.value }))}
                        placeholder="주소"
                      />
                    </Field>
                  </div>
                  <div className="flex flex-wrap items-center gap-3">
                    <Button
                      type="button"
                      disabled={!newItem.name.trim() || !newItem.time.trim()}
                      onClick={async () => {
                        const next = await planApi.addItem(plan.id, {
                          updatedAt: plan.updatedAt,
                          ...newItem,
                        });
                        syncPlan(next);
                        setNewItem(EMPTY_NEW_ITEM);
                      }}
                    >
                      장소 추가
                    </Button>
                    <p className="text-caption text-fg-muted">
                      장소 이름과 시간을 입력하면 추가할 수 있어요.
                    </p>
                  </div>
                </Card>

                {showMemos && (
                  <Card className="grid gap-4">
                    <div>
                      <h2 className="text-[1.0625rem] font-extrabold">메모</h2>
                      <p className="mt-1 text-body text-fg-muted">
                        공유 일정에 메모를 남겨 함께 확인할 수 있습니다.
                      </p>
                    </div>
                    <PlanMemoThread
                      memos={plan.memos ?? []}
                      currentUserId={currentUserId}
                      onCreate={async (content) => {
                        await planApi.createMemo(plan.id, { content });
                        await planQuery.refetch();
                      }}
                      onDelete={async (memoId) => {
                        await planApi.deleteMemo(plan.id, memoId);
                        await planQuery.refetch();
                      }}
                    />
                  </Card>
                )}
              </div>
            </div>
          </div>
        )}
      </main>

      <PlaceMapDialog
        open={!!selectedPlace}
        item={selectedPlace}
        onOpenChange={(open) => {
          if (!open) setSelectedPlace(null);
        }}
      />
      <EditItemDialog
        open={!!editingItem}
        item={editingItem}
        onOpenChange={(open) => {
          if (!open) setEditingItem(null);
        }}
        onSave={async (next) => {
          if (!plan || !editingItem?.id) return;
          const updated = await planApi.updateItem(plan.id, editingItem.id, {
            updatedAt: plan.updatedAt,
            ...next,
          });
          syncPlan(updated);
        }}
      />
    </div>
  );
}
