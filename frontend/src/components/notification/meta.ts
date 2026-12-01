import { CalendarDays, Bell, StickyNote, Users, type LucideIcon } from 'lucide-react';

export const NOTIFICATION_TYPE_LABEL: Record<string, string> = {
  plan_created: '플랜 생성됨',
  plan_edited: '플랜 수정됨',
  plan_shared: '플랜 공유됨',
  plan_deleted: '플랜 삭제됨',
  plan_item_added: '일정 추가됨',
  plan_item_updated: '일정 수정됨',
  plan_item_deleted: '일정 삭제됨',
  memo_added: '메모 추가됨',
  invite_received: '초대 받음',
  workspace_joined: '커플플랜 합류',
  workspace_dissolved: '커플플랜 해체됨',
};

const NOTIFICATION_TYPE_ICON: Record<string, LucideIcon> = {
  memo_added: StickyNote,
  invite_received: Users,
  workspace_joined: Users,
  workspace_dissolved: Users,
};

export function notificationLabel(type: string) {
  return NOTIFICATION_TYPE_LABEL[type] ?? '알림';
}

export function notificationIcon(type: string): LucideIcon {
  if (NOTIFICATION_TYPE_ICON[type]) return NOTIFICATION_TYPE_ICON[type];
  return type.startsWith('plan') ? CalendarDays : Bell;
}

export function notificationSummary(payload: Record<string, unknown>) {
  if (typeof payload.summary === 'string' && payload.summary) return payload.summary;
  if (typeof payload.itemName === 'string' && payload.itemName) return payload.itemName;
  if (typeof payload.workspaceName === 'string' && payload.workspaceName) return payload.workspaceName;
  if (typeof payload.userEmail === 'string' && payload.userEmail) return payload.userEmail;
  return '새 알림';
}
