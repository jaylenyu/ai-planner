export type ThemePreference = 'system' | 'light' | 'dark';

export const THEME_STORAGE_KEY = 'theme';

// <head> 에 인라인으로 넣어 첫 페인트 전에 실행한다 (깜박임 방지).
// light/dark 는 data-theme 로 고정하고, system(또는 값 없음)은 속성을 지워 CSS 의 prefers-color-scheme 이 따르게 한다.
export const THEME_INIT_SCRIPT = `(function(){try{var t=localStorage.getItem('${THEME_STORAGE_KEY}');var r=document.documentElement;if(t==='light'||t==='dark'){r.setAttribute('data-theme',t);}else{r.removeAttribute('data-theme');}}catch(e){}})();`;
