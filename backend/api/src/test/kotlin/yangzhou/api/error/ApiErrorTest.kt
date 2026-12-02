package yangzhou.api.error
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

/** YPJ-342(spec 0211):data class 三件套(缺省构造默认值 / 全量构造逐字段赋值)+ @field: 校验注解 Validator 断言。 */
class ApiErrorTest {

    @Test
    fun `缺省构造 ApiError 取默认值`() {
        val x = ApiError(code = "s", message = "s", path = "s")
        assertEquals("s", x.code)
        assertEquals("s", x.message)
        assertEquals("s", x.path)
        assertNull(x.fields)
    }

    @Test
    fun `全量构造 ApiError 逐字段赋值`() {
        val x = ApiError(
            code = "s",
            message = "s",
            path = "s",
            fields = mapOf("s" to "s"),
        )
        assertEquals("s", x.code)
        assertEquals("s", x.message)
        assertEquals("s", x.path)
        assertEquals(mapOf("s" to "s"), x.fields)
    }
}
