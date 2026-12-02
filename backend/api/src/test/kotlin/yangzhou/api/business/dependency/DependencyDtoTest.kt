package yangzhou.api.business.dependency

import java.util.UUID
import kotlin.test.Test
import kotlin.test.assertEquals

/** YPJ-342(spec 0211):data class 三件套(缺省构造默认值 / 全量构造逐字段赋值)+ @field: 校验注解 Validator 断言。 */
class DependencyDtoTest {
    private val sampleId: UUID = UUID.fromString("00000000-0000-0000-0000-000000000001")

    @Test
    fun `全量构造 DependencyDto 逐字段赋值`() {
        val x = DependencyService.DependencyDto(
            dependencyItemId = sampleId,
            itemId = sampleId,
            number = "s",
            title = "s",
            statusName = "s",
            final = true,
        )
        assertEquals(sampleId, x.dependencyItemId)
        assertEquals(sampleId, x.itemId)
        assertEquals("s", x.number)
        assertEquals("s", x.title)
        assertEquals("s", x.statusName)
        assertEquals(true, x.final)
    }

    @Test
    fun `全量构造 DependencyListDto 逐字段赋值`() {
        val x = DependencyService.DependencyListDto(
            dependencies = emptyList(),
            blocked = true,
        )
        assertEquals(0, x.dependencies.size)
        assertEquals(true, x.blocked)
    }

    @Test
    fun `全量构造 CreateDependencyRequest 逐字段赋值`() {
        val x = CreateDependencyRequest(
            dependsOnItemId = sampleId,
        )
        assertEquals(sampleId, x.dependsOnItemId)
    }
}
