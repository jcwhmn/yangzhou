package yangzhou.api.security

import jakarta.servlet.FilterChain
import jakarta.servlet.http.HttpServletRequest
import jakarta.servlet.http.HttpServletResponse
import org.springframework.beans.factory.annotation.Value
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken
import org.springframework.security.core.context.SecurityContextHolder
import org.springframework.stereotype.Component
import org.springframework.web.filter.OncePerRequestFilter
import yangzhou.persistence.MemberStatus
import yangzhou.persistence.repository.MemberBlacklistRepository
import yangzhou.persistence.repository.MemberRepository
import yangzhou.persistence.repository.MemberTokenRepository
import java.time.Clock
import java.time.Instant
import java.util.UUID

/**
 * 请求链(spec 0177 §4.2):验签+exp → member 按 sub 存在(删号即拒)→ status == active(禁用即拒)
 * → 黑名单无有效行(expires_at > now 即拒;过期行顺带删,惰性清理 §4.3)→ principal=member.objectId。
 * 两次单行索引查询(spec §4.2 允许「实现定」);任一不过 → 不置身份,由 entry point 统一 401。
 * spec 0240 单点校验可用 `yangzhou.auth.single-session-enabled` 关闭:8082 测试实例关(多 client 共存),
 * 集成测试保持默认 true 守契约。
 */
@Component
class JwtAuthFilter(
    private val jwt: JwtService,
    private val members: MemberRepository,
    private val blacklists: MemberBlacklistRepository,
    private val memberTokens: MemberTokenRepository,
    private val clock: Clock,
    @Value("\${yangzhou.auth.single-session-enabled:true}") private val singleSessionEnabled: Boolean = true,
) : OncePerRequestFilter() {
    override fun doFilterInternal(
        request: HttpServletRequest,
        response: HttpServletResponse,
        chain: FilterChain,
    ) {
        request
            .getHeader("Authorization")
            ?.takeIf { it.startsWith("Bearer ") }
            ?.let { jwt.verify(it.removePrefix("Bearer ")) }
            ?.let { verified ->
                val member =
                    runCatching { UUID.fromString(verified.subject) }.getOrNull()
                        ?.let { members.findByObjectId(it) }
                if (member != null &&
                    member.status == MemberStatus.ACTIVE &&
                    !blacklisted(member.id!!, verified.issuedAt)
                ) {
                    if (singleSessionEnabled && !singleSessionOk(member.id!!, verified)) {
                        // YPJ-369(spec 0240 §8):可区分信号供 entry point 输出 SESSION_REPLACED
                        request.setAttribute("authRejectReason", "session-replaced")
                    } else {
                        SecurityContextHolder.getContext().authentication =
                            UsernamePasswordAuthenticationToken(member.objectId.toString(), null, emptyList())
                        // YPJ-574(spec 0340 §3.3):同请求 member 复用,MemberService.current() 优先读此属性
                        request.setAttribute("yangzhou.member", member)
                    }
                }
            }
        chain.doFilter(request, response)
    }

    /**
     * 单点登录(spec 0240):(member, clientType) 仅最新 jti 有效。无 jti/无注册行的存量 token
     * 放行至自然过期(部署兼容,spec 0240 §4)。
     */
    private fun singleSessionOk(
        memberId: Long,
        token: VerifiedToken,
    ): Boolean {
        val jti = token.jti ?: return true
        val clientType = token.clientType ?: return true
        val row = memberTokens.findByMemberIdAndClientType(memberId, ClientType.from(clientType).name) ?: return true
        return row.jti.toString().equals(jti, ignoreCase = true)
    }

    /**
     * 黑名单(spec 0177 §4.3,YPJ-368 方案 A fail-closed):只杀签发早于踢出时刻的 token——
     * 行未过期且踢出秒 **≥** token 签发秒即拒(两侧截秒:iat 本就是秒精度;created_at 微秒精度
     * 且 @CreatedDate 审计在 insert 会覆写显式值,截秒必须在比较处做)。同秒即拒:宁可误拒不放行,
     * 同秒重登的极小概率代价 = 多登一次;踢出后下一秒起重登的新 token 必须放行,否则禁用/重置/
     * 自助改密后重登即自锁到行过期(30d)。过期行无害,读时顺带删(惰性清理,无定时任务)。
     */
    private fun blacklisted(
        memberId: Long,
        tokenIssuedAt: Instant,
    ): Boolean {
        val row = blacklists.findByMemberId(memberId) ?: return false
        val kickSecond = row.createdAt.truncatedTo(java.time.temporal.ChronoUnit.SECONDS)
        if (row.expiresAt.isAfter(clock.instant()) && !kickSecond.isBefore(tokenIssuedAt)) return true
        if (!row.expiresAt.isAfter(clock.instant())) blacklists.delete(row)
        return false
    }
}
