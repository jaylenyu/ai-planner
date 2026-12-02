import * as React from 'react';
import { Coffee, Landmark, Leaf, Utensils, Zap, type LucideIcon } from 'lucide-react';

export type PlanItemType = 'food' | 'cafe' | 'activity' | 'attraction' | 'rest';

export const TYPE_META: Record<PlanItemType, { label: string; Icon: LucideIcon }> = {
  food: { label: '식사', Icon: Utensils },
  cafe: { label: '카페', Icon: Coffee },
  activity: { label: '액티비티', Icon: Zap },
  attraction: { label: '관광', Icon: Landmark },
  rest: { label: '휴식', Icon: Leaf },
};

export const PLAN_ITEM_TYPES = Object.keys(TYPE_META) as PlanItemType[];

/** 일정 유형 아이콘. 색은 부모의 text 색을 따른다(text-type-food 등). 장식이라 aria-hidden. */
export function TypeIcon({ type, className }: { type: PlanItemType; className?: string }) {
  const { Icon } = TYPE_META[type];
  return <Icon aria-hidden="true" className={className ?? 'size-4'} />;
}
