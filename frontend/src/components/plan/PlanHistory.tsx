'use client';

import { useState } from 'react';
import type { ReactNode } from 'react';
import Link from 'next/link';
import { Heart, Map as MapIcon, Trash2 } from 'lucide-react';
import { Badge, Chip } from '@/components/ui/badge';
import { Button } from '@/components/ui/button';
import { Card } from '@/components/ui/card';
import { Alert } from '@/components/ui/alert';
import { Skeleton } from '@/components/ui/skeleton';
import { PLAN_ITEM_TYPES, type PlanItemType } from '@/components/ui/type-icon';
import { ConfirmDialog } from '@/components/custom/ConfirmDialog';
import { cn } from '@/lib/utils';
import type { PlanSummary } from '@/lib/types';

interface PlanHistoryProps {
  plans: PlanSummary[];
  loading: boolean;
  onDeletePlan?: (planId: string) => Promise<void> | void;
  onSharePlan?: (plan: PlanSummary) => Promise<void> | void;
  getPlanHref?: (plan: PlanSummary) => string;
  /** 주면 목록 위에 제목(h2)을 보여 준다. 페이지가 이미 제목을 가진 화면은 생략한다. */
  title?: string;
  emptyState?: ReactNode;
  showCategory?: boolean;
  showWorkspaceBadge?: boolean;
  /** couple: 공유 일정 목록(브랜드 틴트 카드) */
  variant?: 'default' | 'couple';
  shareButtonLabel?: string;
  shareDisabled?: boolean;
  shareDisabledLabel?: string;
}

const asType = (type: string): PlanItemType | undefined =>
  (PLAN_ITEM_TYPES as string[]).includes(type) ? (type as PlanItemType) : undefined;

function PlanCardSkeleton() {
  return (
    <Card className="grid content-start gap-3">
      <Skeleton className="h-5 w-4/5" />
      <Skeleton className="h-4 w-3/5" />
      <div className="flex gap-2">
        <Skeleton className="h-7 w-24 rounded-pill" />
        <Skeleton className="h-7 w-20 rounded-pill" />
        <Skeleton className="h-7 w-28 rounded-pill" />
      </div>
    </Card>
  );
}

export function PlanHistory({
  plans,
  loading,
  onDeletePlan,
  onSharePlan,
  getPlanHref = (plan) => `/library/plans/${plan.id}`,
  title,
  emptyState,
  showCategory = true,
  showWorkspaceBadge = true,
  variant = 'default',
  shareButtonLabel = '커플 플랜으로 이동',
  shareDisabled = false,
  shareDisabledLabel = '공유설정 필요',
}: PlanHistoryProps) {
  const [pendingDeletePlanId, setPendingDeletePlanId] = useState<string | null>(null);
  const [pendingSharePlanId, setPendingSharePlanId] = useState<string | null>(null);
  const [shareError, setShareError] = useState<string | null>(null);

  if (loading) {
    return (
      <div aria-busy="true" className="grid gap-4 md:grid-cols-2">
        <span className="sr-only" role="status">
          일정을 불러오는 중
        </span>
        {[1, 2, 3, 4].map((i) => (
          <PlanCardSkeleton key={i} />
        ))}
      </div>
    );
  }

  if (plans.length === 0) return emptyState ? <>{emptyState}</> : null;

  return (
    <div className="grid gap-4">
      {title ? <h2 className="text-h3">{title}</h2> : null}
      {shareError && <Alert variant="bad">{shareError}</Alert>}

      <ul className="grid list-none gap-4 md:grid-cols-2">
        {plans.map((plan) => {
          const isDate = plan.mode === 'date';
          return (
            <li key={plan.id} className="min-w-0">
              <Card
                className={cn(
                  'relative grid h-full content-start gap-3 transition-colors duration-(--dur-fast) hover:border-border-strong',
                  variant === 'couple' && 'border-brand-200 bg-brand-50',
                )}
              >
                <div className="flex items-start justify-between gap-2">
                  <h3 className="min-w-0 text-[1.0625rem] leading-snug font-extrabold">
                    <Link
                      href={getPlanHref(plan)}
                      className="line-clamp-2 no-underline outline-none after:absolute after:inset-0 after:rounded-lg focus-visible:after:outline-2 focus-visible:after:outline-offset-2 focus-visible:after:outline-focus"
                    >
                      {plan.summary ?? plan.rawInput}
                    </Link>
                  </h3>
                  {onDeletePlan && (
                    <Button
                      type="button"
                      variant="ghost"
                      size="sm"
                      iconOnly
                      className="relative z-10 -mt-1 -mr-1 shrink-0 text-fg-muted hover:text-danger"
                      aria-label="일정 삭제"
                      onClick={() => setPendingDeletePlanId(plan.id)}
                    >
                      <Trash2 aria-hidden="true" className="size-4" />
                    </Button>
                  )}
                </div>

                <div className="flex flex-wrap items-center gap-x-3 gap-y-1.5 text-caption text-fg-muted">
                  <Badge variant="outline">
                    {isDate ? (
                      <Heart aria-hidden="true" className="size-3.5" />
                    ) : (
                      <MapIcon aria-hidden="true" className="size-3.5" />
                    )}
                    {isDate ? '데이트' : '여행'}
                  </Badge>
                  {showCategory && plan.category && (
                    <span className="inline-flex items-center gap-1.5 font-semibold">
                      <i
                        aria-hidden="true"
                        className="size-2.5 shrink-0 rounded-xs ring-1 ring-border-strong"
                        style={{ backgroundColor: plan.category.color }}
                      />
                      {plan.category.name}
                    </span>
                  )}
                  {showWorkspaceBadge && plan.workspace && <Badge variant="neutral">커플 플랜</Badge>}
                  <span className="tnum">
                    {new Date(plan.createdAt).toLocaleDateString('ko-KR', {
                      month: 'long',
                      day: 'numeric',
                      weekday: 'short',
                    })}
                  </span>
                  <span className="tnum">장소 {plan.items.length}개</span>
                </div>
                {plan.workspace && plan.user?.nickname && (
                  <p className="text-caption text-fg-muted">생성자 {plan.user.nickname}</p>
                )}

                <ul className="flex list-none flex-wrap gap-1.5">
                  {plan.items.map((item) => (
                    <li key={item.order} className="min-w-0">
                      <Chip type={asType(item.type)} className="max-w-full whitespace-normal">
                        {item.name}
                      </Chip>
                    </li>
                  ))}
                </ul>

                {onSharePlan && !plan.workspace && (
                  <div>
                    <Button
                      type="button"
                      variant="ghost"
                      size="sm"
                      loading={pendingSharePlanId === plan.id}
                      disabled={shareDisabled}
                      className="relative z-10"
                      onClick={async () => {
                        if (shareDisabled) return;
                        setShareError(null);
                        setPendingSharePlanId(plan.id);
                        try {
                          await onSharePlan(plan);
                        } catch (error) {
                          setShareError(
                            error instanceof Error ? error.message : '커플 플랜으로 이동하지 못했습니다.',
                          );
                        } finally {
                          setPendingSharePlanId(null);
                        }
                      }}
                    >
                      {shareDisabled ? shareDisabledLabel : shareButtonLabel}
                    </Button>
                  </div>
                )}
              </Card>
            </li>
          );
        })}
      </ul>
      <ConfirmDialog
        open={!!pendingDeletePlanId}
        onOpenChange={(open) => {
          if (!open) setPendingDeletePlanId(null);
        }}
        title="이 일정을 삭제할까요?"
        description="삭제 후에는 다시 복구할 수 없습니다."
        confirmLabel="삭제"
        destructive
        onConfirm={async () => {
          if (!pendingDeletePlanId || !onDeletePlan) return;
          await onDeletePlan(pendingDeletePlanId);
          setPendingDeletePlanId(null);
        }}
      />
    </div>
  );
}
