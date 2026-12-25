package yangzhou.api.business.participant

import org.slf4j.LoggerFactory
import org.springframework.boot.context.event.ApplicationReadyEvent
import org.springframework.context.event.EventListener
import org.springframework.stereotype.Service
import org.springframework.transaction.annotation.Transactional
import yangzhou.persistence.repository.ItemParticipantRepository

/**
 * spec 0424(YPJ-657):存量参与者回填(assignee / 活动 assigned·reassigned·claimed / 工时记工人 → developer,derived)。
 * 启动幂等执行(仿 PatPlaintextMigrator);三条 SQL 均以 NOT EXISTS(含软移出)防重,连跑两次零变化。
 */
@Service
class ParticipantBackfillService(
    private val participants: ItemParticipantRepository,
) {
    private val log = LoggerFactory.getLogger(ParticipantBackfillService::class.java)

    @EventListener(ApplicationReadyEvent::class)
    @Transactional
    fun run(): Int {
        val inserted = participants.backfillFromAssignee() + participants.backfillFromActivity() + participants.backfillFromTimeEntries()
        if (inserted > 0) log.info("参与者回填完成,新增 {} 行(derived/developer)", inserted)
        return inserted
    }
}
