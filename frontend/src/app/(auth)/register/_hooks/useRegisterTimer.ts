"use client";

import { useCallback, useEffect, useRef, useState } from "react";
import { CODE_TTL, RESEND_COOLDOWN } from "../schemas";

/** 인증코드 유효 시간(3분)과 재전송 쿨다운(60초) 카운트다운. */
export function useRegisterTimer() {
  const [timeLeft, setTimeLeft] = useState(0);
  const [resendCooldown, setResendCooldown] = useState(0);
  const timerRef = useRef<NodeJS.Timeout | null>(null);
  const canResend = resendCooldown === 0;

  const startTimer = useCallback(
    (codeSeconds = CODE_TTL, resendSeconds = RESEND_COOLDOWN) => {
      if (timerRef.current) {
        clearInterval(timerRef.current);
        timerRef.current = null;
      }
      setTimeLeft(codeSeconds);
      setResendCooldown(resendSeconds);

      if (codeSeconds <= 0 && resendSeconds <= 0) return;

      timerRef.current = setInterval(() => {
        setTimeLeft((t) => (t <= 1 ? 0 : t - 1));
        setResendCooldown((cooldown) => (cooldown <= 1 ? 0 : cooldown - 1));
      }, 1000);
    },
    [],
  );

  const clearRegisterTimer = () => {
    if (timerRef.current) {
      clearInterval(timerRef.current);
      timerRef.current = null;
    }
    setTimeLeft(0);
    setResendCooldown(0);
  };

  useEffect(() => {
    if (timeLeft === 0 && resendCooldown === 0 && timerRef.current) {
      clearInterval(timerRef.current);
      timerRef.current = null;
    }
  }, [timeLeft, resendCooldown]);

  useEffect(() => {
    return () => {
      if (timerRef.current) {
        clearInterval(timerRef.current);
        timerRef.current = null;
      }
    };
  }, []);

  return { timeLeft, resendCooldown, canResend, startTimer, clearRegisterTimer };
}

export type RegisterTimer = ReturnType<typeof useRegisterTimer>;
