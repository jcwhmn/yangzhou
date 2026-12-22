package yangzhou.api.business.contenttemplate

import io.mockk.every
import io.mockk.mockk
import io.mockk.verify
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Nested
import org.junit.jupiter.api.Test
import yangzhou.api.config.SlashReservedAliases
import yangzhou.api.error.BadRequestException
import yangzhou.api.error.ForbiddenException
import yangzhou.api.error.NotFoundException
import yangzhou.api.guard.AdminGuard
import yangzhou.markdown.ContentPolicy
import yangzhou.markdown.MarkdownContentValidator
import yangzhou.persistence.ContentTemplate
import yangzhou.persistence.repository.ContentTemplateRepository
import java.util.UUID
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith

/** spec 0392(YPJ-647):模板 service 校验链分支(保留字/重复/M1-1/enabledOnly 权限)。 */
class ContentTemplateServiceUnitTest {
    private val templates = mockk<ContentTemplateRepository>(relaxed = true)
    private val adminGuard = mockk<AdminGuard>(relaxed = true)
    private val validator = MarkdownContentValidator(ContentPolicy.load())

    private val service = ContentTemplateService(templates, adminGuard, validator)

    private val request =
        UpsertContentTemplateRequest(
            alias = "standup",
            name = "站会",
            content = "## 站会",
        )

    @BeforeEach
    fun allowAdmin() {
        every { adminGuard.requireAdmin() }.returns(Unit)
    }

    private fun aRow(
        alias: String = "standup",
        objectId: UUID = UUID(0, 1),
        sortOrder: Int = 0,
        enabled: Boolean = true,
    ): ContentTemplate = ContentTemplate(
        id = 1L,
        objectId = objectId,
        alias = alias,
        name = "n",
        content = "c",
        sortOrder = sortOrder,
        enabled = enabled,
    )

    @Nested
    inner class list {
        @Test
        fun `should list enabled only by default`() {
            every { templates.findAllByEnabledTrueOrderBySortOrderAscIdAsc() } returns listOf(aRow())
            assertEquals(1, service.list(enabledOnly = true).size)
        }

        @Test
        fun `should require admin for enabledOnly false`() {
            every { adminGuard.requireAdmin() } throws ForbiddenException("x")
            assertFailsWith<ForbiddenException> { service.list(enabledOnly = false) }
            verify(exactly = 0) { templates.findAllByOrderBySortOrderAscIdAsc() }
        }

        @Test
        fun `should list all for admin with enabledOnly false`() {
            every { templates.findAllByOrderBySortOrderAscIdAsc() } returns listOf(aRow(enabled = false))
            assertEquals(1, service.list(enabledOnly = false).size)
        }
    }

    @Nested
    inner class create {
        @Test
        fun `should default sortOrder and enabled when absent`() {
            every { templates.findByAliasIgnoreCase("standup") } returns null
            every { templates.save(any()) } returnsArgument 0
            val dto = service.create(request)
            assertEquals(0, dto.sortOrder)
            assertEquals(true, dto.enabled)
        }

        @Test
        fun `should keep explicit sortOrder and enabled`() {
            every { templates.findByAliasIgnoreCase("standup") } returns null
            every { templates.save(any()) } returnsArgument 0
            val dto =
                service.create(
                    request.copy(sortOrder = 7, enabled = false),
                )
            assertEquals(7, dto.sortOrder)
            assertEquals(false, dto.enabled)
        }

        @Test
        fun `should reject reserved alias`() {
            val reserved = SlashReservedAliases.ALIASES.first()
            assertFailsWith<BadRequestException> { service.create(request.copy(alias = reserved)) }
        }

        @Test
        fun `should reject taken alias`() {
            every { templates.findByAliasIgnoreCase("standup") } returns aRow()
            assertFailsWith<BadRequestException> { service.create(request) }
        }

        @Test
        fun `should reject content violating m1_1`() {
            every { templates.findByAliasIgnoreCase("standup") } returns null
            assertFailsWith<BadRequestException> {
                service.create(request.copy(content = "[x](data:text/html,<script>)"))
            }
        }
    }

    @Nested
    inner class update {
        @Test
        fun `should keep absent sortOrder and enabled`() {
            val row = aRow(sortOrder = 2, enabled = false)
            every { templates.findByObjectId(row.objectId!!) } returns row
            every { templates.existsByAliasIgnoreCaseAndObjectIdNot("standup", row.objectId) } returns false
            every { templates.save(any()) } returnsArgument 0
            val dto = service.update(row.objectId!!, request)
            assertEquals(2, dto.sortOrder)
            assertEquals(false, dto.enabled)
        }

        @Test
        fun `should reject unknown template with 404`() {
            val id = UUID(0, 9)
            every { templates.findByObjectId(id) } returns null
            assertFailsWith<NotFoundException> { service.update(id, request) }
        }

        @Test
        fun `should reject alias taken by other`() {
            val row = aRow()
            every { templates.findByObjectId(row.objectId!!) } returns row
            every { templates.existsByAliasIgnoreCaseAndObjectIdNot("standup", row.objectId) } returns true
            assertFailsWith<BadRequestException> { service.update(row.objectId!!, request) }
        }
    }

    @Nested
    inner class remove {
        @Test
        fun `should delete existing`() {
            val row = aRow()
            every { templates.findByObjectId(row.objectId!!) } returns row
            service.remove(row.objectId!!)
            verify(exactly = 1) { templates.delete(row) }
        }

        @Test
        fun `should reject unknown template with 404`() {
            val id = UUID(0, 9)
            every { templates.findByObjectId(id) } returns null
            assertFailsWith<NotFoundException> { service.remove(id) }
        }
    }
}
