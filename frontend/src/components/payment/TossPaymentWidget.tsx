"use client";

import { useEffect, useRef, useState, type ReactNode } from "react";
import { CreditCard, Landmark, Smartphone } from "lucide-react";
import { Alert } from "@/components/ui/alert";
import { Button } from "@/components/ui/button";
import { RadioCardGroup } from "@/components/ui/radio-card";

interface TossPaymentInstance {
  requestPayment: (options: {
    method: "CARD" | "TRANSFER" | "MOBILE_PHONE";
    amount: { value: number; currency: "KRW" };
    orderId: string;
    orderName: string;
    customerName?: string;
    customerEmail?: string;
    successUrl: string;
    failUrl: string;
    card?: {
      flowMode?: "DEFAULT" | "DIRECT";
    };
  }) => Promise<void>;
}

type PaymentMethod =
  | { method: "CARD"; card?: { flowMode?: "DEFAULT" | "DIRECT" } }
  | { method: "TRANSFER" }
  | { method: "MOBILE_PHONE" };

type MethodKey = "CARD" | "TRANSFER" | "MOBILE_PHONE";

const PAYMENT_METHODS: {
  key: MethodKey;
  label: string;
  icon: ReactNode;
  config: PaymentMethod;
}[] = [
  {
    key: "CARD",
    label: "카드",
    icon: <CreditCard aria-hidden="true" className="size-5" />,
    config: { method: "CARD" },
  },
  {
    key: "TRANSFER",
    label: "토스 계좌이체",
    icon: <Landmark aria-hidden="true" className="size-5" />,
    config: { method: "TRANSFER" },
  },
  {
    key: "MOBILE_PHONE",
    label: "휴대폰",
    icon: <Smartphone aria-hidden="true" className="size-5" />,
    config: { method: "MOBILE_PHONE" },
  },
];

const SCRIPT_ID = "tosspayments-sdk";

function loadTossScript(): Promise<void> {
  return new Promise((resolve, reject) => {
    if (typeof window === "undefined") return resolve();
    const tossFactory = (
      window as Window & {
        TossPayments?: unknown;
      }
    ).TossPayments as
      | undefined
      | ((clientKey: string) => {
          payment: (options: { customerKey: string }) => TossPaymentInstance;
        });
    if (tossFactory) return resolve();

    const existing = document.getElementById(
      SCRIPT_ID,
    ) as HTMLScriptElement | null;
    if (existing) {
      existing.addEventListener("load", () => resolve(), { once: true });
      existing.addEventListener(
        "error",
        () => reject(new Error("Toss SDK 로드 실패")),
        { once: true },
      );
      return;
    }

    const script = document.createElement("script");
    script.id = SCRIPT_ID;
    script.src = "https://js.tosspayments.com/v2/standard";
    script.async = true;
    script.onload = () => resolve();
    script.onerror = () => reject(new Error("Toss SDK 로드 실패"));
    document.body.appendChild(script);
  });
}

type Props = {
  clientKey: string;
  customerKey: string;
  amount: number;
  orderId: string;
  orderName: string;
  externalError?: string | null;
  onExternalErrorClear?: () => void;
};

export function TossPaymentWidget({
  clientKey,
  customerKey,
  amount,
  orderId,
  orderName,
  externalError,
  onExternalErrorClear,
}: Props) {
  const [ready, setReady] = useState(false);
  const [error, setError] = useState<string | null>(null);
  const [paying, setPaying] = useState(false);
  const [method, setMethod] = useState<MethodKey>("CARD");
  const paymentRef = useRef<TossPaymentInstance | null>(null);

  useEffect(() => {
    let mounted = true;
    loadTossScript()
      .then(() => {
        const tossFactory = (
          window as Window & {
            TossPayments?: unknown;
          }
        ).TossPayments as
          | undefined
          | ((clientKey: string) => {
              payment: (options: {
                customerKey: string;
              }) => TossPaymentInstance;
            });
        if (!mounted || !tossFactory) return;
        const tossPayments = tossFactory(clientKey);
        paymentRef.current = tossPayments.payment({ customerKey });
        if (mounted) setReady(true);
      })
      .catch((err: unknown) => {
        if (mounted)
          setError(err instanceof Error ? err.message : "SDK 로드 실패");
      });
    return () => {
      mounted = false;
    };
  }, [clientKey, customerKey]);

  useEffect(() => {
    if (externalError) {
      setError(externalError);
    }
  }, [externalError]);

  const handlePay = async () => {
    if (!paymentRef.current) return;
    const selected = PAYMENT_METHODS.find((m) => m.key === method);
    if (!selected) return;
    try {
      setPaying(true);
      setError(null);
      await paymentRef.current.requestPayment({
        ...selected.config,
        amount: { value: amount, currency: "KRW" },
        orderId,
        orderName,
        successUrl: `${window.location.origin}/subscribe/success`,
        failUrl: `${window.location.origin}/subscribe?paymentError=1`,
      });
    } catch (err) {
      setError(
        err instanceof Error ? err.message : "결제를 시작하지 못했습니다.",
      );
    } finally {
      setPaying(false);
    }
  };

  return (
    <div className="grid gap-4">
      {/* 결제 수단 선택 */}
      <RadioCardGroup
        legend="결제 수단"
        name="payment-method"
        columns={1}
        value={method}
        onValueChange={(v) => {
          setMethod(v as MethodKey);
          setError(null);
          onExternalErrorClear?.();
        }}
        options={PAYMENT_METHODS.map((m) => ({ value: m.key, label: m.label, icon: m.icon }))}
      />

      {/* 금액 */}
      <div className="flex items-center justify-between rounded-md border-(length:--bw) border-border bg-surface-2 px-4 py-3 text-body">
        <span className="text-fg-muted">월 구독료</span>
        <span className="tnum font-extrabold">{amount.toLocaleString()}원</span>
      </div>

      {error && <Alert variant="bad">{error}</Alert>}

      <Button
        type="button"
        size="lg"
        className="w-full"
        disabled={!ready || paying}
        onClick={() => void handlePay()}
      >
        {paying
          ? "결제 중..."
          : !ready
            ? "준비 중..."
            : `${PAYMENT_METHODS.find((m) => m.key === method)?.label}로 결제하기`}
      </Button>
    </div>
  );
}
