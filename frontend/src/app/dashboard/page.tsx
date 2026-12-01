"use client";

import Link from "next/link";
import { MONTHLY_AMOUNT } from "@/config/billing";
import { PageLayout } from "@/components/custom/PageLayout";
import { useMemo, useState } from "react";
import { useRouter } from "next/navigation";
import { Bell, Check, Crown, Library, Plus, Sparkles, Users } from "lucide-react";
import { Badge } from "@/components/ui/badge";
import { Button } from "@/components/ui/button";
import { Card } from "@/components/ui/card";
import { Textarea } from "@/components/ui/field";
import { Skeleton } from "@/components/ui/skeleton";
import { NOTIFICATION_TYPE_LABEL, SUBSCRIPTION_STATUS_LABEL } from "@/lib/labels";
import { cn } from "@/lib/utils";
import { useNotifications } from "@/hooks/useNotifications";
import { usePlanList } from "@/hooks/usePlanList";
import { useSubscriptionStatus } from "@/hooks/useSubscriptionStatus";
import { useWorkspace } from "@/hooks/useWorkspace";
import type { PlanMode } from "@/lib/types";

const MODE_OPTIONS: { value: PlanMode; label: string }[] = [
  { value: "date", label: "데이트" },
  { value: "trip", label: "여행" },
];

export default function DashboardPage() {
  const router = useRouter();
  const { workspace, role, loading: workspaceLoading } = useWorkspace();
  const { status, loading: subscriptionLoading } = useSubscriptionStatus();
  const { plans, loading: plansLoading } = usePlanList("personal");
  const {
    items: notifications,
    unreadCount,
    loading: notificationsLoading,
  } = useNotifications();
  const [draft, setDraft] = useState("");
  const [mode, setMode] = useState<PlanMode>("date");

  const recentPlans = useMemo(() => plans.slice(0, 3), [plans]);
  const latestNotifications = useMemo(
    () => notifications.slice(0, 3),
    [notifications],
  );
  const memberCount = workspace?.members.length ?? 0;

  const workspaceCard = useMemo(() => {
    if (!workspace) {
      return {
        title: "커플 플랜이 아직 준비되지 않았어요",
        body: status?.hasAccess
          ? "커플 플랜을 만들고 파트너를 초대하면 공유 일정과 메모를 함께 관리할 수 있습니다."
          : "구독을 활성화하면 커플 플랜 생성과 파트너 초대 기능을 사용할 수 있습니다.",
        ctaHref: status?.hasAccess ? "/workspace/settings" : "/subscribe",
        ctaLabel: status?.hasAccess ? "커플 플랜 만들기" : "구독하고 시작하기",
      };
    }

    if (memberCount < 2) {
      return {
        title: `${workspace.name}에 파트너를 기다리는 중이에요`,
        body: "초대 링크를 보내면 상대가 바로 합류할 수 있습니다. 연결되면 공유 일정과 메모 기능이 열립니다.",
        ctaHref: "/workspace/settings",
        ctaLabel: "초대 상태 확인",
      };
    }

    return {
      title: "파트너 연결이 완료됐어요",
      body: `${workspace.name} 커플 플랜에서 일정과 메모를 함께 관리할 수 있습니다. 현재 멤버 ${memberCount}명 · 내 역할 ${role === "owner" ? "플랜 오너" : role === "member" ? "파트너" : "미정"}`,
      ctaHref: "/workspace",
      ctaLabel: "커플 플랜 열기",
    };
  }, [workspace, memberCount, role, status?.hasAccess]);

  const subscriptionStatus =
    SUBSCRIPTION_STATUS_LABEL[status?.subscription.status ?? "inactive"];

  const handleQuickCreate = () => {
    const query = new URLSearchParams({
      draft: draft.trim(),
      mode,
      source: "dashboard",
      autoGenerate: "1",
    });
    router.push(`/plan?${query.toString()}`, { scroll: true });
  };

  const handleQuickCreateKeyDown = (
    event: React.KeyboardEvent<HTMLTextAreaElement>,
  ) => {
    if (event.key !== "Enter" || event.shiftKey) {
      return;
    }

    event.preventDefault();
    if (!draft.trim()) {
      return;
    }

    handleQuickCreate();
  };

  const rowClass =
    "flex min-h-(--row-h) flex-wrap items-center gap-x-3 gap-y-1 border-b-(length:--bw) border-border px-3 py-2 last:border-b-0";

  return (
    <PageLayout>
      <div className="grid gap-6">
        <div className="grid gap-1">
          <p className="text-label font-bold text-brand-700">Dashboard</p>
          <h1 className="text-h2">오늘의 커플 플랜 허브</h1>
          <p className="max-w-[60ch] break-keep text-body text-fg-muted">
            파트너 연결 상태와 최근 일정, 구독 상태를 한 번에 보고 바로 새 일정을 시작할 수 있습니다.
          </p>
        </div>

        <div className="grid items-stretch gap-6 lg:grid-cols-[1.15fr_0.85fr]">
          <Card className="flex flex-col justify-between gap-5">
            <div className="grid gap-2">
              <Badge variant="neutral" icon={Users} className="justify-self-start">
                파트너 / 커플 플랜
              </Badge>
              <h2 className="text-h3">{workspaceCard.title}</h2>
              <p className="break-keep text-body text-fg-muted">
                {workspaceLoading ? "커플 플랜 상태를 확인하는 중..." : workspaceCard.body}
              </p>
            </div>
            <div className="flex flex-wrap gap-2">
              <Button asChild>
                <Link href={workspaceCard.ctaHref}>{workspaceCard.ctaLabel}</Link>
              </Button>
              <Button asChild variant="ghost">
                <Link href="/library">보관함 보기</Link>
              </Button>
            </div>
          </Card>

          <Card data-density="compact" className="flex flex-col justify-between gap-4">
            <div className="grid gap-3">
              <h2 className="flex items-center gap-2 text-[1.0625rem] font-extrabold">
                <Crown aria-hidden="true" className="size-4 text-brand-600" />
                구독 상태
              </h2>
              {subscriptionLoading ? (
                <div aria-busy="true" className="grid gap-2">
                  <span className="sr-only" role="status">
                    구독 상태를 확인하는 중
                  </span>
                  <Skeleton className="h-6 w-24" />
                  <Skeleton className="h-4 w-4/5" />
                </div>
              ) : (
                <div className="grid gap-2 rounded-md border-(length:--bw) border-border bg-surface-2 p-3">
                  <dl className="grid gap-2">
                    <div className="flex items-center justify-between gap-3">
                      <dt className="text-body text-fg-muted">현재 상태</dt>
                      <dd>
                        <Badge variant={subscriptionStatus.variant}>{subscriptionStatus.label}</Badge>
                      </dd>
                    </div>
                    <div className="flex items-center justify-between gap-3">
                      <dt className="text-body text-fg-muted">월 구독료</dt>
                      <dd className="tnum font-bold">
                        {(status?.monthlyAmount ?? MONTHLY_AMOUNT).toLocaleString("ko-KR")}원
                      </dd>
                    </div>
                  </dl>
                  <p className="break-keep text-body">
                    {status?.hasAccess
                      ? "공유 일정과 파트너 기능을 사용할 수 있습니다."
                      : "구독을 활성화하면 파트너 초대와 공유 일정 기능이 열립니다."}
                  </p>
                </div>
              )}
            </div>
            <Button asChild variant={status?.hasAccess ? "ghost" : "primary"} className="self-start">
              <Link href="/subscribe">{status?.hasAccess ? "구독 관리" : "구독 시작하기"}</Link>
            </Button>
          </Card>
        </div>

        <div className="grid items-stretch gap-6 lg:grid-cols-[1.15fr_0.85fr]">
          <Card className="grid content-start gap-4">
            <div className="grid gap-1">
              <h2 className="flex items-center gap-2 text-[1.0625rem] font-extrabold">
                <Sparkles aria-hidden="true" className="size-4 text-brand-600" />
                빠른 일정 만들기
              </h2>
              <p className="break-keep text-body text-fg-muted">
                한 줄 입력만 남기면 바로 이어서 세부 조정과 생성까지 할 수 있습니다.
              </p>
            </div>

            <div className="grid grid-cols-2 gap-2">
              {MODE_OPTIONS.map((option) => (
                <button
                  key={option.value}
                  type="button"
                  aria-pressed={mode === option.value}
                  onClick={() => setMode(option.value)}
                  className={cn(
                    "inline-flex min-h-(--ctl-md) cursor-pointer items-center justify-center gap-1.5 rounded-btn border-(length:--bw) px-4 text-(length:--fs-btn) font-bold transition-colors duration-(--dur-fast)",
                    mode === option.value
                      ? "border-brand-600 bg-brand-50 text-brand-700"
                      : "border-border-strong bg-surface text-fg hover:bg-surface-2",
                  )}
                >
                  {mode === option.value && <Check aria-hidden="true" className="size-4" />}
                  {option.label}
                </button>
              ))}
            </div>

            <Textarea
              aria-label="일정 아이디어"
              value={draft}
              onChange={(event) => setDraft(event.target.value)}
              onKeyDown={handleQuickCreateKeyDown}
              placeholder="예: 성수에서 저녁 먹고 카페 갔다가 산책하는 데이트 코스 짜줘"
              rows={3}
            />

            <div className="flex flex-wrap gap-2">
              <Button type="button" disabled={!draft.trim()} onClick={handleQuickCreate}>
                <Plus aria-hidden="true" className="size-4" />
                일정 만들기
              </Button>
              <Button asChild variant="ghost">
                <Link href="/plan" scroll>
                  고급 입력으로 이동
                </Link>
              </Button>
            </div>
          </Card>

          <Card data-density="compact" className="flex flex-col gap-3">
            <h2 className="flex items-center gap-2 text-[1.0625rem] font-extrabold">
              <Bell aria-hidden="true" className="size-4 text-brand-600" />
              최근 활동
            </h2>
            {notificationsLoading ? (
              <div aria-busy="true" className="grid gap-2">
                <span className="sr-only" role="status">
                  알림을 확인하는 중
                </span>
                <Skeleton className="h-10 w-full" />
                <Skeleton className="h-10 w-full" />
              </div>
            ) : (
              <>
                <p className="rounded-md bg-surface-2 px-3 py-2 text-body">
                  <b>읽지 않은 알림 {unreadCount}건</b>
                  <span className="block text-fg-muted">
                    공유 일정과 커플 플랜 변경사항을 빠르게 확인하세요.
                  </span>
                </p>
                {latestNotifications.length === 0 ? (
                  <p className="rounded-md border-(length:--bw) border-dashed border-border-strong px-3 py-4 text-body text-fg-muted">
                    새 알림이 없습니다.
                  </p>
                ) : (
                  <ul className="list-none overflow-hidden rounded-md border-(length:--bw) border-border">
                    {latestNotifications.map((item) => (
                      <li key={item.id} className={rowClass}>
                        <span className="font-bold">
                          {NOTIFICATION_TYPE_LABEL[item.type] ?? "알림"}
                        </span>
                        <time dateTime={item.createdAt} className="tnum ml-auto text-caption text-fg-muted">
                          {new Date(item.createdAt).toLocaleString("ko-KR")}
                        </time>
                      </li>
                    ))}
                  </ul>
                )}
                <Button asChild variant="ghost" className="mt-auto self-start">
                  <Link href="/workspace">커플 플랜으로 이동</Link>
                </Button>
              </>
            )}
          </Card>
        </div>

        <Card data-density="compact" className="flex flex-col gap-3">
          <div className="flex flex-wrap items-center justify-between gap-2">
            <h2 className="flex items-center gap-2 text-[1.0625rem] font-extrabold">
              <Library aria-hidden="true" className="size-4 text-brand-600" />
              보관함 요약
            </h2>
            {!plansLoading && (
              <p className="tnum text-caption text-fg-muted">
                개인 <b className="text-[1rem] text-fg">{plans.length}</b>
                <span className="mx-2" aria-hidden="true">
                  ·
                </span>
                최근 <b className="text-[1rem] text-fg">{recentPlans.length}</b>
              </p>
            )}
          </div>
          {plansLoading ? (
            <div aria-busy="true" className="grid gap-2">
              <span className="sr-only" role="status">
                일정을 불러오는 중
              </span>
              <Skeleton className="h-10 w-full" />
              <Skeleton className="h-10 w-full" />
              <Skeleton className="h-10 w-full" />
            </div>
          ) : recentPlans.length === 0 ? (
            <p className="rounded-md border-(length:--bw) border-dashed border-border-strong px-3 py-4 text-body text-fg-muted">
              아직 저장된 일정이 없습니다. 첫 일정을 만들어 보세요.
            </p>
          ) : (
            <ul className="list-none overflow-hidden rounded-md border-(length:--bw) border-border">
              {recentPlans.map((plan) => (
                <li key={plan.id} className="border-b-(length:--bw) border-border last:border-b-0">
                  <Link
                    href={`/library/plans/${plan.id}`}
                    className="flex min-h-(--row-h) flex-wrap items-center gap-x-3 gap-y-1 px-3 py-2 no-underline hover:bg-surface-2"
                  >
                    <span className="min-w-0 flex-1 basis-60 font-bold">{plan.summary ?? plan.rawInput}</span>
                    <Badge variant="outline">{plan.mode === "date" ? "데이트" : "여행"}</Badge>
                    <time dateTime={plan.createdAt} className="tnum text-caption text-fg-muted sm:w-24 sm:text-right">
                      {new Date(plan.createdAt).toLocaleDateString("ko-KR")}
                    </time>
                  </Link>
                </li>
              ))}
            </ul>
          )}
          <Button asChild variant="ghost" className="self-start">
            <Link href="/library">보관함으로 이동</Link>
          </Button>
        </Card>
      </div>
    </PageLayout>
  );
}
