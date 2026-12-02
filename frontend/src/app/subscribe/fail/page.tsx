"use client";

import { Suspense } from "react";
import Link from "next/link";
import { useSearchParams } from "next/navigation";
import { Alert } from "@/components/ui/alert";
import { Button } from "@/components/ui/button";
import { Card } from "@/components/ui/card";
import { displayableTossCode, tossErrorMessage } from "@/lib/toss-errors";

function SubscribeFailContent() {
  const searchParams = useSearchParams();
  const rawCode = searchParams.get("code");
  const code = displayableTossCode(rawCode);

  return (
    <main id="main" className="bg-bg px-4 py-10">
      <div className="mx-auto max-w-xl">
        <Card className="grid gap-5">
          <div className="grid gap-1">
            <p className="text-caption font-bold text-danger">결제 실패</p>
            <h1 className="text-h3 font-extrabold">결제가 완료되지 않았습니다</h1>
          </div>
          <Alert variant="bad">
            <p>{tossErrorMessage(rawCode)}</p>
            {code && <p className="mt-1 text-fg-muted">code: {code}</p>}
          </Alert>
          <div className="flex flex-wrap gap-2">
            <Button asChild>
              <Link href="/subscribe">다시 시도</Link>
            </Button>
            <Button asChild variant="ghost">
              <Link href="/plan">일정으로 돌아가기</Link>
            </Button>
          </div>
        </Card>
      </div>
    </main>
  );
}

export default function SubscribeFailPage() {
  return (
    <Suspense fallback={null}>
      <SubscribeFailContent />
    </Suspense>
  );
}
