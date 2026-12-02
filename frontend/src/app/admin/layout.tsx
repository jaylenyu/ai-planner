export const runtime = 'nodejs';

import { cookies } from 'next/headers';
import { headers } from 'next/headers';
import { redirect } from 'next/navigation';
import { AdminShell } from './_components/AdminShell';
import { ADMIN_ACCESS_COOKIE, ADMIN_REFRESH_COOKIE } from '@/lib/admin-cookie';
import {
  verifyAdminAccessToken,
} from '@/lib/server/admin-session';

export default async function AdminLayout({
  children,
}: Readonly<{
  children: React.ReactNode;
}>) {
  const cookieStore = await cookies();
  const headerStore = await headers();
  const pathname = headerStore.get('x-pathname') ?? '/admin';
  const payload = verifyAdminAccessToken(
    cookieStore.get(ADMIN_ACCESS_COOKIE)?.value,
  );
  const hasRefresh = !!cookieStore.get(ADMIN_REFRESH_COOKIE)?.value;
  const isAdminToken = !!payload;
  const adminReadOnly = payload?.adminReadOnly === true;

  if (pathname === '/admin' || pathname === '/admin/') {
    if (isAdminToken) {
      redirect('/admin/board');
    }
    redirect('/admin/login?redirect=/admin/board');
  }

  // 정확 일치만 로그인 페이지(`/admin/login/` 끝 슬래시 허용)
  if (pathname === '/admin/login' || pathname === '/admin/login/') {
    if (isAdminToken) {
      redirect('/admin/board');
    }
    return <>{children}</>;
  }

  // 주의: 이 검사는 UI 가드일 뿐이다. access 토큰이 만료돼 refresh 쿠키만 있어도 셸을 렌더하는데,
  // 서버 컴포넌트에서는 회전된 refresh 쿠키를 저장할 수 없어 여기서 세션을 갱신하지 않는다.
  // 실제 인가는 모든 데이터 호출이 지나는 /api/admin/[...path] 프록시(토큰 갱신·백엔드 검증)가 담당하며,
  // 유효하지 않은 쿠키면 그쪽에서 401 이 나고 클라이언트가 로그인으로 보낸다.
  if (!isAdminToken && !hasRefresh) {
    redirect(`/admin/login?redirect=${encodeURIComponent(pathname)}`);
  }

  return (
    <AdminShell adminEmail={payload?.email ?? 'admin'} adminReadOnly={adminReadOnly}>
      {children}
    </AdminShell>
  );
}
