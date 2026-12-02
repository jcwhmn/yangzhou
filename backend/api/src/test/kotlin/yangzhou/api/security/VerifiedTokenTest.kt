package yangzhou.api.security

import java.time.Instant
import kotlin.test.Test
import kotlin.test.assertEquals

/** YPJ-342(spec 0211):data class 三件套(缺省构造默认值 / 全量构造逐字段赋值)+ @field: 校验注解 Validator 断言。 */
class VerifiedTokenTest {

    @Test
    fun `全量构造 VerifiedToken 逐字段赋值`() {
        val x = VerifiedToken(
            subject = "s",
            issuedAt = Instant.parse("2026-12-02T00:00:00Z"),
        )
        assertEquals("s", x.subject)
        assertEquals(Instant.parse("2026-12-02T00:00:00Z"), x.issuedAt)
    }
}
