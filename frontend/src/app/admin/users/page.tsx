'use client';

import { useCallback, useEffect, useMemo, useRef, useState } from 'react';
import { useDeferredValue } from 'react';
import type {
  ColumnDef,
  SortingState,
  VisibilityState,
} from '@tanstack/react-table';
import { useMutation, useInfiniteQuery, useQueryClient } from '@tanstack/react-query';
import Link from 'next/link';
import { ArrowRight, Check, Clock, Ellipsis, Loader2, Lock } from 'lucide-react';
import { DataTable } from '@/components/custom/data-table';
import { Badge, Chip } from '@/components/ui/badge';
import { Button } from '@/components/ui/button';
import { Card } from '@/components/ui/card';
import { Dialog } from '@/components/ui/dialog';
import { Input, Select } from '@/components/ui/field';
import { adminApi } from '@/lib/api';
import type { AdminUserListResponse } from '@/lib/types';
import { useIsMobile } from '@/hooks/useIsMobile';
import { useAdminSession } from '../_components/AdminSessionContext';
import { AdminPageHeader } from '../_components/AdminPageHeader';
import { SubscriptionBadge } from '../_components/StatusBadges';

const PAGE_SIZE = 10;
type ProviderFilter = 'google' | 'kakao' | 'naver' | 'local' | '';
type EmailVerifiedFilter = 'all' | 'true' | 'false';
type AdminUserRow = AdminUserListResponse['items'][number];
const desktopColumnLabels: Record<string, string> = {
  email: '이메일',
  createdAt: '가입일',
  provider: 'provider',
  emailVerified: '인증',
  subscription: '구독',
  lastLoginAt: '최근 접속',
};

export default function AdminUsersPage() {
  const queryClient = useQueryClient();
  const isMobile = useIsMobile();
  const { adminReadOnly } = useAdminSession();
  const isReadOnlyAdmin = adminReadOnly;
  const [searchInput, setSearchInput] = useState('');
  const [provider, setProvider] = useState<ProviderFilter>('');
  const [emailVerified, setEmailVerified] = useState<EmailVerifiedFilter>('all');
  const [sorting, setSorting] = useState<SortingState>([
    { id: 'createdAt', desc: true },
  ]);
  const [columnVisibility, setColumnVisibility] = useState<VisibilityState>({
    email: true,
    createdAt: true,
    provider: true,
    emailVerified: true,
    subscription: true,
    lastLoginAt: true,
    actions: true,
  });
  const search = useDeferredValue(searchInput.trim());
  const sentinelRef = useRef<HTMLDivElement>(null);

  const usersQuery = useInfiniteQuery({
    queryKey: ['admin', 'users', { search, provider, emailVerified }],
    queryFn: ({ pageParam }) =>
      adminApi.users({
        search: search || undefined,
        provider: provider || undefined,
        emailVerified: emailVerified === 'all' ? undefined : emailVerified === 'true',
        page: pageParam as number,
        limit: PAGE_SIZE,
      }),
    initialPageParam: 1,
    getNextPageParam: (lastPage) => {
      const { page, totalPages } = lastPage as AdminUserListResponse & { page: number; totalPages: number };
      return page < totalPages ? page + 1 : undefined;
    },
  });

  const roleMutation = useMutation({
    mutationFn: ({ id, role }: { id: string; role: 'USER' | 'ADMIN' }) =>
      adminApi.updateRole(id, role),
    onSuccess: async () => {
      await queryClient.invalidateQueries({ queryKey: ['admin', 'users'] });
    },
  });

  const suspendMutation = useMutation({
    mutationFn: ({ id, suspended }: { id: string; suspended: boolean }) =>
      adminApi.suspendUser(id, suspended),
    onSuccess: async () => {
      await queryClient.invalidateQueries({ queryKey: ['admin', 'users'] });
    },
  });

  const items = useMemo(
    () => usersQuery.data?.pages.flatMap((p) => (p as AdminUserListResponse).items) ?? [],
    [usersQuery.data],
  );
  const total = (usersQuery.data?.pages[0] as AdminUserListResponse | undefined)?.total ?? 0;
  const loadedCount = items.length;

  const loadMore = useCallback(() => {
    if (usersQuery.hasNextPage && !usersQuery.isFetchingNextPage) {
      void usersQuery.fetchNextPage();
    }
  }, [usersQuery]);

  useEffect(() => {
    const sentinel = sentinelRef.current;
    if (!sentinel) return;
    const observer = new IntersectionObserver(
      (entries) => {
        if (entries[0]?.isIntersecting) loadMore();
      },
      { rootMargin: '200px' },
    );
    observer.observe(sentinel);
    return () => observer.disconnect();
  }, [loadMore]);

  const providerLabel = useMemo(
    () => ({ google: 'Google', kakao: 'Kakao', naver: 'Naver', local: 'Local' }),
    [],
  );
  const mutationDisabledReason = isReadOnlyAdmin
    ? '읽기 전용 관리자 계정입니다.'
    : isMobile
      ? '데스크탑에서 실행해주세요'
      : undefined;
  const canMutate = !isReadOnlyAdmin && !isMobile;
  const columns = useMemo<ColumnDef<AdminUserRow>[]>(
    () => [
      {
        accessorKey: 'email',
        header: '이메일',
        enableHiding: false,
        cell: ({ row }) => (
          <div className="min-w-0">
            <Link
              href={`/admin/users/${row.original.id}`}
              className="inline-flex items-center gap-1 font-bold text-brand-700 hover:underline"
            >
              {row.original.email}
              <ArrowRight aria-hidden="true" className="size-3.5" />
            </Link>
            <p className="max-w-28 truncate xl:max-w-44 text-label text-fg-muted" title={row.original.id}>{row.original.id}</p>
            <UserTags user={row.original} />
          </div>
        ),
      },
      {
        accessorFn: (row) => new Date(row.createdAt).getTime(),
        id: 'createdAt',
        header: '가입일',
        cell: ({ row }) => (
          <span className="text-fg-muted xl:whitespace-nowrap">
            {new Date(row.original.createdAt).toLocaleDateString('ko-KR')}
          </span>
        ),
      },
      {
        accessorFn: (row) =>
          row.googleId
            ? 'Google'
            : row.kakaoId
              ? 'Kakao'
              : row.naverId
                ? 'Naver'
                : 'Local',
        id: 'provider',
        header: 'provider',
        cell: ({ row }) => (
          <span className="text-fg-muted xl:whitespace-nowrap">
            {row.original.googleId
              ? 'Google'
              : row.original.kakaoId
                ? 'Kakao'
                : row.original.naverId
                  ? 'Naver'
                  : 'Local'}
          </span>
        ),
      },
      {
        accessorFn: (row) => (row.emailVerified ? 1 : 0),
        id: 'emailVerified',
        header: '인증',
        cell: ({ row }) => (
          <VerifiedBadge verified={row.original.emailVerified} />
        ),
      },
      {
        accessorFn: (row) => row.subscription?.status ?? '',
        id: 'subscription',
        header: '구독',
        cell: ({ row }) => (
          row.original.subscription ? (
            <SubscriptionBadge status={row.original.subscription.status} />
          ) : (
            <span className="text-fg-muted xl:whitespace-nowrap">-</span>
          )
        ),
      },
      {
        accessorFn: (row) =>
          row.lastLoginAt ? new Date(row.lastLoginAt).getTime() : 0,
        id: 'lastLoginAt',
        header: '최근 접속',
        cell: ({ row }) => (
          <span className="text-fg-muted xl:whitespace-nowrap">
            {row.original.lastLoginAt
              ? new Date(row.original.lastLoginAt).toLocaleDateString('ko-KR')
              : '-'}
          </span>
        ),
      },
      {
        id: 'actions',
        header: '액션',
        enableSorting: false,
        enableHiding: false,
        cell: ({ row }) => {
          return (
            <RowActions
              user={row.original}
              readOnly={isReadOnlyAdmin}
              disabled={!canMutate}
              reason={mutationDisabledReason}
              rolePending={roleMutation.isPending}
              suspendPending={suspendMutation.isPending}
              onRole={(id, role) => void roleMutation.mutateAsync({ id, role })}
              onSuspend={(id, suspended) => void suspendMutation.mutateAsync({ id, suspended })}
            />
          );
        },
      },
    ],
    [
      canMutate,
      isReadOnlyAdmin,
      mutationDisabledReason,
      roleMutation,
      suspendMutation,
    ],
  );
  const visibleDesktopColumns = columns.filter(
    (column) =>
      column.id &&
      column.id !== 'actions' &&
      column.id in desktopColumnLabels,
  );

  return (
    <div className="grid min-w-0 gap-5">
      <AdminPageHeader
        breadcrumb="사용자"
        title="사용자 관리"
        description={
          isReadOnlyAdmin
            ? '검색과 조회는 가능하지만 역할 변경, 정지 같은 쓰기 작업은 비활성화됩니다.'
            : '검색, 역할 변경, 계정 정지, 구독 상태를 한 화면에서 다룹니다.'
        }
      />

      {isReadOnlyAdmin ? (
        <p className="flex items-center gap-2 rounded-md border border-border bg-surface-2 px-3 py-2 text-cell text-fg-muted">
          <Lock aria-hidden="true" className="size-4 shrink-0" />
          읽기 전용 관리자 계정입니다.
        </p>
      ) : null}

      <Card className="grid gap-4">
        <div className="grid gap-3 md:grid-cols-[minmax(0,2fr)_1fr_1fr_auto]">
          <Input
            value={searchInput}
            onChange={(e) => {
              setSearchInput(e.target.value);
            }}
            aria-label="이메일 또는 ID 검색"
            placeholder="이메일 또는 ID 검색"
          />
          <Select
            value={provider}
            onChange={(e) => {
              setProvider(e.target.value as ProviderFilter);
            }}
            aria-label="provider 필터"
          >
            <option value="">provider 전체</option>
            <option value="local">Local</option>
            <option value="google">Google</option>
            <option value="kakao">Kakao</option>
            <option value="naver">Naver</option>
          </Select>
          <Select
            value={emailVerified}
            onChange={(e) => {
              setEmailVerified(e.target.value as EmailVerifiedFilter);
            }}
            aria-label="이메일 인증 필터"
          >
            <option value="all">인증 전체</option>
            <option value="true">인증됨</option>
            <option value="false">미인증</option>
          </Select>
          <Button
            type="button"
            variant="ghost"
            size="md"
            onClick={() => {
              setSearchInput('');
              setProvider('');
              setEmailVerified('all');
            }}
          >
            필터 초기화
          </Button>
        </div>
        <div className="flex flex-wrap items-center gap-2">
          <p className="text-label font-bold text-fg-muted">컬럼 표시</p>
          {visibleDesktopColumns.map((column) => {
            const id = column.id as keyof typeof desktopColumnLabels;
            const visible = columnVisibility[id] !== false;

            return (
              <Chip
                key={id}
                pressed={visible}
                className="min-h-(--ctl-sm)"
                onClick={() =>
                  setColumnVisibility((prev) => ({
                    ...prev,
                    [id]: prev[id] === false,
                  }))
                }
              >
                {desktopColumnLabels[id]}
              </Chip>
            );
          })}
        </div>
      </Card>

      {usersQuery.isLoading ? (
        <p role="status" className="text-cell text-fg-muted">사용자 목록을 불러오는 중...</p>
      ) : null}

      <Card className="grid min-w-0 gap-4">
        <div className="flex flex-wrap items-start justify-between gap-x-3 gap-y-1">
          <h2 className="text-[1rem] font-extrabold">사용자 목록</h2>
          <div className="text-cell text-fg-muted sm:text-right">
            <p className="tnum">
              {loadedCount} / {total}명
            </p>
            <p className="text-label">
              정렬: {sorting[0] ? `${desktopColumnLabels[sorting[0].id] ?? sorting[0].id} ${sorting[0].desc ? '내림차순' : '오름차순'}` : '없음'}
            </p>
          </div>
        </div>

        <DataTable
          data={items}
          columns={columns}
          emptyMessage="조건에 맞는 사용자가 없습니다."
          className="hidden lg:block"
          sorting={sorting}
          onSortingChange={setSorting}
          columnVisibility={columnVisibility}
          onColumnVisibilityChange={setColumnVisibility}
        />

        <ul className="grid grid-cols-[minmax(0,1fr)] gap-3 lg:hidden">
          {items.map((user) => (
            <li key={user.id} className="grid gap-3 rounded-lg border-(length:--bw) border-border p-3">
              <div className="flex items-start justify-between gap-3">
                <div className="min-w-0">
                  <Link
                    href={`/admin/users/${user.id}`}
                    className="block font-bold break-all text-brand-700 hover:underline"
                  >
                    {user.email}
                  </Link>
                  <p className="truncate text-label text-fg-muted" title={user.id}>{user.id}</p>
                  <UserTags user={user} />
                </div>
                <Badge variant="outline">{providerLabel[user.googleId ? 'google' : user.kakaoId ? 'kakao' : user.naverId ? 'naver' : 'local']}</Badge>
              </div>
              <dl className="grid grid-cols-2 gap-x-3 gap-y-2 text-cell">
                <div>
                  <dt className="text-label text-fg-muted">구독</dt>
                  <dd>{user.subscription ? <SubscriptionBadge status={user.subscription.status} /> : '-'}</dd>
                </div>
                <div>
                  <dt className="text-label text-fg-muted">인증</dt>
                  <dd><VerifiedBadge verified={user.emailVerified} /></dd>
                </div>
                <div>
                  <dt className="text-label text-fg-muted">가입일</dt>
                  <dd className="tnum">{new Date(user.createdAt).toLocaleDateString('ko-KR')}</dd>
                </div>
                <div>
                  <dt className="text-label text-fg-muted">최근 접속</dt>
                  <dd className="tnum">{user.lastLoginAt ? new Date(user.lastLoginAt).toLocaleDateString('ko-KR') : '-'}</dd>
                </div>
              </dl>
              <div className="flex flex-wrap gap-2">
                <Button asChild variant="ghost" size="sm">
                  <Link href={`/admin/users/${user.id}`}>상세</Link>
                </Button>
                {!isReadOnlyAdmin && (
                  <>
                    <Button type="button" variant="ghost" size="sm" disabled title={mutationDisabledReason}>
                      역할 변경
                    </Button>
                    <Button type="button" variant="ghost" size="sm" disabled title={mutationDisabledReason}>
                      정지
                    </Button>
                  </>
                )}
              </div>
              {mutationDisabledReason ? (
                <p className="flex items-center gap-1.5 text-label text-fg-muted">
                  <Lock aria-hidden="true" className="size-3.5 shrink-0" />
                  {mutationDisabledReason}
                </p>
              ) : null}
            </li>
          ))}
        </ul>

        <div ref={sentinelRef} className="flex justify-center py-3">
          {usersQuery.isFetchingNextPage ? (
            <Loader2 aria-hidden="true" className="size-5 animate-spin text-fg-muted" />
          ) : usersQuery.hasNextPage ? (
            <span className="text-caption text-fg-muted">스크롤하면 더 불러옵니다</span>
          ) : loadedCount > 0 ? (
            <span className="text-caption text-fg-muted">모든 사용자를 불러왔습니다 ({total}명)</span>
          ) : null}
        </div>
      </Card>
    </div>
  );
}

type RowActionsProps = {
  user: AdminUserRow;
  readOnly: boolean;
  disabled: boolean;
  reason?: string;
  rolePending: boolean;
  suspendPending: boolean;
  onRole: (id: string, role: 'USER' | 'ADMIN') => void;
  onSuspend: (id: string, suspended: boolean) => void;
};

/** xl 이상: 버튼을 2행 그리드로 모두 노출. 그보다 좁으면 상세 + 더보기(⋯) 다이얼로그로 접는다. 동작/제약은 동일. */
function RowActions({ user, readOnly, disabled, reason, rolePending, suspendPending, onRole, onSuspend }: RowActionsProps) {
  const [open, setOpen] = useState(false);
  const roleLabel = user.role === 'ADMIN' ? 'USER로 변경' : 'ADMIN으로 변경';
  const suspendLabel = user.isSuspended ? '정지 해제' : '정지';
  const doSuspend = () => onSuspend(user.id, !user.isSuspended);
  const doRole = () => onRole(user.id, user.role === 'ADMIN' ? 'USER' : 'ADMIN');
  const detail = (
    <Button asChild variant="ghost" size="sm">
      <Link href={`/admin/users/${user.id}`}>상세</Link>
    </Button>
  );
  if (readOnly) return <div className="whitespace-nowrap">{detail}</div>;
  return (
    <>
      <div className="hidden w-38 grid-cols-2 gap-1.5 whitespace-nowrap xl:grid">
        {detail}
        <Button type="button" variant="ghost" size="sm" disabled={disabled || suspendPending} title={reason} onClick={doSuspend}>
          {suspendLabel}
        </Button>
        <Button type="button" variant="ghost" size="sm" className="col-span-2" disabled={disabled || rolePending} title={reason} onClick={doRole}>
          {roleLabel}
        </Button>
      </div>
      <div className="xl:hidden">
        <Button type="button" variant="ghost" size="sm" iconOnly aria-label={`${user.email ?? user.id} 작업 더보기`} onClick={() => setOpen(true)}>
          <Ellipsis aria-hidden="true" className="size-4" />
        </Button>
        <Dialog open={open} onOpenChange={setOpen} title={user.email ?? user.id} presentation="responsive">
          <div className="grid gap-2">
            <Button asChild variant="ghost" size="md">
              <Link href={`/admin/users/${user.id}`}>상세</Link>
            </Button>
            <Button type="button" variant="ghost" size="md" disabled={disabled || suspendPending} title={reason} onClick={() => { doSuspend(); setOpen(false); }}>
              {suspendLabel}
            </Button>
            <Button type="button" variant="ghost" size="md" disabled={disabled || rolePending} title={reason} onClick={() => { doRole(); setOpen(false); }}>
              {roleLabel}
            </Button>
            {reason ? (
              <p className="flex items-center gap-1.5 text-label text-fg-muted">
                <Lock aria-hidden="true" className="size-3.5 shrink-0" />
                {reason}
              </p>
            ) : null}
          </div>
        </Dialog>
      </div>
    </>
  );
}

function VerifiedBadge({ verified }: { verified: boolean }) {
  return verified ? (
    <Badge variant="ok" icon={Check}>verified</Badge>
  ) : (
    <Badge variant="warn" icon={Clock}>pending</Badge>
  );
}

function UserTags({ user }: { user: AdminUserRow }) {
  if (user.role !== 'ADMIN' && !user.isSuspended) return null;
  return (
    <span className="mt-1 flex flex-wrap gap-1">
      {user.role === 'ADMIN' ? <Badge variant="outline" className="min-h-5 text-label">ADMIN</Badge> : null}
      {user.isSuspended ? <Badge variant="bad" icon={Lock} className="min-h-5">정지됨</Badge> : null}
    </span>
  );
}
