package yangzhou.api.business.release

import jakarta.validation.Validation
import jakarta.validation.Validator
import java.time.Instant
import java.util.UUID
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** YPJ-342(spec 0211):data class 三件套(缺省构造默认值 / 全量构造逐字段赋值)+ @field: 校验注解 Validator 断言。 */
class ReleaseDtoTest {
    private val sampleId: UUID = UUID.fromString("00000000-0000-0000-0000-000000000001")
    private val validator: Validator = Validation.buildDefaultValidatorFactory().validator

    @Test
    fun `缺省构造 CreateReleaseRequest 取默认值`() {
        val x = CreateReleaseRequest(name = "s")
        assertEquals("s", x.name)
        assertNull(x.version)
        assertNull(x.stage)
        assertNull(x.targetDate)
        assertNull(x.status)
        assertNull(x.releasedDate)
    }

    @Test
    fun `全量构造 CreateReleaseRequest 逐字段赋值`() {
        val x = CreateReleaseRequest(
            name = "s",
            version = "s",
            stage = "s",
            targetDate = "s",
            status = "s",
            releasedDate = "s",
        )
        assertEquals("s", x.name)
        assertEquals("s", x.version)
        assertEquals("s", x.stage)
        assertEquals("s", x.targetDate)
        assertEquals("s", x.status)
        assertEquals("s", x.releasedDate)
    }

    @Test
    fun `CreateReleaseRequest 全量合法值通过校验`() {
        val x = CreateReleaseRequest(
            name = "s",
            version = "s",
            stage = "s",
            targetDate = "s",
            status = "s",
            releasedDate = "s",
        )
        assertTrue(validator.validate(x).isEmpty())
    }

    @Test
    fun `CreateReleaseRequest 的 name 被 NotBlank 拒`() {
        val x = CreateReleaseRequest(
            name = " ",
            version = "s",
            stage = "s",
            targetDate = "s",
            status = "s",
            releasedDate = "s",
        )
        val violations = validator.validate(x)
        assertTrue(violations.any { it.propertyPath.toString() == "name" })
    }

    @Test
    fun `缺省构造 UpdateReleaseRequest 取默认值`() {
        val x = UpdateReleaseRequest()
        assertNull(x.name)
        assertNull(x.version)
        assertNull(x.stage)
        assertNull(x.status)
        assertNull(x.targetDate)
        assertNull(x.releasedDate)
    }

    @Test
    fun `全量构造 UpdateReleaseRequest 逐字段赋值`() {
        val x = UpdateReleaseRequest(
            name = "s",
            version = "s",
            stage = "s",
            status = "s",
            targetDate = "s",
            releasedDate = "s",
        )
        assertEquals("s", x.name)
        assertEquals("s", x.version)
        assertEquals("s", x.stage)
        assertEquals("s", x.status)
        assertEquals("s", x.targetDate)
        assertEquals("s", x.releasedDate)
    }

    @Test
    fun `缺省构造 ReleaseMembershipDto 取默认值`() {
        val x = ReleaseMembershipDto()
        assertNull(x.releaseId)
        assertNull(x.releaseName)
    }

    @Test
    fun `全量构造 ReleaseMembershipDto 逐字段赋值`() {
        val x = ReleaseMembershipDto(
            releaseId = sampleId,
            releaseName = "s",
        )
        assertEquals(sampleId, x.releaseId)
        assertEquals("s", x.releaseName)
    }

    @Test
    fun `缺省构造 SetReleaseMembershipRequest 取默认值`() {
        val x = SetReleaseMembershipRequest()
        assertNull(x.releaseId)
    }

    @Test
    fun `全量构造 SetReleaseMembershipRequest 逐字段赋值`() {
        val x = SetReleaseMembershipRequest(
            releaseId = sampleId,
        )
        assertEquals(sampleId, x.releaseId)
    }

    @Test
    fun `缺省构造 ReleaseDto 取默认值`() {
        val x = ReleaseService.ReleaseDto(releaseId = sampleId, name = "s", status = "s", createdAt = "s")
        assertEquals(sampleId, x.releaseId)
        assertEquals("s", x.name)
        assertNull(x.version)
        assertNull(x.stage)
        assertEquals("s", x.status)
        assertNull(x.targetDate)
        assertNull(x.releasedDate)
        assertEquals("s", x.createdAt)
        assertFalse(x.overdue)
        assertEquals(0, x.doneCount)
        assertEquals(0, x.totalCount)
    }

    @Test
    fun `全量构造 ReleaseDto 逐字段赋值`() {
        val x = ReleaseService.ReleaseDto(
            releaseId = sampleId,
            name = "s",
            version = "s",
            stage = "s",
            status = "s",
            targetDate = "s",
            releasedDate = "s",
            createdAt = "s",
            overdue = true,
            doneCount = 7,
            totalCount = 7,
        )
        assertEquals(sampleId, x.releaseId)
        assertEquals("s", x.name)
        assertEquals("s", x.version)
        assertEquals("s", x.stage)
        assertEquals("s", x.status)
        assertEquals("s", x.targetDate)
        assertEquals("s", x.releasedDate)
        assertEquals("s", x.createdAt)
        assertEquals(true, x.overdue)
        assertEquals(7, x.doneCount)
        assertEquals(7, x.totalCount)
    }

    @Test
    fun `缺省构造 ReleaseItemHistoryDto 取默认值`() {
        val x = ReleaseService.ReleaseItemHistoryDto(itemObjectId = sampleId, itemName = "s", action = "s", createdAt = Instant.parse("2026-12-02T00:00:00Z"))
        assertEquals(sampleId, x.itemObjectId)
        assertEquals("s", x.itemName)
        assertEquals("s", x.action)
        assertNull(x.actorMemberObjectId)
        assertNull(x.actorName)
        assertEquals(Instant.parse("2026-12-02T00:00:00Z"), x.createdAt)
    }

    @Test
    fun `全量构造 ReleaseItemHistoryDto 逐字段赋值`() {
        val x = ReleaseService.ReleaseItemHistoryDto(
            itemObjectId = sampleId,
            itemName = "s",
            action = "s",
            actorMemberObjectId = sampleId,
            actorName = "s",
            createdAt = Instant.parse("2026-12-02T00:00:00Z"),
        )
        assertEquals(sampleId, x.itemObjectId)
        assertEquals("s", x.itemName)
        assertEquals("s", x.action)
        assertEquals(sampleId, x.actorMemberObjectId)
        assertEquals("s", x.actorName)
        assertEquals(Instant.parse("2026-12-02T00:00:00Z"), x.createdAt)
    }
}
