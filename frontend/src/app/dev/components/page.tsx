import { notFound } from "next/navigation";
import { ComponentPreview } from "./ComponentPreview";

// 개발용 미리보기. 프로덕션 빌드/서버에서는 404.
export default function DevComponentsPage() {
  if (process.env.NODE_ENV === "production") notFound();
  return <ComponentPreview />;
}
