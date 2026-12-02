// "Before/After" screenshot capture for the redesign (dev tool, NOT a repo dependency).
//
// Playwright is intentionally not in package.json. Install it outside the repo and point PW_DIR at it:
//   mkdir -p "$TMPDIR/pw" && cd "$TMPDIR/pw" && npm init -y && npm i playwright && npx playwright install chromium
//   PW_DIR="$TMPDIR/pw" OUT_DIR=/some/dir node frontend/scripts/capture-screens.mjs
//
// Needs the local stack from docs/local-development.md (frontend :3000, Spring :4000, seeded Postgres).
// Env: PW_DIR (required), OUT_DIR (default ./screens), BASE_URL (default http://localhost:3000),
//      API_URL (default http://localhost:4000), ONLY (comma separated screen names), LABEL (subfolder, default "before").
// Requests to anything but localhost are aborted (no real calls to Naver / Toss / Turnstile / GA / Sentry);
// the list of blocked/failed requests per screen is written to <OUT_DIR>/<LABEL>/report.json.
import { createRequire } from 'node:module';
import path from 'node:path';
import fs from 'node:fs';

const PW_DIR = process.env.PW_DIR;
if (!PW_DIR) {
  console.error('PW_DIR is required (directory where `npm i playwright` was run)');
  process.exit(1);
}
const { chromium } = createRequire(path.join(PW_DIR, 'noop.js'))('playwright');

const BASE_URL = process.env.BASE_URL ?? 'http://localhost:3000';
const API_URL = process.env.API_URL ?? 'http://localhost:4000';
const OUT_DIR = path.resolve(process.env.OUT_DIR ?? 'screens', process.env.LABEL ?? 'before');
const ONLY = process.env.ONLY ? process.env.ONLY.split(',') : null;

// Local-only dummy accounts from backend-spring/contract-diff/seed.sql (password below).
const PASSWORD = 'Passw0rd!x';
const USER_EMAIL = 'alice@example.test';
const ADMIN_EMAIL = 'admin@example.test';
const PLAN_ID = '00000000-0000-4000-8000-000000000101';
const WORKSPACE_PLAN_ID = '00000000-0000-4000-8000-000000000105';

const VIEWPORTS = [
  { w: 375, h: 812 },
  { w: 768, h: 1024 },
  { w: 1280, h: 800 },
];

// auth: none | user | admin
const SCREENS = [
  { name: 'landing', path: '/', auth: 'none' },
  { name: 'login', path: '/login', auth: 'none' },
  { name: 'register', path: '/register', auth: 'none' },
  { name: 'forgot-password', path: '/forgot-password', auth: 'none' },
  { name: 'privacy', path: '/privacy', auth: 'none' },
  { name: 'terms', path: '/terms', auth: 'none' },
  { name: 'plan', path: '/plan', auth: 'user' },
  { name: 'library', path: '/library', auth: 'user' },
  { name: 'plan-detail', path: `/plans/${PLAN_ID}`, auth: 'user' },
  { name: 'dashboard', path: '/dashboard', auth: 'user' },
  { name: 'workspace', path: '/workspace', auth: 'user' },
  { name: 'workspace-plan-detail', path: `/workspace/plans/${WORKSPACE_PLAN_ID}`, auth: 'user' },
  { name: 'workspace-settings', path: '/workspace/settings', auth: 'user' },
  { name: 'settings', path: '/settings', auth: 'user' },
  { name: 'mypage', path: '/mypage', auth: 'user' },
  { name: 'subscribe', path: '/subscribe', auth: 'user' },
  { name: 'admin-login', path: '/admin/login', auth: 'none' },
  { name: 'admin-board', path: '/admin/board', auth: 'admin' },
  { name: 'admin-users', path: '/admin/users', auth: 'admin' },
  { name: 'admin-plans', path: '/admin/plans', auth: 'admin' },
  { name: 'admin-billing', path: '/admin/billing', auth: 'admin' },
  { name: 'admin-ops-api-usage', path: '/admin/ops/api-usage', auth: 'admin' },
  { name: 'admin-ops-cost', path: '/admin/ops/cost', auth: 'admin' },
];

const isLocal = (url) => {
  try {
    const h = new URL(url).hostname;
    return h === 'localhost' || h === '127.0.0.1';
  } catch {
    return true; // data:, blob:, about:
  }
};

async function apiLogin(email) {
  const res = await fetch(`${API_URL}/api/auth/login`, {
    method: 'POST',
    headers: { 'content-type': 'application/json' },
    body: JSON.stringify({ email, password: PASSWORD }),
  });
  if (!res.ok) throw new Error(`login ${email} -> ${res.status}`);
  return res.json();
}

async function newContext(browser, vp, auth, tokens) {
  const ctx = await browser.newContext({
    viewport: { width: vp.w, height: vp.h },
    deviceScaleFactor: 1,
    locale: 'ko-KR',
    timezoneId: 'Asia/Seoul',
    reducedMotion: 'reduce',
  });
  const blocked = [];
  await ctx.route('**/*', (route) => {
    const url = route.request().url();
    if (isLocal(url)) return route.continue();
    blocked.push(new URL(url).host);
    return route.abort();
  });
  if (auth === 'user') {
    await ctx.addCookies([
      { name: 'ai_planner_token', value: tokens.access_token, url: BASE_URL },
      { name: 'ai_planner_refresh', value: tokens.refresh_token, url: BASE_URL },
    ]);
    await ctx.addInitScript(([a, r]) => {
      localStorage.setItem('ai_planner_token', a);
      localStorage.setItem('ai_planner_refresh', r);
    }, [tokens.access_token, tokens.refresh_token]);
  }
  if (auth === 'admin') {
    const page = await ctx.newPage();
    await page.goto(`${BASE_URL}/admin/login`);
    await page.fill('input[type="email"]', ADMIN_EMAIL);
    await page.fill('input[type="password"]', PASSWORD);
    await Promise.all([
      page.waitForURL('**/admin/board**', { timeout: 30000 }),
      page.click('button[type="submit"]'),
    ]);
    await page.close();
  }
  return { ctx, blocked };
}

const browser = await chromium.launch();
const userTokens = await apiLogin(USER_EMAIL);
fs.mkdirSync(OUT_DIR, { recursive: true });
const report = {};

for (const auth of ['none', 'user', 'admin']) {
  const screens = SCREENS.filter((s) => s.auth === auth && (!ONLY || ONLY.includes(s.name)));
  if (!screens.length) continue;
  for (const vp of VIEWPORTS) {
    const { ctx, blocked } = await newContext(browser, vp, auth, userTokens);
    for (const s of screens) {
      const key = `${s.name}@${vp.w}`;
      const failed = [];
      const consoleErrors = [];
      const page = await ctx.newPage();
      page.on('console', (m) => m.type() === 'error' && consoleErrors.push(m.text().slice(0, 200)));
      page.on('pageerror', (e) => consoleErrors.push(`pageerror: ${String(e).slice(0, 200)}`));
      const blockedBefore = blocked.length;
      let status = null;
      try {
        const resp = await page.goto(BASE_URL + s.path, { waitUntil: 'load', timeout: 60000 });
        status = resp?.status() ?? null;
        await page.waitForLoadState('networkidle', { timeout: 15000 }).catch(() => failed.push('networkidle-timeout'));
        await page.waitForTimeout(800);
        await page.screenshot({
          path: path.join(OUT_DIR, `${s.name}-${vp.w}.png`),
          fullPage: true,
        });
      } catch (e) {
        failed.push(String(e).slice(0, 200));
      }
      report[key] = {
        status,
        finalUrl: page.url().replace(BASE_URL, ''),
        blockedHosts: [...new Set(blocked.slice(blockedBefore))],
        consoleErrors: consoleErrors.slice(0, 5),
        failed,
      };
      console.log(key, status, report[key].finalUrl, failed.join(',') || 'ok');
      await page.close();
    }
    await ctx.close();
  }
}

fs.writeFileSync(path.join(OUT_DIR, 'report.json'), JSON.stringify(report, null, 2));
await browser.close();
