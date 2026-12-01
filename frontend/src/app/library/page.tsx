"use client";

import { useMemo, useState } from "react";
import Link from "next/link";
import { useQueryClient } from "@tanstack/react-query";
import { Plus } from "lucide-react";
import { PageLayout } from "@/components/custom/PageLayout";
import { Alert } from "@/components/ui/alert";
import { Button } from "@/components/ui/button";
import { Card } from "@/components/ui/card";
import { EmptyState } from "@/components/ui/empty-state";
import { Input } from "@/components/ui/field";
import { usePlanList } from "@/hooks/usePlanList";
import { useCategories } from "@/hooks/useCategories";
import { useWorkspace } from "@/hooks/useWorkspace";
import { planApi } from "@/lib/api";
import { event } from "@/lib/ga4";
import { queryKeys } from "@/lib/query";
import { cn } from "@/lib/utils";
import { PlanHistory } from "@/components/plan/PlanHistory";
import type { CategorySummary, PlanSummary } from "@/lib/types";

function CategoryDot({ color }: { color: string }) {
  return (
    <i
      aria-hidden="true"
      className="size-2.5 shrink-0 rounded-xs ring-1 ring-border-strong"
      style={{ backgroundColor: color }}
    />
  );
}

/** 카테고리 선택 버튼. 선택 상태는 색 + aria-pressed 로 전한다. */
function categoryButtonClass(active: boolean, pill: boolean) {
  return cn(
    "inline-flex min-h-11 cursor-pointer items-center gap-2 border-(length:--bw) text-(length:--fs-btn) font-bold transition-colors duration-(--dur-fast)",
    pill ? "shrink-0 rounded-pill px-4" : "w-full rounded-sm px-3 text-left",
    active
      ? "border-brand-200 bg-brand-100 text-brand-700"
      : "border-transparent text-fg hover:bg-surface-2",
    pill && !active && "border-border-strong bg-surface",
  );
}

export default function LibraryPage() {
  const queryClient = useQueryClient();
  const {
    plans,
    loading: plansLoading,
    error: plansError,
    refetch,
    categoryId,
    setCategoryId,
  } = usePlanList("personal");
  const { workspace, loading: workspaceLoading } = useWorkspace();
  const {
    categories,
    loading: categoriesLoading,
    createCategory,
    saving: categorySaving,
  } = useCategories();
  const [categoryName, setCategoryName] = useState('');

  const selectedCategory = useMemo(
    () => categories.find((category) => category.id === categoryId) ?? null,
    [categories, categoryId],
  );

  const handleCreateCategory = async () => {
    const name = categoryName.trim();
    if (!name) return;
    await createCategory(name);
    setCategoryName("");
  };

  const handleDeletePlan = async (planId: string) => {
    const previousLists = queryClient.getQueriesData<PlanSummary[]>({
      queryKey: ['plans'],
    });
    queryClient.setQueriesData<PlanSummary[]>({ queryKey: ['plans'] }, (old) =>
      (old ?? []).filter((plan) => plan.id !== planId),
    );
    try {
      await planApi.delete(planId);
      await queryClient.invalidateQueries({ queryKey: ['plans'] });
    } catch (error) {
      previousLists.forEach(([key, value]) => {
        queryClient.setQueryData(key, value);
      });
      throw error;
    }
  };

  const handleSharePlan = async (plan: PlanSummary) => {
    const previousLists = queryClient.getQueriesData<PlanSummary[]>({
      queryKey: ['plans'],
    });
    queryClient.setQueriesData<PlanSummary[]>({ queryKey: ['plans'] }, (old) =>
      (old ?? []).filter((item) => item.id !== plan.id),
    );
    try {
      const shared = await planApi.share(plan.id, { updatedAt: plan.updatedAt });
      event('plan_share', { scope: 'shared' });
      queryClient.setQueryData(queryKeys.plan(shared.id), shared);
      await queryClient.invalidateQueries({ queryKey: ['plans'] });
    } catch (error) {
      previousLists.forEach(([key, value]) => {
        queryClient.setQueryData(key, value);
      });
      throw error;
    }
  };

  const renderCategoryButtons = (pill: boolean) => (
    <>
      <button
        type="button"
        aria-pressed={!categoryId}
        onClick={() => setCategoryId(undefined)}
        className={categoryButtonClass(!categoryId, pill)}
      >
        전체
      </button>
      {categoriesLoading
        ? null
        : categories.map((category: CategorySummary) => (
            <button
              key={category.id}
              type="button"
              aria-pressed={categoryId === category.id}
              onClick={() => setCategoryId(category.id)}
              className={categoryButtonClass(categoryId === category.id, pill)}
            >
              <CategoryDot color={category.color} />
              {category.name}
            </button>
          ))}
    </>
  );

  const addForm = (addLabel: string, className?: string) => (
    <div className={cn("grid grid-cols-[minmax(0,1fr)_auto] gap-2", className)}>
      <Input
        value={categoryName}
        onChange={(e) => setCategoryName(e.target.value)}
        placeholder="새 카테고리 이름"
        aria-label="새 카테고리 이름"
      />
      <Button type="button" size="md" loading={categorySaving} onClick={handleCreateCategory}>
        {addLabel}
      </Button>
    </div>
  );

  return (
    <PageLayout>
      <div className="mb-6 flex flex-wrap items-end justify-between gap-3">
        <div className="grid gap-1">
          <h1 className="text-h2">보관함</h1>
          <p className="text-body text-fg-muted">
            카테고리로 정리하고, 함께 볼 일정은 커플 플랜으로 이동하세요.
          </p>
        </div>
        {!workspace && !workspaceLoading && (
          <Button asChild variant="ghost" size="sm">
            <Link href="/workspace/settings">공유설정</Link>
          </Button>
        )}
      </div>

      {/* 모바일: 가로 스크롤 카테고리 pill + 추가 폼 */}
      <div className="mb-4 grid gap-3 lg:hidden">
        <div className="-mx-4 flex gap-2 overflow-x-auto px-4 pb-1 sm:-mx-6 sm:px-6">
          {renderCategoryButtons(true)}
        </div>
        {addForm("추가")}
      </div>

      <div className="grid gap-6 lg:grid-cols-[15rem_minmax(0,1fr)]">
        {/* 데스크톱 사이드바 */}
        <Card className="hidden h-fit content-start gap-4 lg:grid lg:sticky lg:top-24">
          <h2 className="text-[1rem] font-extrabold">카테고리</h2>
          <div className="grid gap-1">{renderCategoryButtons(false)}</div>
          {categoriesLoading && (
            <p className="text-caption text-fg-muted">카테고리 불러오는 중...</p>
          )}
          {addForm("카테고리 추가", "grid-cols-1")}
        </Card>

        <section aria-label="일정 목록" className="grid min-w-0 content-start gap-4">
          <div className="flex flex-wrap items-baseline justify-between gap-x-3 gap-y-1">
            <h2 className="text-[1.0625rem] font-extrabold">
              {selectedCategory ? selectedCategory.name : "전체 개인 일정"}
            </h2>
            {!plansLoading && !plansError && (
              <span className="tnum text-caption text-fg-muted">총 {plans.length}개</span>
            )}
          </div>

          {plansError ? (
            <Alert variant="bad" title="일정을 불러오지 못했어요">
              <Button type="button" variant="ghost" size="sm" className="mt-2" onClick={() => void refetch()}>
                다시 불러오기
              </Button>
            </Alert>
          ) : (
            <PlanHistory
              plans={plans}
              loading={plansLoading}
              onDeletePlan={handleDeletePlan}
              onSharePlan={handleSharePlan}
              showWorkspaceBadge={false}
              shareDisabled={!workspace}
              shareDisabledLabel={workspaceLoading ? "확인 중" : "공유설정 필요"}
              emptyState={
                <EmptyState
                  className="rounded-lg border-(length:--bw) border-dashed border-border-strong bg-surface py-10"
                  title={
                    categoryId
                      ? "이 카테고리에는 아직 일정이 없어요"
                      : "아직 보관된 개인 일정이 없습니다."
                  }
                  description={
                    categoryId
                      ? undefined
                      : "새 일정을 만들어 보관함에 저장하면 여기에 모입니다."
                  }
                  action={
                    categoryId ? undefined : (
                      <Button asChild>
                        <Link href="/plan">
                          <Plus aria-hidden="true" className="size-4" />
                          일정 만들기
                        </Link>
                      </Button>
                    )
                  }
                />
              }
            />
          )}
        </section>
      </div>
    </PageLayout>
  );
}
