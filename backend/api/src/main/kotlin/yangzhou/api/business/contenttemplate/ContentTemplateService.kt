package yangzhou.api.business.contenttemplate

import org.springframework.stereotype.Service
import org.springframework.transaction.annotation.Transactional
import yangzhou.api.config.SlashReservedAliases
import yangzhou.api.error.BadRequestException
import yangzhou.api.error.NotFoundException
import yangzhou.api.general.requireValid
import yangzhou.api.guard.AdminGuard
import yangzhou.markdown.ContentSurface
import yangzhou.markdown.MarkdownContentValidator
import yangzhou.persistence.ContentTemplate
import yangzhou.persistence.repository.ContentTemplateRepository
import java.time.Instant
import java.util.UUID

/**
 * spec 0392(YPJ-647):workspace 级内容模板 CRUD。
 * 读 = 登录成员(默认只回 enabled);写 = workspace admin(AdminGuard 单缝)。
 * 校验链:Bean Validation 形状 → 保留字 → 别名唯一(大小写不敏感)→ M1-1 内容校验 → 落库。
 */
@Service
class ContentTemplateService(
    private val templates: ContentTemplateRepository,
    private val adminGuard: AdminGuard,
    private val contentValidator: MarkdownContentValidator,
) {
    data class TemplateDto(
        val templateId: UUID,
        val alias: String,
        val name: String,
        val content: String,
        val sortOrder: Int,
        val enabled: Boolean,
        val createdAt: Instant,
        val updatedAt: Instant,
    )

    fun list(enabledOnly: Boolean): List<TemplateDto> {
        if (!enabledOnly) adminGuard.requireAdmin()
        val rows =
            if (enabledOnly) {
                templates.findAllByEnabledTrueOrderBySortOrderAscIdAsc()
            } else {
                templates.findAllByOrderBySortOrderAscIdAsc()
            }
        return rows.map { toDto(it) }
    }

    @Transactional
    fun create(request: UpsertContentTemplateRequest): TemplateDto {
        adminGuard.requireAdmin()
        val alias = normalizeAlias(request.alias)
        requireUsableAlias(alias, null)
        contentValidator.requireValid(ContentSurface.DESCRIPTION, request.content, "content")
        val saved =
            templates.save(
                ContentTemplate(
                    alias = alias,
                    name = request.name.trim(),
                    content = request.content,
                    sortOrder = request.sortOrder ?: 0,
                    enabled = request.enabled ?: true,
                ),
            )
        return toDto(saved)
    }

    @Transactional
    fun update(
        objectId: UUID,
        request: UpsertContentTemplateRequest,
    ): TemplateDto {
        adminGuard.requireAdmin()
        val row = templates.findByObjectId(objectId) ?: throw NotFoundException("模板不存在")
        val alias = normalizeAlias(request.alias)
        requireUsableAlias(alias, row.objectId)
        contentValidator.requireValid(ContentSurface.DESCRIPTION, request.content, "content")
        val saved =
            templates.save(
                row.copy(
                    alias = alias,
                    name = request.name.trim(),
                    content = request.content,
                    sortOrder = request.sortOrder ?: row.sortOrder,
                    enabled = request.enabled ?: row.enabled,
                    updatedAt = Instant.now(),
                ),
            )
        return toDto(saved)
    }

    @Transactional
    fun remove(objectId: UUID) {
        adminGuard.requireAdmin()
        val row = templates.findByObjectId(objectId) ?: throw NotFoundException("模板不存在")
        templates.delete(row)
    }

    /** 保留字与重复别名判定(校验链 ②③);exclude = 更新时排除自身。 */
    private fun requireUsableAlias(
        alias: String,
        exclude: UUID?,
    ) {
        if (alias in SlashReservedAliases.ALIASES) {
            throw BadRequestException("alias 与内置命令冲突", mapOf("alias" to "「$alias」是内置命令关键字,不可占用"))
        }
        val taken =
            if (exclude == null) {
                templates.findByAliasIgnoreCase(alias) != null
            } else {
                templates.existsByAliasIgnoreCaseAndObjectIdNot(alias, exclude)
            }
        if (taken) throw BadRequestException("alias 已被占用", mapOf("alias" to "「$alias」已被其他模板占用"))
    }

    private fun toDto(row: ContentTemplate) = TemplateDto(
        row.objectId!!,
        row.alias,
        row.name,
        row.content,
        row.sortOrder,
        row.enabled,
        row.createdAt,
        row.updatedAt,
    )
}

/** alias 归一化:trim + 小写(spec 0392;DB 唯一约束兜底,应用层是唯一写入口)。纯函数,service 与单测共用。 */
fun normalizeAlias(raw: String): String = raw.trim().lowercase()
