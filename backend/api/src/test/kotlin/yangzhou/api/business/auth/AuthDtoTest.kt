package yangzhou.api.business.auth

import jakarta.validation.Validation
import jakarta.validation.Validator
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** YPJ-342(spec 0211):data class 三件套(缺省构造默认值 / 全量构造逐字段赋值)+ @field: 校验注解 Validator 断言。 */
class AuthDtoTest {
    private val validator: Validator = Validation.buildDefaultValidatorFactory().validator

    @Test
    fun `全量构造 TokenResponse 逐字段赋值`() {
        val x = AuthService.TokenResponse(
            token = "s",
            memberId = "s",
            username = "s",
        )
        assertEquals("s", x.token)
        assertEquals("s", x.memberId)
        assertEquals("s", x.username)
    }

    @Test
    fun `缺省构造 BootstrapRequest 取默认值`() {
        val x = BootstrapRequest(username = "s", password = "s")
        assertEquals("s", x.username)
        assertEquals("s", x.password)
        assertNull(x.clientType)
    }

    @Test
    fun `全量构造 BootstrapRequest 逐字段赋值`() {
        val x = BootstrapRequest(
            username = "s",
            password = "s",
            clientType = "s",
        )
        assertEquals("s", x.username)
        assertEquals("s", x.password)
        assertEquals("s", x.clientType)
    }

    @Test
    fun `BootstrapRequest 全量合法值通过校验`() {
        val x = BootstrapRequest(
            username = "s",
            password = "s",
            clientType = "s",
        )
        assertTrue(validator.validate(x).isEmpty())
    }

    @Test
    fun `BootstrapRequest 的 username 被 NotBlank 拒`() {
        val x = BootstrapRequest(
            username = " ",
            password = "s",
            clientType = "s",
        )
        val violations = validator.validate(x)
        assertTrue(violations.any { it.propertyPath.toString() == "username" })
    }

    @Test
    fun `BootstrapRequest 的 password 被 NotBlank 拒`() {
        val x = BootstrapRequest(
            username = "s",
            password = " ",
            clientType = "s",
        )
        val violations = validator.validate(x)
        assertTrue(violations.any { it.propertyPath.toString() == "password" })
    }

    @Test
    fun `缺省构造 LoginRequest 取默认值`() {
        val x = LoginRequest(username = "s", password = "s")
        assertEquals("s", x.username)
        assertEquals("s", x.password)
        assertNull(x.clientType)
    }

    @Test
    fun `全量构造 LoginRequest 逐字段赋值`() {
        val x = LoginRequest(
            username = "s",
            password = "s",
            clientType = "s",
        )
        assertEquals("s", x.username)
        assertEquals("s", x.password)
        assertEquals("s", x.clientType)
    }

    @Test
    fun `LoginRequest 全量合法值通过校验`() {
        val x = LoginRequest(
            username = "s",
            password = "s",
            clientType = "s",
        )
        assertTrue(validator.validate(x).isEmpty())
    }

    @Test
    fun `LoginRequest 的 username 被 NotBlank 拒`() {
        val x = LoginRequest(
            username = " ",
            password = "s",
            clientType = "s",
        )
        val violations = validator.validate(x)
        assertTrue(violations.any { it.propertyPath.toString() == "username" })
    }

    @Test
    fun `LoginRequest 的 password 被 NotBlank 拒`() {
        val x = LoginRequest(
            username = "s",
            password = " ",
            clientType = "s",
        )
        val violations = validator.validate(x)
        assertTrue(violations.any { it.propertyPath.toString() == "password" })
    }
}
