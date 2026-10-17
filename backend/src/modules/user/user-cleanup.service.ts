import { Injectable, Logger } from '@nestjs/common';
import { Cron } from '@nestjs/schedule';
import { PrismaService } from '../../prisma/prisma.service';

@Injectable()
export class UserCleanupService {
  private readonly logger = new Logger(UserCleanupService.name);

  constructor(private readonly prisma: PrismaService) {}

  @Cron('30 18 * * *') // 03:30 KST = 18:30 UTC
  async deleteExpiredTokens() {
    if (process.env.SCHEDULER_ENABLED === 'false') {
      return;
    }

    const now = new Date();
    const [refresh, reset, oauthCodes] = await this.prisma.$transaction([
      this.prisma.refreshToken.deleteMany({
        where: { expiresAt: { lt: now } },
      }),
      this.prisma.passwordResetToken.deleteMany({
        where: { OR: [{ expiresAt: { lt: now } }, { used: true }] },
      }),
      this.prisma.oAuthLoginCode.deleteMany({
        where: { expiresAt: { lt: now } },
      }),
    ]);
    this.logger.log(
      `Deleted expired tokens: refresh=${refresh.count}, reset=${reset.count}, oauthCode=${oauthCodes.count}`,
    );
  }

  @Cron('0 18 * * *') // 03:00 KST = 18:00 UTC
  async hardDeleteExpiredUsers() {
    if (process.env.SCHEDULER_ENABLED === 'false') {
      return;
    }

    const cutoff = new Date(Date.now() - 30 * 24 * 60 * 60 * 1000);
    const users = await this.prisma.user.findMany({
      where: { deletedAt: { lt: cutoff } },
      select: { id: true },
      take: 200,
    });

    if (!users.length) return;

    this.logger.log(`Hard-deleting ${users.length} expired user(s)`);

    for (const { id } of users) {
      try {
        await this.prisma.$transaction([
          this.prisma.passwordResetToken.deleteMany({ where: { userId: id } }),
          this.prisma.refreshToken.deleteMany({ where: { userId: id } }),
          this.prisma.plan.deleteMany({ where: { userId: id } }),
          this.prisma.user.delete({ where: { id } }),
        ]);
        this.logger.log(`Hard-deleted user ${id}`);
      } catch (e) {
        this.logger.error(`Hard-delete failed for user ${id}:`, e);
      }
    }
  }
}
