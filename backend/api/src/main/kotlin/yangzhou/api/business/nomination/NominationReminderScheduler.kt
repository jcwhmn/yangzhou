package yangzhou.api.business.nomination

import org.springframework.beans.factory.annotation.Value
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty
import org.springframework.scheduling.annotation.Scheduled
import org.springframework.stereotype.Component

/**
 * spec 0428 §4(YPJ-660):无 owner 兜底提醒入口(默认 5 分钟一轮;yaml 可关/调频/改阈值,同 WorkTimeScheduler 样板)。
 * 只发提醒——到期判定仍走 [NominationService] 读路径惰性过期,不做常驻过期扫描(spec 0428 §2)。
 */
@Component
@ConditionalOnProperty(prefix = "yangzhou.nomination", name = ["remind-enabled"], havingValue = "true", matchIfMissing = true)
class NominationReminderScheduler(
    private val nominationService: NominationService,
    @Value("\${yangzhou.nomination.remind-hours:24}") private val remindHours: Double,
) {
    @Scheduled(
        fixedDelayString = "\${yangzhou.nomination.remind-interval-ms:300000}",
        initialDelayString = "\${yangzhou.nomination.remind-interval-ms:300000}",
    )
    fun remindUnowned() = nominationService.remindUnowned(remindHours)
}
