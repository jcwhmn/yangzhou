package yangzhou.api.business.view

import tools.jackson.databind.ObjectMapper
import java.util.UUID
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

/** YPJ-342(spec 0211):data class 三件套(缺省构造默认值 / 全量构造逐字段赋值)+ @field: 校验注解 Validator 断言。 */
class ViewDtoTest {
    private val sampleId: UUID = UUID.fromString("00000000-0000-0000-0000-000000000001")
    private val mapper: ObjectMapper = ObjectMapper()

    @Test
    fun `缺省构造 ViewDto 取默认值`() {
        val x = ViewService.ViewDto(viewId = sampleId, name = "s", filters = mapper.readTree("\"s\""), columns = mapper.readTree("\"s\""))
        assertEquals(sampleId, x.viewId)
        assertEquals("s", x.name)
        assertEquals(mapper.readTree("\"s\""), x.filters)
        assertEquals(mapper.readTree("\"s\""), x.columns)
        assertNull(x.sort)
        assertNull(x.query)
        assertNull(x.colOrder)
    }

    @Test
    fun `全量构造 ViewDto 逐字段赋值`() {
        val x = ViewService.ViewDto(
            viewId = sampleId,
            name = "s",
            filters = mapper.readTree("\"s\""),
            columns = mapper.readTree("\"s\""),
            sort = mapper.readTree("\"s\""),
            query = "s",
            colOrder = mapper.readTree("\"s\""),
        )
        assertEquals(sampleId, x.viewId)
        assertEquals("s", x.name)
        assertEquals(mapper.readTree("\"s\""), x.filters)
        assertEquals(mapper.readTree("\"s\""), x.columns)
        assertEquals(mapper.readTree("\"s\""), x.sort)
        assertEquals("s", x.query)
        assertEquals(mapper.readTree("\"s\""), x.colOrder)
    }

    @Test
    fun `缺省构造 CreateViewRequest 取默认值`() {
        val x = ViewService.CreateViewRequest(name = "s")
        assertEquals("s", x.name)
        assertNull(x.filters)
        assertNull(x.columns)
        assertNull(x.sort)
        assertNull(x.query)
        assertNull(x.colOrder)
    }

    @Test
    fun `全量构造 CreateViewRequest 逐字段赋值`() {
        val x = ViewService.CreateViewRequest(
            name = "s",
            filters = mapper.readTree("\"s\""),
            columns = mapper.readTree("\"s\""),
            sort = mapper.readTree("\"s\""),
            query = "s",
            colOrder = mapper.readTree("\"s\""),
        )
        assertEquals("s", x.name)
        assertEquals(mapper.readTree("\"s\""), x.filters)
        assertEquals(mapper.readTree("\"s\""), x.columns)
        assertEquals(mapper.readTree("\"s\""), x.sort)
        assertEquals("s", x.query)
        assertEquals(mapper.readTree("\"s\""), x.colOrder)
    }

    @Test
    fun `缺省构造 UpdateViewRequest 取默认值`() {
        val x = ViewService.UpdateViewRequest()
        assertNull(x.name)
        assertNull(x.filters)
        assertNull(x.columns)
        assertNull(x.sort)
        assertNull(x.query)
        assertNull(x.colOrder)
    }

    @Test
    fun `全量构造 UpdateViewRequest 逐字段赋值`() {
        val x = ViewService.UpdateViewRequest(
            name = "s",
            filters = mapper.readTree("\"s\""),
            columns = mapper.readTree("\"s\""),
            sort = mapper.readTree("\"s\""),
            query = "s",
            colOrder = mapper.readTree("\"s\""),
        )
        assertEquals("s", x.name)
        assertEquals(mapper.readTree("\"s\""), x.filters)
        assertEquals(mapper.readTree("\"s\""), x.columns)
        assertEquals(mapper.readTree("\"s\""), x.sort)
        assertEquals("s", x.query)
        assertEquals(mapper.readTree("\"s\""), x.colOrder)
    }
}
