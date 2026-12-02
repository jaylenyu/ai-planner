import { type ClassValue, clsx } from 'clsx';
import { extendTailwindMerge } from 'tailwind-merge';

// globals.css 의 @theme 에 등록한 커스텀 글자 크기/모서리/그림자 이름을 tailwind-merge 에 알려 준다.
// 알리지 않으면 text-caption 같은 크기 클래스를 "색"으로 오인해
// text-(color:--c) 나 text-fg 와 함께 쓸 때 둘 중 하나가 지워진다.
const twMerge = extendTailwindMerge({
  extend: {
    classGroups: {
      'font-size': [{ text: ['display', 'h1', 'h2', 'h3', 'body-lg', 'body', 'cell', 'caption', 'label'] }],
      rounded: [{ rounded: ['xs', 'btn', 'chip', 'pill'] }],
      shadow: [{ shadow: ['card', 'pop', 'btn'] }],
    },
  },
});

export function cn(...inputs: ClassValue[]) {
  return twMerge(clsx(inputs));
}
