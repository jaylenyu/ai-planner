"use client";

import { Clock3, ExternalLink, MapPin } from "lucide-react";
import { Badge } from "@/components/ui/badge";
import { Button } from "@/components/ui/button";
import { Card } from "@/components/ui/card";
import { Timeline, TimelineHop, TimelineStop } from "@/components/ui/timeline";
import type { PlanItemType } from "@/components/ui/type-icon";
import type { PlanItem } from "../../lib/types";

interface ScheduleListProps {
  items: PlanItem[];
  selectedOrder?: number | null;
  /** 카드를 누르면 지도와 같은 선택 상태를 바꾼다. */
  onSelect?: (order: number | null) => void;
  onOpenPlace?: (item: PlanItem) => void;
  /** 주면 카드 아래 동작 영역을 직접 그린다(상세 화면의 수정/삭제). onOpenPlace 보다 우선한다. */
  renderActions?: (item: PlanItem) => React.ReactNode;
  /** 목록이 새로 나타날 때 카드를 순서대로 등장시킨다(일정 생성 결과 화면). */
  staggerIn?: boolean;
}

const SOURCE_LABEL: Record<NonNullable<PlanItem["source"]>, string> = {
  naver: "네이버",
  kakao: "카카오",
  ai: "AI",
};

const RANGE = /^\s*(\d{1,2}:\d{2})\s*[-~–]\s*(\d{1,2}:\d{2})\s*$/;

/** "13:00 - 14:20" 이면 시작/끝으로 나눈다. 다른 형식이면 문자열 그대로 둔다. */
function renderTime(time: string) {
  const m = RANGE.exec(time);
  if (!m) return time;
  return (
    <>
      {m[1]}
      <span className="block text-caption font-semibold text-fg-muted">~{m[2]}</span>
    </>
  );
}

/** 1km 미만은 m, 10km 이상은 소수점 없이, 그 사이는 소수 한 자리. */
function formatDistanceKm(distanceKm: number): string {
  if (distanceKm < 1) return `${Math.round(distanceKm * 1000)}m`;
  if (distanceKm >= 10) return `${Math.round(distanceKm)}km`;
  return `${distanceKm.toFixed(1)}km`;
}

export function PlanSummaryCard({
  summary,
  totalDurationMin,
  count,
  className,
}: {
  summary: string;
  totalDurationMin: number;
  count: number;
  className?: string;
}) {
  const hours = Math.floor(totalDurationMin / 60);
  const minutes = totalDurationMin % 60;
  return (
    <Card className={className}>
      <p className="text-[1.0625rem] leading-relaxed font-extrabold text-balance">{summary}</p>
      <div className="mt-3 flex flex-wrap items-center gap-2">
        <Badge variant="neutral" icon={Clock3}>
          총 {hours > 0 ? `${hours}시간 ` : ""}
          {minutes > 0 ? `${minutes}분` : ""}
        </Badge>
        <Badge variant="neutral" icon={MapPin}>
          {count}개 장소
        </Badge>
      </div>
    </Card>
  );
}

export function ScheduleList({ items, selectedOrder, onSelect, onOpenPlace, renderActions, staggerIn }: ScheduleListProps) {
  return (
    <Timeline aria-label="일정 목록" className="min-w-0">
      {items.flatMap((item, idx) => {
        const rows = [];
        // hop 과 stop 이 한 줄에 하나씩 번갈아 나오므로 등장 순번은 idx*2 부터 센다.
        const enter = (n: 0 | 1) => (staggerIn ? idx * 2 + n : undefined);
        if (idx > 0 && item.distanceFromPrev !== undefined && item.distanceFromPrev > 0) {
          rows.push(
            <TimelineHop key={`hop-${item.order}`} enterIndex={enter(0)}>이전 장소에서 {formatDistanceKm(item.distanceFromPrev)}</TimelineHop>,
          );
        }
        rows.push(
          <TimelineStop
            key={item.order}
            enterIndex={enter(1)}
            index={item.order}
            time={renderTime(item.time)}
            name={item.name}
            type={item.type as PlanItemType}
            selected={selectedOrder === item.order}
            onSelect={onSelect ? () => onSelect(selectedOrder === item.order ? null : item.order) : undefined}
            badge={
              item.source ? (
                <Badge variant="outline">
                  <span className="sr-only">출처 </span>
                  {SOURCE_LABEL[item.source]}
                </Badge>
              ) : undefined
            }
            meta={
              item.address ? (
                <span className="inline-flex items-start gap-1.5">
                  <MapPin aria-hidden="true" className="mt-0.5 size-3.5 shrink-0" />
                  {item.address}
                </span>
              ) : undefined
            }
            actions={
              renderActions ? (
                renderActions(item)
              ) : onOpenPlace ? (
                <Button type="button" variant="quiet" size="sm" className="-ml-2" onClick={() => onOpenPlace(item)}>
                  <ExternalLink aria-hidden="true" className="size-4" />
                  네이버 지도에서 열기
                  <span className="sr-only"> ({item.name})</span>
                </Button>
              ) : undefined
            }
          />,
        );
        return rows;
      })}
    </Timeline>
  );
}
