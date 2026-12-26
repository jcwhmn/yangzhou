package yangzhou.api.business.nomination

import yangzhou.api.error.ConflictException
import java.time.Instant

/** spec 0422 §5.1:提名状态 × 动作真值表——状态机单点,非法迁移统一 NOMINATION_NOT_PENDING。 */
enum class NominationStatus {
    PENDING,
    ACCEPTED,
    DECLINED,
    CANCELLED,
    EXPIRED,
}

enum class NominationAction {
    ACCEPT,
    DECLINE,
    CANCEL,
    EXPIRE,
}

object NominationStateMachine {
    const val ERR_NOT_PENDING = "NOMINATION_NOT_PENDING"
    const val ERR_EXPIRED = "NOMINATION_EXPIRED"

    /**
     * (from, action, now, expiresAt) → to。
     * 惰性过期:pending 且 expires_at < now 时任何动作先判过期(spec §6.4 优先惰性,零常驻任务)。
     * 非 pending 一律 NOMINATION_NOT_PENDING(重复 accept 由调用方先读当前态做幂等返回,这里不区分)。
     */
    fun transition(
        from: NominationStatus,
        action: NominationAction,
        now: Instant,
        expiresAt: Instant?,
    ): NominationStatus {
        if (from != NominationStatus.PENDING) throw ConflictException(ERR_NOT_PENDING)
        if (expiresAt != null && expiresAt.isBefore(now)) throw ConflictException(ERR_EXPIRED)
        return when (action) {
            NominationAction.ACCEPT -> NominationStatus.ACCEPTED
            NominationAction.DECLINE -> NominationStatus.DECLINED
            NominationAction.CANCEL -> NominationStatus.CANCELLED
            NominationAction.EXPIRE -> NominationStatus.EXPIRED
        }
    }
}
