'use client';

import { useState } from 'react';
import { Dialog } from '@/components/ui/dialog';
import { AdminSidebar } from './AdminSidebar';
import { AdminSessionProvider } from './AdminSessionContext';
import { AdminTopBar } from './AdminTopBar';

export function AdminShell({
  adminEmail,
  adminReadOnly,
  children,
}: {
  adminEmail: string;
  adminReadOnly: boolean;
  children: React.ReactNode;
}) {
  const [mobileOpen, setMobileOpen] = useState(false);

  return (
    <AdminSessionProvider value={{ adminEmail, adminReadOnly }}>
      <div data-density="compact" className="flex min-h-screen bg-background text-fg">
        <aside className="sticky top-0 hidden h-screen w-54 shrink-0 border-r border-border bg-surface lg:block">
          <AdminSidebar />
        </aside>

        <div className="flex min-w-0 flex-1 flex-col">
          <AdminTopBar
            adminEmail={adminEmail}
            adminReadOnly={adminReadOnly}
            onMenuClick={() => setMobileOpen(true)}
          />
          <main className="mx-auto w-full min-w-0 max-w-[1280px] flex-1 px-4 py-5 lg:px-6">
            <div className="grid min-w-0 gap-5">{children}</div>
          </main>
        </div>

        <Dialog
          open={mobileOpen}
          onOpenChange={setMobileOpen}
          title="관리 메뉴"
          description="모바일에서는 조회용 화면으로만 제공됩니다."
          presentation="sheet"
          className="max-h-[88dvh] overflow-y-auto"
        >
          <AdminSidebar variant="drawer" onNavigate={() => setMobileOpen(false)} />
        </Dialog>
      </div>
    </AdminSessionProvider>
  );
}
