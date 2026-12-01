"use client";

import { useState } from "react";
import { Plus, Search, Trash2, Clock, MapPin, CircleCheck, CircleAlert, TriangleAlert } from "lucide-react";
import { Button } from "@/components/ui/button";
import {
  Checkbox,
  Field,
  FieldGroup,
  Input,
  Radio,
  Select,
  Switch,
  Textarea,
} from "@/components/ui/field";
import { Card, CardDescription, CardTitle } from "@/components/ui/card";
import { Badge, Chip } from "@/components/ui/badge";
import { PLAN_ITEM_TYPES } from "@/components/ui/type-icon";
import { Tabs, TabsContent, TabsList, TabsTrigger } from "@/components/ui/tabs";
import { BottomSheet, Dialog } from "@/components/ui/dialog";
import { Alert, Toast, ToastProvider, useToast } from "@/components/ui/alert";
import { EmptyState } from "@/components/ui/empty-state";
import { Skeleton } from "@/components/ui/skeleton";
import { Spinner } from "@/components/ui/spinner";
import { Stepper } from "@/components/ui/stepper";
import { RadioCardGroup } from "@/components/ui/radio-card";
import { Timeline, TimelineHop, TimelineStop } from "@/components/ui/timeline";
import { Table, TableContainer, Td, Th, Tr } from "@/components/ui/table";
import { KpiCard } from "@/components/ui/kpi-card";
import { Pagination } from "@/components/ui/pagination";
import { ThemeToggle } from "@/components/ui/ThemeToggle";

type Density = "comfortable" | "compact";

function Section({ id, title, children }: { id: string; title: string; children: React.ReactNode }) {
  return (
    <section aria-labelledby={id} className="grid gap-4 border-t border-border pt-8">
      <h2 id={id} className="text-h3">
        {title}
      </h2>
      {children}
    </section>
  );
}

function Row({ label, children }: { label?: string; children: React.ReactNode }) {
  return (
    <div className="grid gap-2">
      {label ? <p className="text-label text-fg-muted">{label}</p> : null}
      <div className="flex flex-wrap items-center gap-3">{children}</div>
    </div>
  );
}

function ToastDemo() {
  const toast = useToast();
  return (
    <Button
      variant="secondary"
      onClick={() => toast({ message: "일정을 저장했어요.", action: { label: "되돌리기", onClick: () => {} } })}
    >
      토스트 띄우기
    </Button>
  );
}

function Content() {
  const [density, setDensity] = useState<Density>("comfortable");
  const [mode, setMode] = useState("date");
  const [method, setMethod] = useState("card");
  const [sw, setSw] = useState(true);
  const [page, setPage] = useState(6);
  const [pressed, setPressed] = useState<string[]>(["food"]);
  const [dialog, setDialog] = useState(false);
  const [sheet, setSheet] = useState(false);
  const [responsive, setResponsive] = useState(false);
  const [sort, setSort] = useState<"asc" | "desc">("desc");

  return (
    <div data-density={density} className="min-h-screen bg-bg text-fg">
      <div className="mx-auto grid max-w-5xl gap-8 px-4 py-8">
        <header className="grid gap-3">
          <h1 className="text-h1">공용 컴포넌트 미리보기</h1>
          <p className="text-body text-fg-muted">
            개발 전용 페이지(프로덕션에서는 404). 테마와 밀도를 바꿔 가며 모든 상태를 확인한다.
          </p>
          <div className="flex flex-wrap items-center gap-4">
            <ThemeToggle />
            <div role="group" aria-label="밀도" className="inline-flex gap-1 rounded-pill border border-border bg-surface p-1">
              {(["comfortable", "compact"] as Density[]).map((d) => (
                <button
                  key={d}
                  type="button"
                  aria-pressed={density === d}
                  onClick={() => setDensity(d)}
                  className={`min-h-9 cursor-pointer rounded-pill px-4 text-caption font-bold ${
                    density === d ? "bg-brand-600 text-on-brand" : "text-fg-muted hover:bg-surface-2"
                  }`}
                >
                  {d}
                </button>
              ))}
            </div>
          </div>
        </header>

        <Section id="s-button" title="Button">
          {(["primary", "secondary", "ghost", "danger"] as const).map((v) => (
            <Row key={v} label={v}>
              <Button variant={v} size="sm">작게</Button>
              <Button variant={v}>기본</Button>
              <Button variant={v} size="lg">크게</Button>
              <Button variant={v}>
                <Plus aria-hidden className="size-4" />
                아이콘
              </Button>
              <Button variant={v} iconOnly aria-label="검색">
                <Search aria-hidden className="size-5" />
              </Button>
              <Button variant={v} disabled>비활성</Button>
              <Button variant={v} loading>저장 중</Button>
            </Row>
          ))}
          <Row label="링크(asChild)">
            <Button asChild variant="ghost">
              <a href="#s-button">앵커 버튼</a>
            </Button>
          </Row>
        </Section>

        <Section id="s-field" title="Field">
          <div className="grid gap-5 sm:grid-cols-2">
            <Field label="이메일" help="가입에 쓴 이메일을 입력하세요.">
              <Input type="email" placeholder="name@example.com" />
            </Field>
            <Field label="비밀번호" required error="8자 이상 입력해주세요.">
              <Input type="password" defaultValue="abc" />
            </Field>
            <Field label="비활성">
              <Input disabled defaultValue="수정할 수 없어요" />
            </Field>
            <Field label="읽기 전용">
              <Input readOnly defaultValue="alice@example.test" />
            </Field>
            <Field label="일정 아이디어" help="최대 200자" className="sm:col-span-2">
              <Textarea placeholder="예: 토요일 오후 성수동에서 카페와 저녁" />
            </Field>
            <Field label="오류가 있는 메모" error="내용을 입력해주세요." className="sm:col-span-2">
              <Textarea />
            </Field>
            <Field label="지역">
              <Select defaultValue="seongsu">
                <option value="seongsu">성수</option>
                <option value="hongdae">홍대</option>
                <option value="itaewon">이태원</option>
              </Select>
            </Field>
            <Field label="선택 오류" error="지역을 선택해주세요.">
              <Select defaultValue="">
                <option value="" disabled>선택</option>
                <option value="a">성수</option>
              </Select>
            </Field>
          </div>
          <div className="grid gap-5 sm:grid-cols-2">
            <div>
              <Checkbox label="이용약관에 동의합니다" />
              <Checkbox label="알림 받기" description="새 일정이 공유되면 알려드려요." defaultChecked />
              <Checkbox label="비활성" disabled />
            </div>
            <FieldGroup legend="결제 수단" help="나중에 바꿀 수 있어요.">
              <Radio name="demo-radio" label="카드" defaultChecked />
              <Radio name="demo-radio" label="계좌 이체" />
              <Radio name="demo-radio" label="비활성" disabled />
            </FieldGroup>
            <FieldGroup legend="오류가 있는 그룹" error="하나를 선택해주세요.">
              <Radio name="demo-radio-2" label="선택 A" />
              <Radio name="demo-radio-2" label="선택 B" />
            </FieldGroup>
            <div>
              <Switch label="공유 알림" description="워크스페이스 일정 변경" checked={sw} onCheckedChange={setSw} />
              <Switch label="꺼진 상태" checked={false} onCheckedChange={() => {}} />
              <Switch label="비활성(켬)" checked disabled onCheckedChange={() => {}} />
              <Switch label="비활성(끔)" checked={false} disabled onCheckedChange={() => {}} />
            </div>
          </div>
        </Section>

        <Section id="s-card" title="Card">
          <div className="grid gap-4 sm:grid-cols-3">
            <Card>
              <CardTitle>기본 카드</CardTitle>
              <CardDescription>테두리 1px, 약한 그림자</CardDescription>
            </Card>
            <Card interactive asChild>
              <a href="#s-card">
                <CardTitle>링크 카드</CardTitle>
                <CardDescription>호버하면 살짝 떠오릅니다.</CardDescription>
              </a>
            </Card>
            <Card selected>
              <CardTitle>선택된 카드</CardTitle>
              <CardDescription>brand-500 테두리 + brand-50 배경</CardDescription>
            </Card>
          </div>
        </Section>

        <Section id="s-badge" title="Badge / Chip">
          <Row label="상태 배지 (점)">
            <Badge variant="ok">정상</Badge>
            <Badge variant="warn">유예</Badge>
            <Badge variant="bad">실패</Badge>
            <Badge variant="neutral">대기</Badge>
            <Badge variant="outline">데이트</Badge>
            <Badge variant="outline">여행</Badge>
          </Row>
          <Row label="상태 배지 (아이콘)">
            <Badge variant="ok" icon={CircleCheck}>결제 완료</Badge>
            <Badge variant="warn" icon={TriangleAlert}>결제 유예</Badge>
            <Badge variant="bad" icon={CircleAlert}>정지됨</Badge>
          </Row>
          <Row label="일정 유형 칩 (색 + 아이콘 + 라벨)">
            {PLAN_ITEM_TYPES.map((t) => (
              <Chip key={t} type={t} />
            ))}
          </Row>
          <Row label="필터 칩 (aria-pressed, 44px)">
            {PLAN_ITEM_TYPES.map((t) => (
              <Chip
                key={t}
                type={t}
                pressed={pressed.includes(t)}
                onClick={() => setPressed((p) => (p.includes(t) ? p.filter((x) => x !== t) : [...p, t]))}
              />
            ))}
            <Chip pressed={false}>전체</Chip>
          </Row>
        </Section>

        <Section id="s-tabs" title="Tabs">
          <Tabs variant="pill" defaultValue="a">
            <TabsList aria-label="pill 탭">
              <TabsTrigger value="a">일정</TabsTrigger>
              <TabsTrigger value="b">지도</TabsTrigger>
              <TabsTrigger value="c">메모</TabsTrigger>
            </TabsList>
            <TabsContent value="a" className="text-fg-muted">pill 탭 내용 A</TabsContent>
            <TabsContent value="b" className="text-fg-muted">pill 탭 내용 B</TabsContent>
            <TabsContent value="c" className="text-fg-muted">pill 탭 내용 C</TabsContent>
          </Tabs>
          <Tabs variant="underline" defaultValue="a">
            <TabsList aria-label="밑줄 탭">
              <TabsTrigger value="a">프로필</TabsTrigger>
              <TabsTrigger value="b">보안</TabsTrigger>
              <TabsTrigger value="c">알림</TabsTrigger>
              <TabsTrigger value="d" disabled>비활성</TabsTrigger>
            </TabsList>
            <TabsContent value="a" className="text-fg-muted">밑줄 탭 내용 A</TabsContent>
            <TabsContent value="b" className="text-fg-muted">밑줄 탭 내용 B</TabsContent>
            <TabsContent value="c" className="text-fg-muted">밑줄 탭 내용 C</TabsContent>
          </Tabs>
        </Section>

        <Section id="s-dialog" title="Dialog / BottomSheet">
          <Row>
            <Button variant="ghost" onClick={() => setDialog(true)}>다이얼로그(항상 가운데)</Button>
            <Button variant="ghost" onClick={() => setResponsive(true)}>반응형(모바일은 시트)</Button>
            <Button variant="ghost" onClick={() => setSheet(true)}>바텀시트</Button>
          </Row>
          <Dialog
            open={dialog}
            onOpenChange={setDialog}
            presentation="dialog"
            title="일정을 삭제할까요?"
            description="삭제한 일정은 복구할 수 없어요."
            hideClose
            footer={
              <>
                <Button variant="ghost" onClick={() => setDialog(false)}>취소</Button>
                <Button variant="danger" onClick={() => setDialog(false)}>
                  <Trash2 aria-hidden className="size-4" />
                  삭제
                </Button>
              </>
            }
          />
          <Dialog
            open={responsive}
            onOpenChange={setResponsive}
            title="일정 항목 편집"
            footer={
              <>
                <Button variant="ghost" onClick={() => setResponsive(false)}>취소</Button>
                <Button onClick={() => setResponsive(false)}>저장</Button>
              </>
            }
          >
            <div className="grid gap-4">
              <Field label="장소 이름"><Input defaultValue="성수 베이커리" /></Field>
              <Field label="시간" help="예: 12:00 - 13:30"><Input defaultValue="12:00 - 13:30" /></Field>
            </div>
          </Dialog>
          <BottomSheet
            open={sheet}
            onOpenChange={setSheet}
            title="공유 일정으로 이동할까요?"
            description="커플 플랜으로 이동하면 파트너도 볼 수 있어요."
            footer={
              <>
                <Button variant="ghost" onClick={() => setSheet(false)}>취소</Button>
                <Button onClick={() => setSheet(false)}>이동</Button>
              </>
            }
          />
        </Section>

        <Section id="s-alert" title="Alert / Toast">
          <Alert variant="ok" title="저장했어요">일정이 보관함에 추가되었습니다.</Alert>
          <Alert variant="info" title="안내">결과는 약 10초 뒤에 나와요.</Alert>
          <Alert variant="warn" title="결제 유예 중">3일 안에 결제 수단을 확인해주세요.</Alert>
          <Alert variant="bad" title="불러오지 못했어요" onDismiss={() => {}}>
            잠시 후 다시 시도해주세요.
          </Alert>
          <Alert variant="neutral">구독이 해지되어 다음 결제일까지 이용할 수 있어요.</Alert>
          <Row label="Toast (정적 + 동작)">
            <Toast message="일정을 저장했어요." action={{ label: "되돌리기", onClick: () => {} }} />
            <Toast message="링크를 복사했어요." />
            <ToastDemo />
          </Row>
        </Section>

        <Section id="s-empty" title="EmptyState / Skeleton / Spinner">
          <div className="grid gap-4 sm:grid-cols-2">
            <Card>
              <EmptyState
                illustration="list"
                title="아직 저장한 일정이 없어요"
                description="새 일정을 만들어 보관함에 저장하면 여기에 모입니다."
                action={<Button>일정 만들기</Button>}
              />
            </Card>
            <Card>
              <EmptyState
                illustration="search"
                title="조건에 맞는 일정이 없어요"
                description="다른 카테고리를 선택해 보세요."
                action={<Button variant="ghost">필터 초기화</Button>}
              />
            </Card>
          </div>
          <div aria-busy="true" className="grid gap-3 sm:max-w-md">
            <span className="sr-only">불러오는 중</span>
            <Skeleton className="h-6 w-2/3" />
            <Skeleton className="h-4 w-full" />
            <Skeleton className="h-4 w-5/6" />
            <Skeleton className="h-24 w-full rounded-md" />
          </div>
          <Row label="Spinner">
            <Spinner label="불러오는 중" />
            <Spinner className="size-8 text-brand-600" label="크게 불러오는 중" />
          </Row>
        </Section>

        <Section id="s-stepper" title="Stepper / RadioCardGroup">
          <Stepper steps={["이메일", "인증", "닉네임", "비밀번호"]} current={2} />
          <Stepper variant="bar" steps={["이메일", "인증", "닉네임", "비밀번호"]} current={1} />
          <div className="grid gap-4 sm:grid-cols-2">
            <RadioCardGroup
              legend="일정 모드"
              name="mode"
              value={mode}
              onValueChange={setMode}
              options={[
                { value: "date", label: "데이트", description: "반나절 코스" },
                { value: "trip", label: "여행", description: "하루 이상" },
              ]}
            />
            <RadioCardGroup
              legend="결제 수단"
              name="method"
              columns={1}
              value={method}
              onValueChange={setMethod}
              options={[
                { value: "card", label: "카드" },
                { value: "bank", label: "계좌 이체", description: "영업일 기준 1일 소요" },
                { value: "x", label: "비활성", disabled: true },
              ]}
            />
          </div>
        </Section>

        <Section id="s-timeline" title="Timeline">
          <Timeline className="max-w-md">
            <TimelineStop
              time="12:00"
              name="성수 수제버거"
              type="food"
              selected
              onSelect={() => {}}
              meta={<><span className="inline-flex items-center gap-1"><Clock aria-hidden className="size-3.5" />90분</span><span className="inline-flex items-center gap-1"><MapPin aria-hidden className="size-3.5" />서울 성동구</span></>}
            />
            <TimelineHop>도보 0.6km · 9분</TimelineHop>
            <TimelineStop time="14:00" name="대림창고 갤러리" type="attraction" onSelect={() => {}} meta="서울 성동구 성수이로" />
            <TimelineHop>도보 0.3km · 5분</TimelineHop>
            <TimelineStop time="15:30" name="어니언 성수" type="cafe" meta="정적 항목(버튼 아님)" />
          </Timeline>
        </Section>

        <Section id="s-table" title="Table / KPI / Pagination">
          <div className="grid gap-4 sm:grid-cols-3">
            <KpiCard label="오늘 방문자" value="1,284" delta="+12.4%" trend="up" />
            <KpiCard label="API 비용" value="$18.20" delta="+4.1%" trend="up" invert />
            <KpiCard label="오류율" value="0.8%" delta="-0.3%p" trend="down" invert />
          </div>
          <TableContainer>
            <Table>
              <thead>
                <tr>
                  <Th>이름</Th>
                  <Th>상태</Th>
                  <Th sort={sort} onSort={() => setSort(sort === "asc" ? "desc" : "asc")} align="right">가입일</Th>
                  <Th align="right">일정 수</Th>
                </tr>
              </thead>
              <tbody>
                <Tr>
                  <Td><b className="block">Alice</b><span className="text-label text-fg-muted">alice@example.test</span></Td>
                  <Td><Badge variant="ok">활성</Badge></Td>
                  <Td align="right">2026-10-03</Td>
                  <Td align="right">12</Td>
                </Tr>
                <Tr selected>
                  <Td><b className="block">Bob</b><span className="text-label text-fg-muted">bob@example.test</span></Td>
                  <Td><Badge variant="bad" icon={CircleAlert}>정지</Badge></Td>
                  <Td align="right">2026-11-21</Td>
                  <Td align="right">3</Td>
                </Tr>
              </tbody>
            </Table>
            <Pagination page={page} pageCount={20} onPageChange={setPage} summary="총 398건" />
          </TableContainer>
        </Section>
      </div>
    </div>
  );
}

export function ComponentPreview() {
  return (
    <ToastProvider>
      <Content />
    </ToastProvider>
  );
}
