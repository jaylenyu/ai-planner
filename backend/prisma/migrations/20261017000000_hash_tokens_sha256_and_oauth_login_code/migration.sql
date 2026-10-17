-- 토큰 저장 방식을 bcrypt → SHA-256으로 변경. 기존 bcrypt 해시는 조회할 수 없으므로 삭제한다.
-- (기존 로그인 세션은 1회 재로그인 필요, 미사용 비밀번호 재설정 링크는 무효화)
DELETE FROM "RefreshToken";
DELETE FROM "PasswordResetToken";

-- CreateTable
CREATE TABLE "OAuthLoginCode" (
    "id" TEXT NOT NULL,
    "code" TEXT NOT NULL,
    "userId" TEXT NOT NULL,
    "expiresAt" TIMESTAMP(3) NOT NULL,
    "createdAt" TIMESTAMP(3) NOT NULL DEFAULT CURRENT_TIMESTAMP,

    CONSTRAINT "OAuthLoginCode_pkey" PRIMARY KEY ("id")
);

-- CreateIndex
CREATE UNIQUE INDEX "OAuthLoginCode_code_key" ON "OAuthLoginCode"("code");

-- AddForeignKey
ALTER TABLE "OAuthLoginCode" ADD CONSTRAINT "OAuthLoginCode_userId_fkey" FOREIGN KEY ("userId") REFERENCES "User"("id") ON DELETE CASCADE ON UPDATE CASCADE;
