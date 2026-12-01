'use client';

import { useMemo } from 'react';
import { ExternalLink, MapPin } from 'lucide-react';
import { Dialog } from '@/components/ui/dialog';
import { Button } from '@/components/ui/button';
import { Chip } from '@/components/ui/badge';
import type { PlanItemType } from '@/components/ui/type-icon';
import { PlanItem } from '@/lib/types';

interface PlaceMapDialogProps {
  open: boolean;
  onOpenChange: (open: boolean) => void;
  item: PlanItem | null;
}

function buildNaverSearch(item: PlanItem): { url: string; query: string } | null {
  const query = [item.name, item.address].filter(Boolean).join(' ').trim();
  if (!query) return null;

  return {
    query,
    url: `https://map.naver.com/v5/search/${encodeURIComponent(query)}`,
  };
}

export function PlaceMapDialog({ open, onOpenChange, item }: PlaceMapDialogProps) {
  const search = useMemo(() => {
    if (!item) return null;
    return buildNaverSearch(item);
  }, [item]);

  return (
    <Dialog
      open={open}
      onOpenChange={onOpenChange}
      title={item?.name ?? '장소 보기'}
      description="네이버 지도 검색으로 바로 확인할 수 있습니다."
      footer={
        item ? (
          search ? (
            <Button asChild>
              <a href={search.url} target="_blank" rel="noopener noreferrer external">
                <ExternalLink aria-hidden="true" className="size-4" />
                네이버 지도 열기
              </a>
            </Button>
          ) : (
            <Button type="button" variant="ghost" disabled>
              <ExternalLink aria-hidden="true" className="size-4" />
              결과 없음
            </Button>
          )
        ) : undefined
      }
    >
      {item ? (
        <div className="grid gap-2 rounded-md border-(length:--bw) border-border bg-surface-2 p-4">
          <div className="flex flex-wrap items-center gap-2">
            <Chip type={item.type as PlanItemType} />
            <span className="tnum text-caption font-bold text-fg-muted">{item.time}</span>
          </div>
          <div className="flex items-start gap-2 text-body text-fg-muted">
            <MapPin aria-hidden="true" className="mt-0.5 size-4 shrink-0" />
            <span>{item.address || '주소 정보 없음'}</span>
          </div>
        </div>
      ) : null}
    </Dialog>
  );
}
