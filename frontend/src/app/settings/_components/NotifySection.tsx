'use client';

import { useId } from 'react';
import { Card, CardTitle } from '@/components/ui/card';
import { Switch } from '@/components/ui/switch';
import { useInvalidateMe } from '@/hooks/useMe';
import { updateSettings, type MeResponse } from '@/lib/api';
import type { ShowToast } from '../_hooks/useSettingsToast';

type SettingKey = 'inAppNotificationsEnabled' | 'emailNotificationsEnabled';

function SwitchRow({
  label,
  description,
  checked,
  onCheckedChange,
}: {
  label: string;
  description: string;
  checked: boolean;
  onCheckedChange: (checked: boolean) => void;
}) {
  const id = useId();
  return (
    <div className="flex items-center justify-between gap-4 py-1">
      <div className="min-w-0">
        <p id={`${id}-label`} className="text-body font-bold">
          {label}
        </p>
        <p id={`${id}-desc`} className="text-caption text-fg-muted">
          {description}
        </p>
      </div>
      <Switch
        checked={checked}
        onCheckedChange={onCheckedChange}
        aria-labelledby={`${id}-label`}
        aria-describedby={`${id}-desc`}
      />
    </div>
  );
}

/** 인앱/이메일 알림 스위치. 누르면 바로 저장(PATCH /auth/settings)한다. */
export function NotifySection({ me, showToast }: { me: MeResponse | undefined; showToast: ShowToast }) {
  const invalidateMe = useInvalidateMe();

  const handleToggleSetting = async (key: SettingKey, value: boolean) => {
    try {
      await updateSettings({ [key]: value });
      void invalidateMe();
    } catch {
      showToast('설정 저장에 실패했습니다.', 'error');
    }
  };

  const inApp = me?.inAppNotificationsEnabled ?? true;
  const email = me?.emailNotificationsEnabled ?? true;

  return (
    <Card className="grid gap-3">
      <CardTitle>알림 설정</CardTitle>
      <div className="divide-y divide-border">
        <SwitchRow
          label="인앱 알림"
          description="앱 내 알림을 받습니다."
          checked={inApp}
          onCheckedChange={(v) => void handleToggleSetting('inAppNotificationsEnabled', v)}
        />
        <SwitchRow
          label="이메일 알림"
          description="이메일로 알림을 받습니다."
          checked={email}
          onCheckedChange={(v) => void handleToggleSetting('emailNotificationsEnabled', v)}
        />
      </div>
    </Card>
  );
}
