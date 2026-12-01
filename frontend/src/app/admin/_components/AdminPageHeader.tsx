import { ChevronRight } from 'lucide-react';

export function AdminPageHeader({
  breadcrumb,
  title,
  description,
}: {
  breadcrumb: string;
  title: string;
  description?: string;
}) {
  return (
    <header className="min-w-0">
      <div className="flex flex-wrap items-center gap-1 text-label text-fg-muted">
        <span>Admin</span>
        <ChevronRight aria-hidden="true" className="size-3" />
        <span>{breadcrumb}</span>
      </div>
      <h1 className="mt-1 text-[1.375rem] leading-tight font-(weight:--fw-heading) break-words">{title}</h1>
      {description && <p className="mt-1 max-w-3xl text-body text-fg-muted">{description}</p>}
    </header>
  );
}
