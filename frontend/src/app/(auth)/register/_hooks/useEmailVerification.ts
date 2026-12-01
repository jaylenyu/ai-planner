"use client";

import { useEffect, useRef, useState } from "react";
import { useForm } from "react-hook-form";
import { zodResolver } from "@hookform/resolvers/zod";
import { authApi } from "../../../../lib/api";
import {
  SESSION_KEY,
  STEP2_LOADING_MS,
  STEP2_SUCCESS_MS,
  codeSchema,
  emailSchema,
  type CodeForm,
  type EmailForm,
  type RegisterStep,
} from "../schemas";
import type { RegisterTimer } from "./useRegisterTimer";

interface Options {
  step: RegisterStep;
  setStep: (step: RegisterStep) => void;
  setError: (message: string) => void;
  timer: Pick<RegisterTimer, "startTimer" | "clearRegisterTimer" | "canResend">;
}

/**
 * 가입 1~2단계: 이메일 중복확인 -> 인증코드 요청(Turnstile) -> 코드 확인(6자리 자동 제출) -> 재전송.
 * 호출 순서와 상태 전이는 분리 전 register/page.tsx 와 같다.
 */
export function useEmailVerification({ step, setStep, setError, timer }: Options) {
  const { startTimer, clearRegisterTimer, canResend } = timer;
  const [email, setEmail] = useState("");
  const [captchaToken, setCaptchaToken] = useState("");
  const [captchaInstanceKey, setCaptchaInstanceKey] = useState(0);
  const [formLoading, setFormLoading] = useState(false);
  const [emailCheckLoading, setEmailCheckLoading] = useState(false);
  const [emailCheckMessage, setEmailCheckMessage] = useState("");
  const [emailChecked, setEmailChecked] = useState(false);
  const [checkedEmail, setCheckedEmail] = useState("");
  const [resendLoading, setResendLoading] = useState(false);
  const [codeSubmitState, setCodeSubmitState] = useState<
    "idle" | "loading" | "success"
  >("idle");
  const turnstileWidgetKey = `turnstile-${captchaInstanceKey}`;

  // ── Step 1 폼 ──────────────────────────────────────────────
  const emailForm = useForm<EmailForm>({ resolver: zodResolver(emailSchema) });
  const emailField = emailForm.register("email");

  const onCheckEmail = async () => {
    const isValid = await emailForm.trigger("email");
    if (!isValid) {
      setEmailChecked(false);
      setCheckedEmail("");
      setEmailCheckMessage("");
      return;
    }

    const nextEmail = emailForm.getValues("email").trim().toLowerCase();
    setEmailCheckLoading(true);
    setError("");
    setEmailCheckMessage("");

    try {
      const result = await authApi.checkEmail(nextEmail);
      if (!result.available) {
        setEmailChecked(false);
        setCheckedEmail("");
        setEmailCheckMessage(result.message);
        return;
      }
      setEmailChecked(true);
      setCheckedEmail(nextEmail);
      setEmailCheckMessage(result.message);
    } catch (err) {
      setEmailChecked(false);
      setCheckedEmail("");
      setEmailCheckMessage(
        err instanceof Error ? err.message : "이메일 중복확인 실패",
      );
    } finally {
      setEmailCheckLoading(false);
    }
  };

  const onStep1Submit = emailForm.handleSubmit(async (data) => {
    const normalizedEmail = data.email.trim().toLowerCase();
    if (!emailChecked || checkedEmail !== normalizedEmail) {
      setError("이메일 중복확인을 먼저 완료해주세요.");
      return;
    }
    if (!captchaToken) {
      setError("보안 인증을 완료해주세요.");
      return;
    }
    setFormLoading(true);
    setError("");
    try {
      await authApi.requestEmailCode(normalizedEmail, captchaToken);
      setEmail(normalizedEmail);
      const requestedAt = Date.now();
      sessionStorage.setItem(
        SESSION_KEY,
        JSON.stringify({
          savedEmail: normalizedEmail,
          savedStep: 2,
          requestedAt,
        }),
      );
      setStep(2);
      startTimer();
      setCaptchaToken("");
      setCaptchaInstanceKey((key) => key + 1);
    } catch (err) {
      setError(err instanceof Error ? err.message : "인증코드 전송 실패");
    } finally {
      setFormLoading(false);
    }
  });

  // 이메일 입력을 고치면 중복확인 결과를 무효화한다
  const onEmailChange = (e: React.ChangeEvent<HTMLInputElement>) => {
    emailField.onChange(e);
    setEmailChecked(false);
    setCheckedEmail("");
    setEmailCheckMessage("");
    setError("");
  };

  // ── Step 2 폼 ──────────────────────────────────────────────
  const codeForm = useForm<CodeForm>({ resolver: zodResolver(codeSchema) });
  const autoSubmitRef = useRef(false);
  const lastAutoSubmittedCodeRef = useRef("");
  const codeValue = codeForm.watch("code");

  const onStep2Submit = codeForm.handleSubmit(async (data) => {
    setCodeSubmitState("loading");
    setError("");
    const loadingStartedAt = Date.now();
    try {
      await authApi.verifyEmailCode(email, data.code);
      const loadingElapsed = Date.now() - loadingStartedAt;
      if (loadingElapsed < STEP2_LOADING_MS) {
        await new Promise((resolve) =>
          setTimeout(resolve, STEP2_LOADING_MS - loadingElapsed),
        );
      }
      sessionStorage.removeItem(SESSION_KEY);
      setCodeSubmitState("success");
      await new Promise((resolve) => setTimeout(resolve, STEP2_SUCCESS_MS));
      setStep(3);
    } catch (err) {
      setCodeSubmitState("idle");
      setError(err instanceof Error ? err.message : "인증 실패");
    }
  });

  useEffect(() => {
    if (step !== 2) {
      autoSubmitRef.current = false;
      setCodeSubmitState("idle");
      return;
    }
    if (
      codeValue?.length === 6 &&
      codeSubmitState === "idle" &&
      !autoSubmitRef.current &&
      lastAutoSubmittedCodeRef.current !== codeValue
    ) {
      lastAutoSubmittedCodeRef.current = codeValue;
      autoSubmitRef.current = true;
      void onStep2Submit().finally(() => {
        autoSubmitRef.current = false;
      });
    } else if ((codeValue?.length ?? 0) < 6) {
      autoSubmitRef.current = false;
      lastAutoSubmittedCodeRef.current = "";
      if (codeSubmitState !== "loading" && codeSubmitState !== "success") {
        setCodeSubmitState("idle");
      }
    }
  }, [codeValue, codeSubmitState, onStep2Submit, step]);

  const onResend = async () => {
    if (!canResend || !email) return;
    if (!captchaToken) {
      setError("보안 인증을 다시 완료해주세요.");
      return;
    }
    setResendLoading(true);
    setError("");
    try {
      await authApi.requestEmailCode(email, captchaToken);
      const requestedAt = Date.now();
      sessionStorage.setItem(
        SESSION_KEY,
        JSON.stringify({ savedEmail: email, savedStep: 2, requestedAt }),
      );
      startTimer();
      codeForm.reset();
      lastAutoSubmittedCodeRef.current = "";
      setCodeSubmitState("idle");
      setCaptchaToken("");
      setCaptchaInstanceKey((key) => key + 1);
    } catch (err) {
      setError(err instanceof Error ? err.message : "재전송 실패");
    } finally {
      setResendLoading(false);
    }
  };

  const goBackToEmailStep = () => {
    clearRegisterTimer();
    sessionStorage.removeItem(SESSION_KEY);
    codeForm.reset();
    autoSubmitRef.current = false;
    lastAutoSubmittedCodeRef.current = "";
    setStep(1);
    setError("");
    setFormLoading(false);
    setResendLoading(false);
    setCodeSubmitState("idle");
    setCaptchaToken("");
    setCaptchaInstanceKey((key) => key + 1);
    setEmailCheckLoading(false);
    setEmailChecked(false);
    setCheckedEmail("");
    setEmailCheckMessage("");
    emailForm.reset({ email });
  };

  /** 가입 흐름 전체 초기화 중 이 훅이 가진 부분. */
  const resetVerification = () => {
    emailForm.reset();
    codeForm.reset();
    autoSubmitRef.current = false;
    lastAutoSubmittedCodeRef.current = "";
    setEmail("");
    setCaptchaToken("");
    setCaptchaInstanceKey((key) => key + 1);
    setFormLoading(false);
    setEmailCheckLoading(false);
    setEmailCheckMessage("");
    setEmailChecked(false);
    setCheckedEmail("");
    setResendLoading(false);
    setCodeSubmitState("idle");
  };

  return {
    email,
    setEmail,
    setCaptchaToken,
    turnstileWidgetKey,
    formLoading,
    emailCheckLoading,
    emailCheckMessage,
    emailChecked,
    resendLoading,
    codeSubmitState,
    emailForm,
    emailField,
    codeForm,
    onCheckEmail,
    onStep1Submit,
    onEmailChange,
    onStep2Submit,
    onResend,
    goBackToEmailStep,
    resetVerification,
  };
}

export type EmailVerification = ReturnType<typeof useEmailVerification>;
