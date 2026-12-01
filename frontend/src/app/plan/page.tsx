"use client";

import { Suspense, useCallback, useEffect, useRef, useState } from "react";
import { useQueryClient } from "@tanstack/react-query";
import { useSearchParams } from "next/navigation";
import dynamic from "next/dynamic";
import Link from "next/link";
import { Check, Clock3, MapPin, Route } from "lucide-react";
import { PageLayout } from "@/components/custom/PageLayout";
import { PlanInputForm } from "@/components/plan/PlanInputForm";
import { PlanSummaryCard, ScheduleList } from "@/components/plan/ScheduleList";
import { SavePanel } from "@/components/plan/SavePanel";
import { ScheduleSkeleton } from "@/components/plan/ScheduleSkeleton";
import { Alert } from "@/components/ui/alert";
import { BottomSheet } from "@/components/ui/dialog";
import { Button } from "@/components/ui/button";
import { Card } from "@/components/ui/card";
import { EmptyState } from "@/components/ui/empty-state";
import { Spinner } from "@/components/ui/spinner";
import { usePlanGenerate } from "@/hooks/usePlanGenerate";
import { useAuth } from "@/hooks/useAuth";
import { useWorkspace } from "@/hooks/useWorkspace";
import { queryKeys } from "@/lib/query";
import type { PlanItem } from "@/lib/types";

const MapView = dynamic(
  () => import("@/components/plan/MapView").then((m) => m.MapView),
  {
    ssr: false,
    loading: () => (
      <div className="grid h-42 place-items-center rounded-lg bg-surface-2 text-fg-muted lg:h-80">
        <Spinner className="size-6" label="지도를 불러오는 중" />
      </div>
    ),
  },
);

const PlaceMapDialog = dynamic(
  () =>
    import("@/components/plan/PlaceMapDialog").then((m) => m.PlaceMapDialog),
  { ssr: false },
);

const LOADING_STEPS = [
  { Icon: MapPin, label: "장소 탐색" },
  { Icon: Route, label: "동선 최적화" },
  { Icon: Clock3, label: "시간표 생성" },
];

function PlanPageContent() {
  const searchParams = useSearchParams();
  const queryClient = useQueryClient();
  const {
    generate,
    save,
    status,
    result,
    saveStatus,
    saveError,
    error,
    dailyLimitError,
  } = usePlanGenerate();
  const { isLoggedIn } = useAuth();
  const { workspace } = useWorkspace();
  const resultsRef = useRef<HTMLElement>(null); // 결과 섹션 참조
  const [selectedPlace, setSelectedPlace] = useState<PlanItem | null>(null);
  const [selectedOrder, setSelectedOrder] = useState<number | null>(null);
  const [saveSheetOpen, setSaveSheetOpen] = useState(false);
  const draft = searchParams.get("draft") ?? "";
  const initialMode = searchParams.get("mode") === "trip" ? "trip" : "date";
  const shouldAutoGenerate = searchParams.get("autoGenerate") === "1";
  const autoGenerateKeyRef = useRef<string | null>(null);

  const handleSubmit = useCallback(
    async (rawInput: string, mode: "date" | "trip") => {
      if (!isLoggedIn) return;
      await generate(rawInput, mode);
    },
    [generate, isLoggedIn],
  );

  const handleSave = useCallback(
    async (scope: "personal" | "shared") => {
      if (!result || !("draftId" in result)) return;
      const saved = await save(
        result.draftId,
        scope,
        scope === "shared" ? workspace?.id : undefined,
      );
      if (!saved) return;
      await queryClient.invalidateQueries({ queryKey: ["plans"] });
      await queryClient.invalidateQueries({
        queryKey: queryKeys.workspaceMine,
      });
    },
    [queryClient, result, save, workspace?.id],
  );

  useEffect(() => {
    if (!isLoggedIn || !shouldAutoGenerate || !draft.trim()) {
      return;
    }

    const autoKey = `${initialMode}:${draft.trim()}`;
    if (autoGenerateKeyRef.current === autoKey) {
      return;
    }

    autoGenerateKeyRef.current = autoKey;
    void handleSubmit(draft.trim(), initialMode);
  }, [draft, handleSubmit, initialMode, isLoggedIn, shouldAutoGenerate]);

  const isDraft = status === "success" && !!result && "draftId" in result;
  const hasResultItems = status === "success" && !!result && result.items.length > 0;

  // 스크린리더용 진행 안내. 화면에는 보이지 않는다.
  const announcement =
    status === "loading"
      ? "AI가 일정을 만들고 있어요"
      : status === "success" && result
        ? result.items.length > 0
          ? `일정이 완성됐어요. ${result.items.length}개 장소`
          : "조건에 맞는 장소를 찾지 못했어요"
        : status === "error" && error
          ? `오류가 발생했어요. ${error}`
          : "";

  const renderResultsPanel = () => {
    if (status === "loading") {
      return (
        <section aria-busy="true" className="grid gap-5 animate-fade-in">
          <div className="grid justify-items-center gap-3 py-2 text-center">
            <p className="flex items-center gap-2.5 text-[1.0625rem] font-extrabold">
              <Spinner className="size-5 text-brand-600" />
              AI가 최적 일정을 설계하고 있어요
            </p>
            <ul className="flex list-none flex-wrap justify-center gap-2">
              {LOADING_STEPS.map(({ Icon, label }, i) => (
                <li
                  key={label}
                  style={{ animationDelay: `${i * 0.5}s` }}
                  className="animate-pulse-soft inline-flex min-h-7 items-center gap-1.5 rounded-pill border-(length:--bw) border-border bg-surface-2 px-3 text-caption font-bold text-fg-muted"
                >
                  <Icon aria-hidden="true" className="size-3.5" />
                  {label}
                </li>
              ))}
            </ul>
          </div>
          <div className="grid h-42 place-items-center gap-1 rounded-lg border-(length:--bw) border-border bg-map-land px-4 text-center text-caption font-bold text-fg-muted lg:h-48">
            <span className="flex items-center gap-2">
              <Route aria-hidden="true" className="size-4" />
              지도는 일정이 완성되면 여기에 나타나요
            </span>
          </div>
          <ScheduleSkeleton />
        </section>
      );
    }

    if (status === "error" && error) {
      return (
        <section className="animate-fade-in">
          {dailyLimitError ? (
            <Alert variant="warn" title="오늘 AI 사용량이 모두 소진되었어요">
              <p>
                오늘 사용량 {dailyLimitError.used}회로 일일 제한{" "}
                {dailyLimitError.limit}회에 도달했습니다.
              </p>
              <p>새로운 일정 생성은 내일 다시 이용할 수 있어요.</p>
            </Alert>
          ) : (
            <Alert variant="bad" title="오류가 발생했어요">
              {error}
            </Alert>
          )}
        </section>
      );
    }

    if (status === "success" && result) {
      if (result.items.length === 0) {
        return (
          <EmptyState
            illustration="search"
            title="조건에 맞는 장소를 찾지 못했어요"
            description="지역이나 조건을 바꿔서 다시 입력해 보세요."
          />
        );
      }
      return (
        <section ref={resultsRef} className="flex flex-col gap-5 animate-fade-in-up">
          <div className="flex flex-col items-start gap-3 sm:flex-row sm:items-center sm:justify-between">
            <h2 className="flex items-center gap-2.5 text-h3">
              <span className="grid size-8 place-items-center rounded-full bg-success text-on-type">
                <Check aria-hidden="true" className="size-4.5" />
              </span>
              일정이 완성됐어요!
            </h2>
            {"planId" in result && (
              <Button asChild variant="ghost" size="sm" className="w-full sm:w-auto">
                <Link href={result.workspace ? "/workspace" : "/library"}>
                  {result.workspace ? "커플 플랜으로 가기" : "보관함으로 가기"}
                </Link>
              </Button>
            )}
          </div>
          {"workspace" in result && result.workspace && (
            <Alert variant="info">
              이 일정은 <strong>{result.workspace.name}</strong> 커플 플랜에
              공유되었습니다.
            </Alert>
          )}
          {result.unsupportedHints.length > 0 && (
            <Alert variant="warn" title="아직 반영되지 않은 조건이 있어요">
              <ul className="mt-1 list-disc pl-5">
                {result.unsupportedHints.map((hint) => (
                  <li key={hint}>{hint}</li>
                ))}
              </ul>
            </Alert>
          )}

          <div className="order-first lg:order-none">
            <MapView
              items={result.items}
              polyline={result.polyline}
              selectedOrder={selectedOrder}
              onSelect={setSelectedOrder}
            />
          </div>

          <div className="grid gap-5 lg:grid-cols-[minmax(0,1fr)_22rem] lg:items-start">
            <div className="grid content-start gap-5 lg:sticky lg:top-20 lg:col-start-2 lg:row-start-1">
              <PlanSummaryCard
                summary={result.summary}
                totalDurationMin={result.totalDurationMin}
                count={result.items.length}
              />
              {"draftId" in result && (
                <Card className="hidden lg:block">
                  <SavePanel
                    saving={saveStatus === "saving"}
                    saveError={saveError}
                    hasWorkspace={!!workspace}
                    onSave={(scope) => void handleSave(scope)}
                  />
                </Card>
              )}
            </div>
            <div className="min-w-0 lg:col-start-1 lg:row-start-1">
              <h3 className="sr-only">일정 상세</h3>
              <ScheduleList
                items={result.items}
                selectedOrder={selectedOrder}
                onSelect={setSelectedOrder}
                onOpenPlace={setSelectedPlace}
              />
            </div>
          </div>
        </section>
      );
    }

    return (
      <EmptyState
        illustration="search"
        title="위에서 일정을 입력하면 여기에 결과가 나타나요"
        description="데이트 코스부터 당일치기 여행까지 AI가 설계해드려요"
      />
    );
  };

  return (
    <div className="overflow-x-clip">
      <PlaceMapDialog
        open={!!selectedPlace}
        item={selectedPlace}
        onOpenChange={(open) => {
          if (!open) setSelectedPlace(null);
        }}
      />
      <PageLayout className={isDraft && hasResultItems ? "pb-28 lg:pb-8" : undefined}>
        <div className="grid gap-6">
          <Card className="p-5 sm:p-8">
            <PlanInputForm
              key={`${draft}:${initialMode}`}
              onSubmit={(rawInput, mode) => {
                setSelectedOrder(null);
                void handleSubmit(rawInput, mode);
              }}
              loading={status === "loading"}
              initialRawInput={draft}
              initialMode={initialMode}
              compact={status !== "idle"}
            />
          </Card>
          <p role="status" aria-live="polite" className="sr-only">
            {announcement}
          </p>
          <div className="min-w-0 min-h-[300px]">{renderResultsPanel()}</div>
        </div>
      </PageLayout>

      {isDraft && hasResultItems && (
        <>
          <div className="fixed inset-x-0 bottom-[calc(57px+env(safe-area-inset-bottom,0px))] z-30 border-t-(length:--bw) border-border bg-surface px-4 py-3 lg:hidden">
            <div className="mx-auto flex max-w-6xl items-center justify-between gap-3">
              <p className="min-w-0 text-caption text-fg-muted">
                <b className="block text-body text-fg">저장하면 보관함에 추가돼요</b>
                저장 전에는 어디에도 추가되지 않아요
              </p>
              <Button type="button" className="shrink-0" onClick={() => setSaveSheetOpen(true)}>
                저장하기
              </Button>
            </div>
          </div>
          <BottomSheet
            open={saveSheetOpen}
            onOpenChange={setSaveSheetOpen}
            title="이 일정을 어디에 저장할까요?"
          >
            <SavePanel
              hideTitle
              saving={saveStatus === "saving"}
              saveError={saveError}
              hasWorkspace={!!workspace}
              onSave={(scope) => void handleSave(scope)}
            />
          </BottomSheet>
        </>
      )}
    </div>
  );
}

export default function PlanPage() {
  return (
    <Suspense fallback={null}>
      <PlanPageContent />
    </Suspense>
  );
}
