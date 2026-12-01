"use client";

import { Suspense, useCallback, useEffect, useMemo, useState } from "react";
import { useRouter, useSearchParams } from "next/navigation";
import { Check } from "lucide-react";
import { Alert } from "@/components/ui/alert";
import { Button } from "@/components/ui/button";
import { Card } from "@/components/ui/card";
import { Skeleton } from "@/components/ui/skeleton";
import { TossPaymentWidget } from "@/components/payment/TossPaymentWidget";
import {
  CancelSubscriptionDialogs,
  useSubscriptionActions,
} from "@/components/subscription/CancelSubscription";
import { formatDate, subscriptionView } from "@/components/subscription/labels";
import { MONTHLY_AMOUNT } from "@/config/billing";
import { billingApi } from "@/lib/api";
import { useSubscriptionStatus } from "@/hooks/useSubscriptionStatus";
import type {
  PaymentPrepareResponse,
} from "@/lib/types";
import { getToken } from "@/lib/auth";

const FEATURES = [
  "공유 일정 열람과 편집",
  "일정에 메모 추가",
  "항목 수정, 추가, 삭제",
  "무료 기능인 보관함, 카테고리, 지도 검색 유지",
];

function SubscribePageContent() {
  const router = useRouter();
  const searchParams = useSearchParams();
  const { status, loading, error: statusError, refetch } = useSubscriptionStatus();
  const [prepare, setPrepare] = useState<PaymentPrepareResponse | null>(null);
  const [preparing, setPreparing] = useState(false);
  const [pageError, setPageError] = useState<string | null>(null);
  const [widgetError, setWidgetError] = useState<string | null>(null);
  const [autoOpenAfterFail, setAutoOpenAfterFail] = useState(false);
  const actions = useSubscriptionActions(status, refetch);

  useEffect(() => {
    if (!getToken()) {
      router.replace("/login?redirect=/subscribe");
    }
  }, [router]);

  const clientKey = process.env.NEXT_PUBLIC_TOSS_CLIENT_KEY ?? "";
  const redirectedPaymentError = useMemo(() => {
    const hasFailFlag =
      searchParams.get("paymentError") === "1" ||
      Boolean(searchParams.get("message")) ||
      Boolean(searchParams.get("code"));

    if (!hasFailFlag) return null;

    const message =
      searchParams.get("message") ??
      "결제가 완료되지 않았습니다. 다른 결제 수단을 선택해 다시 시도해주세요.";

    return message;
  }, [searchParams]);

  const currentState = useMemo(
    () => status?.subscription.status ?? "inactive",
    [status],
  );
  const view = subscriptionView(status);

  const preparePayment = useCallback(async () => {
    try {
      setPreparing(true);
      setPageError(null);
      const next = await billingApi.prepare();
      setPrepare(next);
    } catch (err) {
      setPageError(
        err instanceof Error ? err.message : "결제 준비에 실패했습니다.",
      );
    } finally {
      setPreparing(false);
    }
  }, []);

  useEffect(() => {
    if (!redirectedPaymentError) return;

    setWidgetError(redirectedPaymentError);
    setAutoOpenAfterFail(true);
    router.replace("/subscribe", { scroll: false });
  }, [redirectedPaymentError, router]);

  useEffect(() => {
    if (!autoOpenAfterFail || prepare || preparing || !clientKey) return;

    void preparePayment();
    setAutoOpenAfterFail(false);
  }, [autoOpenAfterFail, clientKey, prepare, preparePayment, preparing]);

  const monthly = (status?.monthlyAmount ?? MONTHLY_AMOUNT).toLocaleString("ko-KR");

  return (
    <div className="bg-bg">
      <main id="main" className="mx-auto max-w-xl px-4 py-6 sm:px-6 sm:py-10">
        <div className="grid gap-6">
          <header className="grid gap-2">
            <p className="text-caption font-bold text-brand-700">유료 플랜</p>
            <h1 className="text-h2 font-extrabold">커플 공유 일정</h1>
            <p className="tnum text-body-lg font-extrabold">
              월 {monthly}원
            </p>
            <p className="text-body text-fg-muted">
              한 명이 결제하면 상대를 초대해 일정 공유, 메모, 수정, 삭제
              기능을 함께 쓸 수 있습니다.
            </p>
          </header>

          <Card className="grid gap-4">
            {loading && (
              <div role="status" className="grid gap-2">
                <span className="sr-only">구독 상태를 확인하는 중...</span>
                <Skeleton className="h-4 w-1/2" />
                <Skeleton className="h-4 w-1/3" />
              </div>
            )}
            {statusError && !pageError && !widgetError && (
              <Alert variant="bad">{statusError}</Alert>
            )}
            {pageError && <Alert variant="bad">{pageError}</Alert>}

            {view === "cancelled" && status ? (
              <>
                <Alert variant="warn" title="구독 취소됨">
                  {status.subscription.currentPeriodEnd && (
                    <p className="mt-1">
                      <span className="tnum">{formatDate(status.subscription.currentPeriodEnd)}</span>까지 이용 가능합니다.
                    </p>
                  )}
                </Alert>
                <Button
                  type="button"
                  className="justify-self-start"
                  loading={actions.resubscribeLoading}
                  onClick={() => void actions.handleResubscribe()}
                >
                  다시 구독하기
                </Button>
              </>
            ) : status?.hasAccess ? (
              <>
                <Alert variant="ok" title="구독 중">
                  {status.subscription.currentPeriodEnd && (
                    <p className="mt-1">
                      다음 결제일: <span className="tnum">{formatDate(status.subscription.currentPeriodEnd)}</span>
                    </p>
                  )}
                  <p className="tnum mt-1">
                    월 {status.monthlyAmount.toLocaleString()}원
                  </p>
                </Alert>

                {currentState === "grace" && status.subscription.graceEndsAt && (
                  <Alert variant="warn" title="유예 기간">
                    결제에 실패하여 유예 기간 중입니다.{" "}
                    {formatDate(status.subscription.graceEndsAt)}까지 서비스를 이용할 수 있습니다.
                  </Alert>
                )}

                <Button
                  type="button"
                  variant="ghost"
                  className="justify-self-start"
                  onClick={() => actions.setCancelOpen(true)}
                >
                  구독 취소
                </Button>
              </>
            ) : (
              <>
                {status && (
                  <Alert variant="neutral" title="구독 전">
                    <p>아직 유료 기능이 비활성 상태입니다.</p>
                    {status.subscription.currentPeriodEnd && (
                      <p className="mt-1 text-fg-muted">
                        마지막 구독일: <span className="tnum">{formatDate(status.subscription.currentPeriodEnd)}</span>
                      </p>
                    )}
                    <p className="tnum mt-1 text-fg-muted">
                      월 구독료: {status.monthlyAmount.toLocaleString()}원
                    </p>
                  </Alert>
                )}

                {!clientKey && (
                  <Alert variant="warn">
                    NEXT_PUBLIC_TOSS_CLIENT_KEY가 설정되어 있지 않습니다.
                  </Alert>
                )}

                {!prepare && clientKey && (
                  <Button
                    type="button"
                    size="lg"
                    className="w-full"
                    loading={preparing}
                    onClick={() => void preparePayment()}
                  >
                    최초 결제하기
                  </Button>
                )}

                {prepare && clientKey && (
                  <TossPaymentWidget
                    clientKey={clientKey}
                    customerKey={prepare.customerKey}
                    amount={prepare.payment.amount}
                    orderId={prepare.orderId}
                    orderName={prepare.orderName}
                    externalError={widgetError}
                    onExternalErrorClear={() => setWidgetError(null)}
                  />
                )}
              </>
            )}
          </Card>

          <Card className="grid gap-3">
            <h2 className="text-body font-extrabold">
              {status?.hasAccess ? "이용 중인 기능" : "포함 기능"}
            </h2>
            <ul className="grid gap-2 text-body">
              {FEATURES.map((f) => (
                <li key={f} className="flex items-start gap-2.5">
                  <Check aria-hidden="true" className="mt-0.5 size-5 shrink-0 text-success" />
                  <span>{f}</span>
                </li>
              ))}
            </ul>
          </Card>
        </div>
      </main>

      <CancelSubscriptionDialogs actions={actions} />
    </div>
  );
}

export default function SubscribePage() {
  return (
    <Suspense fallback={null}>
      <SubscribePageContent />
    </Suspense>
  );
}
