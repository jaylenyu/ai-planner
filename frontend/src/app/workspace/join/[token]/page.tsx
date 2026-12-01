'use client';

import { useEffect, useState } from 'react';
import Link from 'next/link';
import { useParams, useRouter } from 'next/navigation';
import { Alert } from '@/components/ui/alert';
import { Button } from '@/components/ui/button';
import { Card } from '@/components/ui/card';
import { Spinner } from '@/components/ui/spinner';
import { workspaceApi } from '@/lib/api';
import { getToken } from '@/lib/auth';

export default function WorkspaceJoinPage() {
  const params = useParams<{ token: string }>();
  const router = useRouter();
  const [loading, setLoading] = useState(true);
  const [error, setError] = useState<string | null>(null);

  useEffect(() => {
    if (!params.token) return;
    if (!getToken()) {
      router.replace(`/login?redirect=/workspace/join/${params.token}`);
      return;
    }

    let mounted = true;
    async function join() {
      try {
        await workspaceApi.join(params.token);
        if (!mounted) return;
        router.replace('/workspace');
      } catch (err) {
        if (!mounted) return;
        setError(err instanceof Error ? err.message : '커플 플랜 참여에 실패했습니다.');
        setLoading(false);
      }
    }

    void join();
    return () => {
      mounted = false;
    };
  }, [params.token, router]);

  return (
    <main id="main" className="min-h-screen bg-bg px-4 py-10">
      <div className="mx-auto max-w-xl">
        <Card className="grid gap-5">
          <div className="grid gap-1">
            <p className="text-caption font-bold text-brand-700">초대 수락</p>
            <h1 className="text-h3 font-extrabold">
              {error ? '커플 플랜에 참여하지 못했습니다' : '커플 플랜에 참여하는 중입니다'}
            </h1>
          </div>
          {loading && (
            <p role="status" className="flex items-center gap-2 text-body text-fg-muted">
              <Spinner aria-hidden="true" />
              초대를 확인하는 중...
            </p>
          )}
          {error && <Alert variant="bad">{error}</Alert>}
          <div className="flex flex-wrap gap-2">
            <Button asChild variant="ghost">
              <Link href="/workspace">커플 플랜으로 이동</Link>
            </Button>
            <Button asChild variant="ghost">
              <Link href="/plan">일정으로 이동</Link>
            </Button>
          </div>
        </Card>
      </div>
    </main>
  );
}
