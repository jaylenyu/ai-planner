"use client";

import { useEffect, useState } from "react";
import { useRouter } from "next/navigation";
import { Button } from "@/components/ui/button";
import { EmptyState } from "@/components/ui/empty-state";

const REDIRECT_SECONDS = 5;

// 존재하지 않는 경로: 404 안내를 읽을 수 있게 보여 주고, 몇 초 뒤 메인(/)으로 보낸다.
// 로그인 상태면 / 가 기존 흐름대로 /dashboard 로 이어진다.
export default function NotFound() {
  const router = useRouter();
  const [remaining, setRemaining] = useState(REDIRECT_SECONDS);

  useEffect(() => {
    const timer = window.setInterval(() => {
      setRemaining((prev) => prev - 1);
    }, 1000);
    return () => window.clearInterval(timer);
  }, []);

  useEffect(() => {
    if (remaining <= 0) router.replace("/");
  }, [remaining, router]);

  return (
    <main id="main" className="mx-auto flex min-h-[60vh] w-full max-w-190 items-center justify-center px-4 py-12">
      <EmptyState
        illustration="search"
        title="페이지를 찾을 수 없습니다"
        description="주소가 바뀌었거나 삭제된 페이지예요. 입력한 주소를 다시 확인해 주세요."
        action={
          <div className="grid justify-items-center gap-3">
            {/* 읽는 문구는 고정하고, 숫자만 화면에 보여 준다(매초 낭독 방지) */}
            <p role="status" aria-live="polite" className="text-caption text-fg-muted">
              잠시 후 홈으로 이동합니다
              <span aria-hidden="true" className="tnum">
                {" "}
                ({Math.max(remaining, 0)}초)
              </span>
            </p>
            <Button type="button" onClick={() => router.replace("/")}>
              홈으로 지금 이동
            </Button>
          </div>
        }
      />
    </main>
  );
}
