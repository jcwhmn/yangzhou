package yangzhou.api.business.invite

import org.springframework.stereotype.Service
import org.springframework.transaction.annotation.Transactional
import yangzhou.api.business.auth.RateLimiter
import yangzhou.api.error.ForbiddenException
import yangzhou.api.error.NotFoundException
import yangzhou.api.guard.ProjectGuard
import yangzhou.persistence.Invite
import yangzhou.persistence.repository.InviteRepository
import yangzhou.persistence.repository.ProjectRepository
import java.security.MessageDigest
import java.security.SecureRandom
import java.time.Clock
import java.time.Duration
import java.time.Instant
import java.util.Base64
import java.util.UUID

/** YPJ-292(spec 0248):lead 发邀请入池;token 只落 SHA-256,原文仅创建响应返回一次。YPJ-449(spec 0284):链接 token 走 URL fragment + TTL 48h。 */
@Service
class InviteService(
    private val invites: InviteRepository,
    private val projects: ProjectRepository,
    private val projectGuard: ProjectGuard,
    private val rateLimiter: RateLimiter,
    private val clock: Clock,
) {
    companion object {
        /** 开放决策 2(spec 0248):常量写死,不配置;7 天缩到 48h 见 spec 0284 §3.4。 */
        val VALIDITY: Duration = Duration.ofHours(48)
        private val RANDOM = SecureRandom()
    }

    data class InviteCreated(
        val inviteId: String,
        val url: String,
        val expiresAt: Instant,
    )

    data class InviteView(
        val inviteId: String,
        val createdBy: String,
        val createdAt: Instant,
        val expiresAt: Instant,
    )

    @Transactional
    fun create(
        projectKey: String,
        origin: String,
    ): InviteCreated {
        projectGuard.requireEditor(projectKey)
        // YPJ-467:按 lead 限速 20 次/小时(被劫持的编辑器会话不能批量刷邀请);只计成功创建,失败不烧额度
        val leadKey = "invite|${currentMemberObjectId()}"
        rateLimiter.check(leadKey, RateLimiter.INVITE_CREATE)
        val project = projects.findByKey(projectKey) ?: throw NotFoundException("项目不存在")
        val token = Base64.getUrlEncoder().withoutPadding().encodeToString(ByteArray(32).also(RANDOM::nextBytes))
        val invite =
            invites.save(
                Invite(
                    projectObjectId = project.objectId!!,
                    tokenHash = sha256Hex(token),
                    createdBy = currentMemberObjectId(),
                    expiresAt = Instant.now(clock).plus(VALIDITY),
                ),
            )
        rateLimiter.record(leadKey)
        return InviteCreated(invite.objectId.toString(), "$origin/register#token=$token", invite.expiresAt)
    }

    fun list(projectKey: String): List<InviteView> {
        projectGuard.requireEditor(projectKey)
        val project = projects.findByKey(projectKey) ?: throw NotFoundException("项目不存在")
        return invites.findByProjectObjectIdAndUsedAtIsNull(project.objectId!!)
            .map { InviteView(it.objectId.toString(), it.createdBy.toString(), it.createdAt, it.expiresAt) }
    }

    @Transactional
    fun revoke(
        projectKey: String,
        inviteId: String,
    ) {
        projectGuard.requireEditor(projectKey)
        val invite = invites.findByObjectId(UUID.fromString(inviteId)) ?: throw NotFoundException("邀请不存在")
        if (invite.projectObjectId != projects.findByKey(projectKey)?.objectId) throw NotFoundException("邀请不存在")
        if (invite.usedAt != null) throw yangzhou.api.error.ConflictException("邀请已使用,不可撤销")
        invites.deleteById(invite.id!!)
    }

    private fun currentMemberObjectId(): UUID {
        val principal =
            org.springframework.security.core.context.SecurityContextHolder.getContext().authentication?.principal as? String
                ?: throw ForbiddenException("未认证")
        return UUID.fromString(principal)
    }

    internal fun sha256Hex(value: String): String = MessageDigest.getInstance("SHA-256").digest(value.toByteArray()).joinToString("") { "%02x".format(it) }
}
