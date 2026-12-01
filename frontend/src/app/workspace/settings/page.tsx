'use client';

import { useMemo, useState } from 'react';
import { Check, ChevronDown, Copy, Link2, UserPlus, Users } from 'lucide-react';
import { ConfirmDialog } from '@/components/custom/ConfirmDialog';
import { Alert } from '@/components/ui/alert';
import { Badge } from '@/components/ui/badge';
import { Button } from '@/components/ui/button';
import { Card, CardDescription, CardTitle } from '@/components/ui/card';
import { Field, Input } from '@/components/ui/field';
import { Skeleton } from '@/components/ui/skeleton';
import { workspaceApi } from '@/lib/api';
import { useWorkspace } from '@/hooks/useWorkspace';

function formatRole(role?: string) {
  if (role === 'owner') return '플랜 오너';
  if (role === 'member') return '파트너';
  return '미정';
}

const INVITE_STATUS_LABEL: Record<string, string> = {
  pending: '대기 중',
  accepted: '수락됨',
};

const OWNER_RULES = [
  '플랜을 만들고 초대할 파트너를 선택합니다.',
  '초대 링크를 발급하고 참여 상태를 관리합니다.',
  '공유 플랜을 해체할 수 있습니다.',
];
const MEMBER_RULES = [
  '초대 링크를 수락해 커플 플랜에 합류합니다.',
  '공유 일정의 장소와 메모를 함께 확인합니다.',
  '커플 플랜의 공유 일정을 열어 수정과 메모를 이어갑니다.',
];
const FLOW = [
  '구독이 활성 상태인지 확인합니다.',
  '커플 플랜을 만들고 파트너를 초대합니다.',
  '일정 만들기 화면에서 공유 저장을 켜고 일정을 생성합니다.',
  '보관함에서 개인 일정을 커플 플랜으로 이동할 수 있습니다.',
];

export default function WorkspaceSettingsPage() {
  const { workspace, role, loading, refetch } = useWorkspace();
  const [name, setName] = useState('');
  const [inviteEmail, setInviteEmail] = useState('');
  const [inviteUrl, setInviteUrl] = useState<string | null>(null);
  const [copied, setCopied] = useState(false);
  const [error, setError] = useState<string | null>(null);
  const [saving, setSaving] = useState(false);
  const [confirmOpen, setConfirmOpen] = useState(false);

  const roleLabel = useMemo(() => formatRole(role), [role]);

  const createWorkspace = async () => {
    setSaving(true);
    setError(null);
    try {
      await workspaceApi.create({ name });
      setName('');
      await refetch();
    } catch (err) {
      setError(err instanceof Error ? err.message : '커플 플랜을 만들지 못했습니다.');
    } finally {
      setSaving(false);
    }
  };

  const invite = async () => {
    if (!workspace) return;
    setSaving(true);
    setError(null);
    try {
      const response = await workspaceApi.invite(workspace.id, {
        email: inviteEmail,
      });
      setInviteUrl(response.inviteUrl);
      setCopied(false);
      setInviteEmail('');
      await refetch();
    } catch (err) {
      setError(err instanceof Error ? err.message : '초대를 보내지 못했습니다.');
    } finally {
      setSaving(false);
    }
  };

  const copyInviteUrl = async () => {
    if (!inviteUrl) return;
    try {
      await navigator.clipboard.writeText(inviteUrl);
      setCopied(true);
    } catch {
      setCopied(false);
    }
  };

  return (
    <div data-density="compact" className="bg-bg">
      <main id="main" className="mx-auto max-w-2xl px-4 py-6 sm:px-6 sm:py-8">
        <div className="grid gap-4">
          <header className="grid gap-1.5">
            <p className="text-caption font-bold text-brand-700">공유설정</p>
            <h1 className="text-h2 font-extrabold">커플 플랜 연결과 초대를 관리하세요</h1>
            <p className="text-body text-fg-muted">
              커플 플랜 생성, 파트너 초대, 멤버 상태, 플랜 해체 같은 공유 설정을 이곳에서 관리합니다.
            </p>
            <p className="text-body font-bold">
              {workspace
                ? `${workspace.name} · 멤버 ${workspace.members.length}명 · 현재 역할 ${roleLabel}`
                : '아직 커플 플랜이 없습니다.'}
            </p>
          </header>

          {loading && (
            <div role="status" className="grid gap-2">
              <span className="sr-only">커플 플랜을 확인하는 중...</span>
              <Skeleton className="h-4 w-1/2" />
              <Skeleton className="h-4 w-1/3" />
            </div>
          )}
          {error && <Alert variant="bad">{error}</Alert>}

          {!workspace ? (
            <Card className="grid gap-4">
              <CardTitle>커플 플랜 만들기</CardTitle>
              <div className="grid gap-3 sm:grid-cols-[1fr_auto] sm:items-end">
                <Field label="커플 플랜 이름">
                  <Input value={name} onChange={(e) => setName(e.target.value)} placeholder="우리 일정" />
                </Field>
                <Button type="button" loading={saving} onClick={() => void createWorkspace()}>
                  커플 플랜 만들기
                </Button>
              </div>
            </Card>
          ) : (
            <>
              <Card className="grid gap-3">
                <CardTitle className="flex items-center gap-2">
                  <Users aria-hidden="true" className="size-4.5 text-brand-700" />
                  멤버
                </CardTitle>
                <ul className="divide-y divide-border">
                  {workspace.members.map((member) => (
                    <li key={member.id} className="flex items-center justify-between gap-3 py-2.5">
                      <div className="min-w-0">
                        <p className="truncate text-body font-bold">{member.user.nickname}</p>
                        <p className="tnum text-caption text-fg-muted">
                          합류일 {new Date(member.joinedAt).toLocaleDateString('ko-KR')}
                        </p>
                      </div>
                      <Badge variant={member.role === 'owner' ? 'ok' : 'neutral'}>
                        {member.role === 'owner' ? '플랜 오너' : '파트너'}
                      </Badge>
                    </li>
                  ))}
                </ul>
              </Card>

              <Card className="grid gap-3">
                <CardTitle className="flex items-center gap-2">
                  <UserPlus aria-hidden="true" className="size-4.5 text-brand-700" />
                  초대 링크 관리
                </CardTitle>
                <CardDescription>플랜 오너만 초대할 수 있고, 발급된 링크는 7일간 유효합니다.</CardDescription>
                <div className="grid gap-3 sm:grid-cols-[1fr_auto] sm:items-end">
                  <Field label="초대할 이메일">
                    <Input
                      type="email"
                      value={inviteEmail}
                      onChange={(e) => setInviteEmail(e.target.value)}
                      placeholder="초대할 이메일"
                    />
                  </Field>
                  <Button
                    type="button"
                    loading={saving}
                    disabled={!inviteEmail.trim()}
                    onClick={() => void invite()}
                  >
                    초대 보내기
                  </Button>
                </div>
                {inviteUrl && (
                  <div className="grid gap-2 rounded-md border-(length:--bw) border-border bg-surface-2 p-3">
                    <p className="flex items-center gap-2 text-body font-bold">
                      <Link2 aria-hidden="true" className="size-4.5 text-brand-700" />
                      초대 링크
                    </p>
                    <a href={inviteUrl} className="flex min-h-11 items-center text-body break-all text-brand-700 underline underline-offset-2">
                      {inviteUrl}
                    </a>
                    <Button
                      type="button"
                      variant="ghost"
                      size="sm"
                      className="justify-self-start"
                      onClick={() => void copyInviteUrl()}
                    >
                      {copied ? (
                        <Check aria-hidden="true" className="size-4" />
                      ) : (
                        <Copy aria-hidden="true" className="size-4" />
                      )}
                      {copied ? '복사됨' : '링크 복사'}
                    </Button>
                  </div>
                )}
                {workspace.invites.length > 0 && (
                  <ul className="divide-y divide-border rounded-md border-(length:--bw) border-border">
                    {workspace.invites.map((inv) => (
                      <li key={inv.id} className="flex items-center justify-between gap-3 px-3 py-2.5">
                        <div className="min-w-0">
                          <p className="truncate text-body font-bold">{inv.email}</p>
                          <p className="tnum text-caption text-fg-muted">
                            만료일 {new Date(inv.expiresAt).toLocaleDateString('ko-KR')}
                          </p>
                        </div>
                        <Badge variant={inv.status === 'pending' ? 'warn' : 'neutral'}>
                          {INVITE_STATUS_LABEL[inv.status] ?? inv.status}
                        </Badge>
                      </li>
                    ))}
                  </ul>
                )}
              </Card>
            </>
          )}

          <Card className="grid gap-3">
            <CardTitle>역할과 사용 흐름</CardTitle>
            <div className="grid gap-3 sm:grid-cols-2">
              <section
                aria-labelledby="role-owner"
                className={`rounded-md border-(length:--bw) p-3 ${role === 'owner' ? 'border-brand-500 bg-brand-50' : 'border-border'}`}
              >
                <h3 id="role-owner" className="mb-1.5 flex items-center justify-between gap-2 text-body font-extrabold">
                  플랜 오너
                  {role === 'owner' && <Badge variant="ok">현재 역할</Badge>}
                </h3>
                <ul className="grid list-disc gap-1 pl-5 text-body text-fg-muted">
                  {OWNER_RULES.map((r) => (
                    <li key={r}>{r}</li>
                  ))}
                </ul>
              </section>
              <section
                aria-labelledby="role-member"
                className={`rounded-md border-(length:--bw) p-3 ${role === 'member' ? 'border-brand-500 bg-brand-50' : 'border-border'}`}
              >
                <h3 id="role-member" className="mb-1.5 flex items-center justify-between gap-2 text-body font-extrabold">
                  파트너
                  {role === 'member' && <Badge variant="ok">현재 역할</Badge>}
                </h3>
                <ul className="grid list-disc gap-1 pl-5 text-body text-fg-muted">
                  {MEMBER_RULES.map((r) => (
                    <li key={r}>{r}</li>
                  ))}
                </ul>
              </section>
            </div>
            {workspace && (
              <details className="group rounded-md border-(length:--bw) border-border">
                <summary className="flex min-h-11 cursor-pointer list-none items-center justify-between gap-2 px-3 text-body font-bold">
                  사용 흐름
                  <ChevronDown
                    aria-hidden="true"
                    className="size-4.5 text-fg-muted transition-transform group-open:rotate-180"
                  />
                </summary>
                <div className="grid gap-2 border-t border-border px-3 py-3 text-body text-fg-muted">
                  <ol className="grid list-decimal gap-1 pl-5">
                    {FLOW.map((f) => (
                      <li key={f}>{f}</li>
                    ))}
                  </ol>
                  <p>
                    멤버 {workspace.members.length}명
                    {role ? ` · 내 역할 ${roleLabel}` : ''}. 공유 일정은 커플 플랜에서 확인하고 메모를 남길 수 있습니다.
                  </p>
                </div>
              </details>
            )}
          </Card>

          {workspace && role === 'owner' && (
            <Card className="grid gap-3 border-danger bg-danger-bg">
              <CardTitle className="text-danger">위험 영역</CardTitle>
              <div className="flex flex-col gap-3 sm:flex-row sm:items-center sm:justify-between">
                <div>
                  <p className="text-body font-bold">커플 플랜 해체</p>
                  <p className="mt-0.5 text-caption text-fg-muted">
                    공유 연결이 해제되고, 공유 일정은 각자의 보관함으로 분리됩니다.
                  </p>
                </div>
                <Button
                  type="button"
                  variant="ghost"
                  size="sm"
                  className="shrink-0 border-danger text-danger hover:bg-danger-bg"
                  onClick={() => setConfirmOpen(true)}
                >
                  커플 플랜 해체
                </Button>
              </div>
            </Card>
          )}
        </div>
      </main>
      <ConfirmDialog
        open={confirmOpen}
        onOpenChange={setConfirmOpen}
        title="커플 플랜을 해체할까요?"
        description="공유 연결이 해제되고, 공유 일정은 각자의 보관함으로 분리됩니다."
        confirmLabel="해체"
        destructive
        loading={saving}
        onConfirm={async () => {
          if (!workspace) return;
          setSaving(true);
          try {
            await workspaceApi.dissolve(workspace.id);
            await refetch();
            setConfirmOpen(false);
          } finally {
            setSaving(false);
          }
        }}
      />
    </div>
  );
}
