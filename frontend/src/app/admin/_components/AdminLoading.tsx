import { Spinner } from '@/components/ui/spinner';

export function AdminLoading({ label = '불러오는 중...' }: { label?: string }) {
  return (
    <div role="status" className="flex items-center justify-center gap-3 py-8 text-cell text-fg-muted">
      <Spinner />
      <span>{label}</span>
    </div>
  );
}
