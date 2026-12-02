'use client';

import { useEffect, useState } from 'react';
import { Dialog } from '@/components/ui/dialog';
import { Button } from '@/components/ui/button';
import { Chip } from '@/components/ui/badge';
import { Field, Input } from '@/components/ui/field';
import { PLAN_ITEM_TYPES } from '@/components/ui/type-icon';
import type { PlanItem } from '@/lib/types';

interface EditItemDialogProps {
  open: boolean;
  item: PlanItem | null;
  onOpenChange: (open: boolean) => void;
  onSave: (next: Partial<PlanItem>) => Promise<void> | void;
}

export function EditItemDialog({
  open,
  item,
  onOpenChange,
  onSave,
}: EditItemDialogProps) {
  const [form, setForm] = useState({
    name: '',
    type: 'activity' as PlanItem['type'],
    time: '',
    address: '',
  });
  const [saving, setSaving] = useState(false);

  useEffect(() => {
    if (!item) return;
    setForm({
      name: item.name,
      type: item.type,
      time: item.time,
      address: item.address,
    });
  }, [item]);

  return (
    <Dialog
      open={open}
      onOpenChange={onOpenChange}
      title="장소 수정"
      description="이름, 유형, 시간, 주소를 수정할 수 있습니다."
      footer={
        <>
          <Button type="button" variant="ghost" onClick={() => onOpenChange(false)}>
            취소
          </Button>
          <Button
            type="button"
            loading={saving}
            onClick={async () => {
              if (!item) return;
              setSaving(true);
              try {
                await onSave(form);
                onOpenChange(false);
              } finally {
                setSaving(false);
              }
            }}
          >
            저장
          </Button>
        </>
      }
    >
      <div className="grid gap-4">
        <Field label="장소 이름">
          <Input
            value={form.name}
            onChange={(e) => setForm((prev) => ({ ...prev, name: e.target.value }))}
            placeholder="장소 이름"
          />
        </Field>
        <fieldset className="min-w-0">
          <legend className="mb-1.5 text-[0.9375rem] font-bold">유형</legend>
          <div className="flex flex-wrap gap-2">
            {PLAN_ITEM_TYPES.map((t) => (
              <Chip key={t} type={t} pressed={form.type === t} onClick={() => setForm((prev) => ({ ...prev, type: t }))} />
            ))}
          </div>
        </fieldset>
        <Field label="시간">
          <Input
            value={form.time}
            onChange={(e) => setForm((prev) => ({ ...prev, time: e.target.value }))}
            placeholder="12:00 - 13:30"
          />
        </Field>
        <Field label="주소">
          <Input
            value={form.address}
            onChange={(e) => setForm((prev) => ({ ...prev, address: e.target.value }))}
            placeholder="주소"
          />
        </Field>
      </div>
    </Dialog>
  );
}
