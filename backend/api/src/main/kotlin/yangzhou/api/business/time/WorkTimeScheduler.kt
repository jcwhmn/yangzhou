package yangzhou.api.business.time

import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty
import org.springframework.scheduling.annotation.Scheduled
import org.springframework.stereotype.Component

/** spec 0254 v2(YPJ-271):工时定时重算入口;yaml 可关(reconcile-enabled)/调频(reconcile-interval-ms)。 */
@Component
@ConditionalOnProperty(prefix = "yangzhou.worktime", name = ["reconcile-enabled"], havingValue = "true", matchIfMissing = true)
class WorkTimeScheduler(
    private val workTime: WorkTimeEngine,
) {
    @Scheduled(
        fixedDelayString = "\${yangzhou.worktime.reconcile-interval-ms:300000}",
        initialDelayString = "\${yangzhou.worktime.reconcile-interval-ms:300000}",
    )
    fun reconcile() = workTime.reconcileAll()
}
