package yangzhou.api.business.item

import org.springframework.stereotype.Component
import yangzhou.persistence.ItemActivity
import yangzhou.persistence.repository.ItemActivityRepository
import java.util.UUID

/** spec 0273(YPJ-418):活动行唯一写入口。ItemService 私有 logActivity 委托到这里,清单/依赖也注入它。 */
@Component
class ItemActivityLogger(
    private val activityRepo: ItemActivityRepository,
) {
    fun log(
        itemObjectId: UUID,
        kind: String,
        oldValue: String?,
        newValue: String?,
        actorId: UUID?, // YPJ-553:联动无人工来源(webhook 路径)允许 null;列可空
        reason: String? = null, // spec 0275(YPJ-417):可选,既有调用点零改
    ) {
        activityRepo.save(
            ItemActivity(itemObjectId = itemObjectId, kind = kind, oldValue = oldValue, newValue = newValue, reason = reason, actorMemberObjectId = actorId),
        )
    }
}
