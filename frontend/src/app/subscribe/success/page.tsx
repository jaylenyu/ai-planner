"use client";

import { Suspense, useEffect, useRef, useState } from "react";
import Link from "next/link";
import { useRouter, useSearchParams } from "next/navigation";
import confetti from "canvas-confetti";
import { CircleCheck } from "lucide-react";
import { Alert } from "@/components/ui/alert";
import { Button } from "@/components/ui/button";
import { Card } from "@/components/ui/card";
import { Spinner } from "@/components/ui/spinner";
import { billingApi } from "@/lib/api";
import { event } from "@/lib/ga4";
import type { SubscriptionStatus, SubscriptionStatusResponse } from "@/lib/types";

const STATUS_LABEL: Record<SubscriptionStatus, string> = {
  active: "구독 중",
  grace: "유예 기간",
  cancelled: "취소됨",
  expired: "만료",
  inactive: "비활성",
};

function SuccessContent() {
  const router = useRouter();
  const searchParams = useSearchParams();
  const [status, setStatus] = useState<SubscriptionStatusResponse | null>(null);
  const [error, setError] = useState<string | null>(null);
  const [loading, setLoading] = useState(true);
  const confettiFiredRef = useRef(false);

  useEffect(() => {
    let mounted = true;

    async function confirm() {
      try {
        const paymentKey = searchParams.get("paymentKey");
        const orderId = searchParams.get("orderId");
        const amount = searchParams.get("amount");

        if (!paymentKey || !orderId || !amount) {
          throw new Error("결제 확인 정보가 부족합니다.");
        }

        const response = await billingApi.confirm({
          paymentKey,
          orderId,
          amount: Number(amount),
        });

        if (!mounted) return;
        setStatus(response);
        event("purchase", {
          currency: "KRW",
          transaction_id: orderId,
          value: Number(amount),
        });
      } catch (err) {
        if (!mounted) return;
        setError(
          err instanceof Error ? err.message : "결제 확인에 실패했습니다.",
        );
      } finally {
        if (mounted) setLoading(false);
      }
    }

    void confirm();

    return () => {
      mounted = false;
    };
  }, [searchParams]);

  useEffect(() => {
    if (!status || confettiFiredRef.current) return;
    confettiFiredRef.current = true;
    // 움직임 줄이기를 켠 사용자에게는 보여주지 않는다
    if (window.matchMedia("(prefers-reduced-motion: reduce)").matches) return;
    // 팔레트 토큰에서 읽어 라이트/다크 모두 맞춘다 (canvas-confetti 는 CSS 변수를 못 읽는다)
    const styles = getComputedStyle(document.documentElement);
    const colors = ["--brand-300", "--brand-500", "--accent", "--brand-200"]
      .map((name) => styles.getPropertyValue(name).trim())
      .filter(Boolean);
    void confetti({
      particleCount: 140,
      spread: 82,
      startVelocity: 36,
      origin: { y: 0.65 },
      colors,
    });
  }, [status]);

  const amountParam = searchParams.get("amount");
  const title = status
    ? "결제가 완료되었습니다"
    : error
      ? "결제를 확인하지 못했습니다"
      : "구독을 확인하는 중입니다";

  return (
    <main id="main" className="bg-bg px-4 py-10">
      <div className="mx-auto max-w-xl">
        <Card className="grid gap-5">
          <div className="grid gap-1">
            <p className="text-caption font-bold text-brand-700">결제 처리</p>
            <h1 className="flex items-center gap-2 text-h3 font-extrabold">
              {status ? <CircleCheck aria-hidden="true" className="size-6 shrink-0 text-success" /> : null}
              {title}
            </h1>
          </div>
          {loading && (
            <p role="status" className="flex items-center gap-2 text-body text-fg-muted">
              <Spinner aria-hidden="true" />
              승인 확인 중...
            </p>
          )}
          {error && <Alert variant="bad">{error}</Alert>}
          {status && (
            <dl className="grid gap-2 rounded-md border-(length:--bw) border-border bg-surface-2 p-4 text-body">
              <div className="flex justify-between gap-4">
                <dt className="text-fg-muted">현재 상태</dt>
                <dd className="font-bold">
                  {STATUS_LABEL[status.subscription.status] ?? status.subscription.status}
                </dd>
              </div>
              {amountParam && (
                <div className="flex justify-between gap-4">
                  <dt className="text-fg-muted">결제 금액</dt>
                  <dd className="tnum font-bold">{Number(amountParam).toLocaleString("ko-KR")}원</dd>
                </div>
              )}
              <div className="flex justify-between gap-4">
                <dt className="text-fg-muted">종료 예정일</dt>
                <dd className="tnum font-bold">
                  {status.subscription.currentPeriodEnd
                    ? new Date(
                        status.subscription.currentPeriodEnd,
                      ).toLocaleString("ko-KR")
                    : "-"}
                </dd>
              </div>
            </dl>
          )}

          <div className="flex flex-wrap gap-2">
            <Button asChild>
              <Link href="/plan">일정으로 돌아가기</Link>
            </Button>
            <Button
              type="button"
              variant="ghost"
              onClick={() => router.replace("/subscribe")}
            >
              다시 보기
            </Button>
          </div>
        </Card>
      </div>
    </main>
  );
}

export default function SubscribeSuccessPage() {
  return (
    <Suspense fallback={null}>
      <SuccessContent />
    </Suspense>
  );
}
