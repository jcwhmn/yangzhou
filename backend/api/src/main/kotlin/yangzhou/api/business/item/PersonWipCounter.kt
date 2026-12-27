package yangzhou.api.business.item

import org.springframework.stereotype.Component
import yangzhou.persistence.StatusType
import yangzhou.persistence.repository.ItemRepository
import yangzhou.persistence.repository.StatusRepository
import java.util.UUID

/** spec 0427(YPJ-659):人 WIP 计数共享口径——开工闸(排除当前票)与提名候选(含当前票)同源。 */
@Component
class PersonWipCounter(
    private val items: ItemRepository,
    private val statuses: StatusRepository,
) {
    companion object {
        /** YPJ-474(spec 0291):每人并行上限(v1 固定 2,项目级不可配)。 */
        const val PERSON_WIP_LIMIT = 2

        /** YPJ-559(spec 0330):In Review 列不计入人 WIP(本项目三态工作流固定列名)。 */
        const val IN_REVIEW_STATUS_NAME = "In Review"
    }

    fun countActive(
        projectObjectId: UUID,
        assigneeObjectId: UUID,
        excludeItemObjectId: UUID? = null,
    ): Int {
        val activeStatusIds =
            statuses
                .findByProjectObjectIdOrderByPosition(projectObjectId)
                .filter { it.statusType == StatusType.ACTIVE && it.name != IN_REVIEW_STATUS_NAME }
                .map { it.objectId }
                .toSet()
        if (activeStatusIds.isEmpty()) return 0
        return items
            .findByAssigneeObjectIdAndDeletedAtIsNull(assigneeObjectId)
            .count {
                it.projectObjectId == projectObjectId &&
                    it.objectId != excludeItemObjectId &&
                    it.statusObjectId in activeStatusIds &&
                    // YPJ-525:伞票=有未删子票的父票,自己无实现,不占额度
                    !items.existsByParentObjectIdAndDeletedAtIsNull(it.objectId!!)
            }
    }
}
