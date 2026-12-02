'use client';

import { Suspense, useEffect, useState } from 'react';
import { useRouter, useSearchParams } from 'next/navigation';
import { Card } from '@/components/ui/card';
import { Skeleton } from '@/components/ui/skeleton';
import { Tabs, TabsContent, TabsList, TabsTrigger } from '@/components/ui/tabs';
import { useMe } from '@/hooks/useMe';
import { AccountSection } from './_components/AccountSection';
import { DangerZone } from './_components/DangerZone';
import { NotifySection } from './_components/NotifySection';
import { PasswordSection } from './_components/PasswordSection';
import { SettingsToast } from './_components/SettingsToast';
import { SocialSection, providerNames, type Provider } from './_components/SocialSection';
import { useSettingsToast } from './_hooks/useSettingsToast';

const TABS = [
  { value: 'account', label: '계정' },
  { value: 'security', label: '보안' },
  { value: 'notify', label: '알림' },
] as const;
type TabValue = (typeof TABS)[number]['value'];

const isTab = (v: string | null): v is TabValue => TABS.some((t) => t.value === v);

function SkeletonSection() {
  return (
    <Card aria-busy="true" className="grid gap-3">
      <span className="sr-only">불러오는 중</span>
      <Skeleton className="h-4 w-1/4" />
      <Skeleton className="h-3 w-2/3" />
      <Skeleton className="h-3 w-1/2" />
    </Card>
  );
}

function SettingsContent() {
  const router = useRouter();
  const searchParams = useSearchParams();
  const { data: me, isLoading: meLoading } = useMe();
  const { toast, showToast, clearToast } = useSettingsToast();

  // 소셜 연결 콜백(?linked / ?linkError)은 보안 탭으로 돌아온다. 그 외에는 ?tab= 으로 탭을 복원한다.
  const [tab, setTab] = useState<TabValue>(() => {
    if (searchParams.get('linked') || searchParams.get('linkError')) return 'security';
    const t = searchParams.get('tab');
    return isTab(t) ? t : 'account';
  });

  // Handle ?linked=provider or ?linkError=code query params
  useEffect(() => {
    const linked = searchParams.get('linked');
    const linkError = searchParams.get('linkError');
    if (linked) {
      const name = providerNames[linked as Provider] ?? linked;
      showToast(`${name} 계정이 연결되었습니다.`);
      router.replace('/settings', { scroll: false });
    } else if (linkError) {
      const msgs: Record<string, string> = {
        already_linked: '이미 다른 계정에 연결된 소셜 계정입니다.',
        token_expired: '연결 요청이 만료되었습니다. 다시 시도해주세요.',
        provider_mismatch: '요청한 소셜 계정과 일치하지 않습니다.',
      };
      showToast(msgs[linkError] ?? '소셜 연결 중 오류가 발생했습니다.', 'error');
      router.replace('/settings', { scroll: false });
    }
    // eslint-disable-next-line react-hooks/exhaustive-deps
  }, []);

  const onTabChange = (value: string) => {
    if (!isTab(value)) return;
    setTab(value);
    router.replace(`/settings?tab=${value}`, { scroll: false });
  };

  // 탭을 바꿔도 입력 중인 폼이 사라지지 않도록 모든 패널을 렌더하고 숨기기만 한다.
  const panel = 'mt-4 grid gap-4 data-[state=inactive]:hidden';

  return (
    <div data-density="compact" className="bg-bg">
      <main id="main" className="mx-auto max-w-2xl px-4 py-6 sm:px-6 sm:py-8">
        <h1 className="mb-4 text-h2 font-extrabold">설정</h1>

        <Tabs variant="underline" className="min-w-0" value={tab} onValueChange={onTabChange}>
          <TabsList aria-label="설정 구역">
            {TABS.map((t) => (
              <TabsTrigger key={t.value} value={t.value}>
                {t.label}
              </TabsTrigger>
            ))}
          </TabsList>

          <TabsContent value="account" forceMount className={panel}>
            {meLoading ? <SkeletonSection /> : <AccountSection me={me} showToast={showToast} />}
          </TabsContent>
          <TabsContent value="security" forceMount className={panel}>
            {meLoading ? (
              <>
                <SkeletonSection />
                <SkeletonSection />
              </>
            ) : (
              <>
                <PasswordSection me={me} showToast={showToast} />
                <SocialSection me={me} showToast={showToast} />
              </>
            )}
          </TabsContent>
          <TabsContent value="notify" forceMount className={panel}>
            {meLoading ? <SkeletonSection /> : <NotifySection me={me} showToast={showToast} />}
          </TabsContent>
        </Tabs>

        <div className="mt-8">
          <DangerZone me={me} showToast={showToast} />
        </div>
      </main>

      {toast && <SettingsToast message={toast.message} type={toast.type} onClose={clearToast} />}
    </div>
  );
}

export default function SettingsPage() {
  return (
    <Suspense fallback={null}>
      <SettingsContent />
    </Suspense>
  );
}
