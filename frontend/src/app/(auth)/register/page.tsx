"use client";

import { Suspense, useState, useEffect } from "react";
import Link from "next/link";
import { useSearchParams } from "next/navigation";
import { useForm } from "react-hook-form";
import { zodResolver } from "@hookform/resolvers/zod";
import { LegalPolicyDialog } from "@/components/legal/LegalPolicyDialog";
import { authLinkClass } from "@/components/auth/AuthShell";
import { authApi } from "../../../lib/api";
import { event } from "../../../lib/ga4";
import { useAuthStore } from "../../../stores/authStore";
import { CodeStep } from "./_components/CodeStep";
import { EmailStep } from "./_components/EmailStep";
import { NicknameStep } from "./_components/NicknameStep";
import { PasswordStep } from "./_components/PasswordStep";
import { RegisterProgress } from "./_components/RegisterProgress";
import { SuccessStep } from "./_components/SuccessStep";
import { useEmailVerification } from "./_hooks/useEmailVerification";
import { safeRedirectPath } from "@/lib/safe-redirect";
import { useRegisterTimer } from "./_hooks/useRegisterTimer";
import {
  CODE_TTL,
  RESEND_COOLDOWN,
  SESSION_KEY,
  nicknameSchema,
  passwordSchema,
  type NicknameForm,
  type PasswordForm,
  type RegisterStep,
} from "./schemas";

/**
 * 가입 흐름의 상태 머신. 1 이메일 -> 2 인증코드 -> 3 닉네임 -> 4 비밀번호+약관 -> 5 완료.
 * 1~2단계 로직은 useEmailVerification, 카운트다운은 useRegisterTimer 에 있고 각 단계 화면은 _components 에 있다.
 */
function RegisterPageContent() {
  const searchParams = useSearchParams();
  const [step, setStep] = useState<RegisterStep>(1);
  const [nickname, setNickname] = useState("");
  const [registeredAt, setRegisteredAt] = useState("");
  const [error, setError] = useState("");
  const [registering, setRegistering] = useState(false);
  const [openPolicy, setOpenPolicy] = useState<"terms" | "privacy" | null>(
    null,
  );
  const redirectPath = safeRedirectPath(searchParams.get("redirect"));

  const timer = useRegisterTimer();
  const { startTimer, clearRegisterTimer } = timer;
  const verification = useEmailVerification({ step, setStep, setError, timer });
  const { email, setEmail } = verification;

  // 새로고침 복원
  useEffect(() => {
    try {
      const saved = sessionStorage.getItem(SESSION_KEY);
      if (saved) {
        const { savedEmail, savedStep, requestedAt } = JSON.parse(saved);
        if (savedEmail && savedStep === 2) {
          const age = requestedAt
            ? Math.floor((Date.now() - requestedAt) / 1000)
            : 0;
          const remainingCode = Math.max(CODE_TTL - age, 0);
          const remainingResend = Math.max(RESEND_COOLDOWN - age, 0);
          if (remainingCode > 0) {
            setEmail(savedEmail);
            setStep(2);
            startTimer(remainingCode, remainingResend);
            return;
          }
        }
        sessionStorage.removeItem(SESSION_KEY);
      }
    } catch {
      // 무시
    }
  }, [startTimer, setEmail]);

  // ── Step 3 폼 ──────────────────────────────────────────────
  const nicknameForm = useForm<NicknameForm>({
    resolver: zodResolver(nicknameSchema),
  });

  const onStep3Submit = nicknameForm.handleSubmit((data) => {
    setNickname(data.nickname.trim());
    setError("");
    setStep(4);
  });

  // ── Step 4 폼 ──────────────────────────────────────────────
  const pwForm = useForm<PasswordForm>({
    resolver: zodResolver(passwordSchema),
  });

  const onStep4Submit = pwForm.handleSubmit(async (data) => {
    setRegistering(true);
    setError("");
    try {
      const res = await authApi.register(
        email,
        nickname,
        data.password,
        data.agreedTerms,
        data.agreedPrivacy,
      );
      useAuthStore.getState().setTokens(res.access_token, res.refresh_token);
      event("sign_up", { method: "email" });
      setRegisteredAt(
        new Date().toLocaleString("ko-KR", {
          year: "numeric",
          month: "2-digit",
          day: "2-digit",
          hour: "2-digit",
          minute: "2-digit",
          second: "2-digit",
          hour12: false,
        }),
      );
      setStep(5);
    } catch (err) {
      setError(err instanceof Error ? err.message : "회원가입 실패");
    } finally {
      setRegistering(false);
    }
  });

  const resetRegisterState = () => {
    clearRegisterTimer();
    sessionStorage.removeItem(SESSION_KEY);
    verification.resetVerification();
    nicknameForm.reset();
    pwForm.reset();
    setStep(1);
    setNickname("");
    setRegisteredAt("");
    setError("");
    setRegistering(false);
  };

  return (
    <>
      {step !== 5 && <RegisterProgress step={step} />}

      {step === 5 && (
        <SuccessStep
          email={email}
          nickname={nickname}
          registeredAt={registeredAt}
          redirectPath={redirectPath}
        />
      )}
      {step === 1 && <EmailStep v={verification} error={error} />}
      {step === 2 && <CodeStep v={verification} timer={timer} error={error} />}
      {step === 3 && (
        <NicknameStep form={nicknameForm} onSubmit={onStep3Submit} error={error} />
      )}
      {step === 4 && (
        <PasswordStep
          form={pwForm}
          onSubmit={onStep4Submit}
          error={error}
          loading={registering}
          onOpenPolicy={setOpenPolicy}
        />
      )}

      {step !== 5 && (
        <p className="mt-6 text-center text-[0.9375rem] text-fg-muted">
          이미 계정이 있으신가요?{" "}
          <Link
            href={`/login${redirectPath ? `?redirect=${encodeURIComponent(redirectPath)}` : ""}`}
            onClick={resetRegisterState}
            className={authLinkClass}
          >
            로그인
          </Link>
        </p>
      )}

      <LegalPolicyDialog
        open={openPolicy !== null}
        type={openPolicy}
        onOpenChange={(open) => {
          if (!open) {
            setOpenPolicy(null);
          }
        }}
      />
    </>
  );
}

export default function RegisterPage() {
  return (
    <Suspense fallback={null}>
      <RegisterPageContent />
    </Suspense>
  );
}
