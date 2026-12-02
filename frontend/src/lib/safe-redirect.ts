/**
 * `redirect` 쿼리 같은 외부 입력을 내부 경로로만 허용한다(open redirect 방지).
 * 허용: `/` 로 시작하는 경로. 거부: `//`(프로토콜 상대), `\` 와 `%5c`(브라우저가 `/` 로 해석),
 * 스킴(`https:`, `javascript:` 등 `/` 로 시작하지 않는 값), 제어문자, 인코딩을 한 번 풀었을 때
 * 위 조건에 걸리는 값. 거부하면 fallback 을 돌려준다.
 */
export function safeRedirectPath(raw: string | null | undefined, fallback = '/plan'): string {
  if (!raw) return fallback;
  if (/%5c/i.test(raw)) return fallback;
  let decoded: string;
  try {
    decoded = decodeURIComponent(raw);
  } catch {
    return fallback;
  }
  for (const value of [raw, decoded]) {
    if (!value.startsWith('/')) return fallback;
    if (value.startsWith('//') || value.includes('\\')) return fallback;
    // eslint-disable-next-line no-control-regex
    if (/[\u0000-\u001f\u007f]/.test(value)) return fallback;
  }
  return raw;
}
