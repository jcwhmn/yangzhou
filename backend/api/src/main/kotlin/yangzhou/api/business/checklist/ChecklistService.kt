package yangzhou.api.business.checklist

import jakarta.validation.constraints.NotBlank
import org.springframework.stereotype.Service
import org.springframework.transaction.annotation.Transactional
import yangzhou.api.error.BadRequestException
import yangzhou.api.error.NotFoundException
import yangzhou.persistence.ChecklistItem
import yangzhou.persistence.repository.ChecklistItemRepository
import yangzhou.persistence.repository.ItemRepository
import java.time.Instant
import java.util.UUID

/** V9-S5 检查清单:item 内步骤条目(text + done),随 item 级联删。 */
@Service
class ChecklistService(
    private val checklists: ChecklistItemRepository,
    private val items: ItemRepository,
    private val projectGuard: yangzhou.api.guard.ProjectGuard,
    // spec 0273(YPJ-418):加/删条目留痕(勾选/改文本不留)
    private val activityLogger: yangzhou.api.business.item.ItemActivityLogger,
    private val memberService: yangzhou.api.business.member.MemberService,
) {
    data class EntryDto(
        val checklistItemId: UUID,
        val text: String,
        val done: Boolean,
    )

    data class ChecklistDto(
        val entries: List<EntryDto>,
        val doneCount: Int,
        val totalCount: Int,
    )

    fun list(itemObjectId: UUID): ChecklistDto {
        val item = items.findByObjectId(itemObjectId) ?: throw NotFoundException("item 不存在")
        projectGuard.requireMember(item.projectObjectId) // 行 6/7:项目内成员可读
        return toDto(checklists.findByItemObjectIdOrderByPositionAscIdAsc(item.objectId!!))
    }

    @Transactional
    fun add(
        itemObjectId: UUID,
        text: String,
    ): EntryDto {
        val item = items.findByObjectId(itemObjectId) ?: throw NotFoundException("item 不存在")
        projectGuard.requireMember(item.projectObjectId) // 行 10:item 级作业
        val position = checklists.findByItemObjectIdOrderByPositionAscIdAsc(item.objectId!!).maxOfOrNull { it.position + 1 } ?: 0
        val saved =
            checklists.save(
                ChecklistItem(itemObjectId = item.objectId!!, text = text.trim(), position = position),
            )
        activityLogger.log(item.objectId!!, "checklist_added", null, saved.text, memberService.current().objectId!!)
        return EntryDto(saved.objectId, saved.text, saved.done)
    }

    @Transactional
    fun update(
        entryObjectId: UUID,
        text: String?,
        done: Boolean?,
    ): EntryDto {
        val entry = checklists.findByObjectId(entryObjectId) ?: throw NotFoundException("条目不存在")
        projectGuard.requireMember(items.findByObjectId(entry.itemObjectId)?.projectObjectId ?: throw NotFoundException("item 不存在")) // 行 10:item 级作业
        val newDone = done ?: entry.done
        val newText =
            when {
                text == null -> entry.text
                text.isBlank() -> throw BadRequestException("text 不能为空")
                else -> text.trim()
            }
        val saved = checklists.save(entry.copy(text = newText, done = newDone, updatedAt = Instant.now()))
        return EntryDto(saved.objectId, saved.text, saved.done)
    }

    @Transactional
    fun remove(entryObjectId: UUID) {
        val entry = checklists.findByObjectId(entryObjectId) ?: throw NotFoundException("条目不存在")
        val item = items.findByObjectId(entry.itemObjectId) ?: throw NotFoundException("item 不存在")
        projectGuard.requireMember(item.projectObjectId) // 行 10:item 级作业
        checklists.delete(entry)
        activityLogger.log(item.objectId!!, "checklist_removed", entry.text, null, memberService.current().objectId!!)
    }

    private fun toDto(rows: List<ChecklistItem>): ChecklistDto = ChecklistDto(
        entries = rows.map { EntryDto(it.objectId, it.text, it.done) },
        doneCount = rows.count { it.done },
        totalCount = rows.size,
    )
}

data class UpsertChecklistRequest(
    @field:NotBlank val text: String,
)

data class PatchChecklistRequest(
    val text: String? = null,
    val done: Boolean? = null,
)
