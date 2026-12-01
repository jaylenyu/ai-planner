"use client";

import Link from "next/link";
import { useQueryClient } from "@tanstack/react-query";
import { CalendarPlus, Settings } from "lucide-react";
import { Button } from "@/components/ui/button";
import { Card } from "@/components/ui/card";
import { EmptyState } from "@/components/ui/empty-state";
import { KpiCard } from "@/components/ui/kpi-card";
import { PlanHistory } from "@/components/plan/PlanHistory";
import { usePlanList } from "@/hooks/usePlanList";
import { useWorkspace } from "@/hooks/useWorkspace";
import { planApi } from "@/lib/api";
import type { PlanSummary } from "@/lib/types";

export default function WorkspacePage() {
  const queryClient = useQueryClient();
  const { workspace, role, loading: workspaceLoading } = useWorkspace();
  const { plans, loading: plansLoading } = usePlanList("shared");

  const handleDeletePlan = async (planId: string) => {
    const previousLists = queryClient.getQueriesData<PlanSummary[]>({
      queryKey: ["plans"],
    });
    queryClient.setQueriesData<PlanSummary[]>({ queryKey: ["plans"] }, (old) =>
      (old ?? []).filter((plan) => plan.id !== planId),
    );
    try {
      await planApi.delete(planId);
      await queryClient.invalidateQueries({ queryKey: ["plans"] });
    } catch (error) {
      previousLists.forEach(([key, value]) => {
        queryClient.setQueryData(key, value);
      });
      throw error;
    }
  };

  const memberCount = workspace?.members.length ?? 0;
  const roleLabel =
    role === "owner" ? "플랜 오너" : role === "member" ? "파트너" : "미정";

  return (
    <div data-density="compact" className="bg-bg">
      <main id="main" className="mx-auto max-w-4xl px-4 py-6 sm:px-6 sm:py-8">
        <div className="grid gap-6">
          <header className="grid gap-4">
            <div className="grid gap-1.5">
              <p className="text-caption font-bold text-brand-700">커플 플랜</p>
              <h1 className="text-h2 font-extrabold">
                공유 일정과 메모를 함께 확인하세요
              </h1>
              <p className="text-body text-fg-muted">
                보관함에서 이동한 일정과 커플 플랜으로 만든 일정을 모아 보고,
                상세 화면에서 장소 수정과 메모 작성을 이어갑니다.
              </p>
            </div>
            <div className="flex flex-wrap gap-2">
              <Button asChild>
                <Link href="/plan">
                  <CalendarPlus aria-hidden="true" className="size-4" />
                  일정 만들기
                </Link>
              </Button>
              <Button asChild variant="ghost">
                <Link href="/workspace/settings">
                  <Settings aria-hidden="true" className="size-4" />
                  공유설정
                </Link>
              </Button>
            </div>
          </header>

          <div className="grid gap-3 sm:grid-cols-2">
            <KpiCard
              label="멤버"
              value={workspaceLoading ? "-" : memberCount}
              delta={roleLabel}
            />
            <KpiCard
              label="공유 일정"
              value={plansLoading ? "-" : plans.length}
              delta={workspace?.name ?? "커플 플랜 없음"}
            />
          </div>

          <Card>
            <PlanHistory
              plans={plans}
              loading={plansLoading || workspaceLoading}
              onDeletePlan={workspace ? handleDeletePlan : undefined}
              getPlanHref={(plan) => `/workspace/plans/${plan.id}`}
              title="공유 일정"
              variant="couple"
              showCategory={false}
              emptyState={
                workspace ? (
                  <EmptyState
                    title="아직 공유 일정이 없습니다."
                    description="보관함 카드에서 개인 일정을 커플 플랜으로 이동해보세요."
                  />
                ) : (
                  <EmptyState
                    title="커플 플랜이 아직 없습니다."
                    description="공유설정에서 커플 플랜을 만들고 파트너를 초대하세요."
                    action={
                      <Button asChild variant="ghost">
                        <Link href="/workspace/settings">공유설정으로 이동</Link>
                      </Button>
                    }
                  />
                )
              }
            />
          </Card>
        </div>
      </main>
    </div>
  );
}
