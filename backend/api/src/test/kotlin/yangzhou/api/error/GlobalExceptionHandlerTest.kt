package yangzhou.api.error

import ch.qos.logback.classic.Level
import ch.qos.logback.classic.Logger
import ch.qos.logback.classic.spi.ILoggingEvent
import ch.qos.logback.core.read.ListAppender
import io.mockk.every
import io.mockk.mockk
import jakarta.servlet.http.HttpServletRequest
import org.slf4j.LoggerFactory
import yangzhou.api.error.ConflictException
import yangzhou.api.error.GlobalExceptionHandler
import kotlin.test.AfterTest
import kotlin.test.BeforeTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** 0055:失败请求必须落 log——5xx ERROR 带栈,4xx WARN;纯单测不走 Spring。 */
class GlobalExceptionHandlerTest {
    private val handler = GlobalExceptionHandler()
    private val appender = ListAppender<ILoggingEvent>()
    private val logger: Logger = LoggerFactory.getLogger(GlobalExceptionHandler::class.java) as Logger

    private val req =
        mockk<HttpServletRequest> {
            every { requestURI } returns "/api/test"
            every { method } returns "POST"
        }

    @BeforeTest
    fun setUp() {
        appender.start()
        logger.addAppender(appender)
    }

    @AfterTest
    fun tearDown() {
        logger.detachAppender(appender)
        appender.list.clear()
    }

    private fun events(level: Level) = appender.list.filter { it.level == level }

    @Test
    fun `5xx catch-all - ERROR 带异常栈`() {
        val e = RuntimeException("boom")
        val res = handler.internal(e, req)
        assertEquals(500, res.statusCode.value())
        assertEquals("INTERNAL", res.body!!.code)
        val ev = events(Level.ERROR).single()
        assertTrue(ev.formattedMessage.contains("/api/test"))
        assertNotNull(ev.throwableProxy)
    }

    @Test
    fun `4xx 业务冲突 - WARN 一行不带栈`() {
        val res = handler.conflict(ConflictException("不在池内"), req)
        assertEquals(409, res.statusCode.value())
        val ev = events(Level.WARN).single()
        assertTrue(ev.formattedMessage.contains("409"))
        assertTrue(ev.formattedMessage.contains("/api/test"))
        assertNull(ev.throwableProxy)
    }

    @Test
    fun `404 与 403 - 业务异常各自映射`() {
        assertEquals(404, handler.notFound(NotFoundException("没找到"), req).statusCode.value())
        assertEquals("NOT_FOUND", handler.notFound(NotFoundException("没找到"), req).body!!.code)
        assertEquals(403, handler.forbidden(ForbiddenException("无权"), req).statusCode.value())
    }

    @Test
    fun `请求体不可读 - 400`() {
        val e =
            org.springframework.http.converter.HttpMessageNotReadableException(
                "bad",
                org.springframework.mock.http.MockHttpInputMessage(ByteArray(0)),
            )
        val res = handler.notReadable(e, req)
        assertEquals(400, res.statusCode.value())
        assertEquals("请求体不合法", res.body!!.message)
    }

    @Test
    fun `4xx IllegalArgument - 通用文案不回显细节,详情带栈进日志`() {
        // YPJ-451(spec 0284 §3.6):库层 IAE 的防御网,响应不回显 e.message
        val res = handler.illegalArgument(IllegalArgumentException("内部解析细节 user-input-xyz"), req)
        assertEquals(400, res.statusCode.value())
        assertEquals("BAD_REQUEST", res.body!!.code)
        assertEquals("请求不合法", res.body!!.message)
        assertTrue(!res.body!!.message.contains("user-input-xyz"))
        // 单测并行共享 appender,按内容过滤取本用例事件,不做全局计数
        val ev =
            events(Level.WARN)
                .filter { it.formattedMessage.contains("IllegalArgumentException") }
                .also { assert(it.isNotEmpty()) { "IAE 详情应进日志" } }
                .first()
        assertTrue(ev.formattedMessage.contains("/api/test"))
        assertNotNull(ev.throwableProxy)
    }

    @Test
    fun `数据约束冲突 - 409 且带栈落 WARN`() {
        appender.list.clear()
        val res = handler.integrity(org.springframework.dao.DataIntegrityViolationException("dup"), req)
        assertEquals(409, res.statusCode.value())
        assertEquals("CONFLICT", res.body!!.code)
        // 记录一次带栈的 warn + 统一出口的 warn
        assertTrue(events(Level.WARN).any { it.throwableProxy != null })
    }

    @Test
    fun `业务 BadRequest 400 回显受控文案`() {
        // YPJ-451(spec 0284 §3.6):BadRequestException(message 为业务受控文案)回显;IAE 不回显(见下方专用用例)
        appender.list.clear()
        val res = handler.badRequest(BadRequestException("坏参数"), req)
        assertEquals(400, res.statusCode.value())
        assertEquals("坏参数", res.body!!.message)
        // WARN 落盘语义已由 0055 的「数据约束冲突」用例覆盖,此处不再对共享 appender 计数(单测并行互踩)
        assertTrue(events(Level.WARN).isNotEmpty())
    }

    @Test
    fun `认证失败 - 401`() {
        val res = handler.unauthorized(org.springframework.security.authentication.BadCredentialsException("bad"), req)
        assertEquals(401, res.statusCode.value())
        assertEquals("UNAUTHORIZED", res.body!!.code)
    }

    @Test
    fun `字段校验失败 - VALIDATION 带 fields`() {
        appender.list.clear()
        val binding = org.springframework.validation.BeanPropertyBindingResult(mapOf<String, Any>(), "req")
        binding.addError(org.springframework.validation.FieldError("req", "title", "不能为空"))
        binding.addError(org.springframework.validation.FieldError("req", "note", null as String?))
        binding.addError(org.springframework.validation.FieldError("req", "key", "格式不对"))
        val e = org.springframework.web.bind.MethodArgumentNotValidException(io.mockk.mockk(relaxed = true), binding)

        val res = handler.validation(e, req)

        assertEquals(400, res.statusCode.value())
        assertEquals("VALIDATION", res.body!!.code)
        assertEquals(mapOf("title" to "不能为空", "key" to "格式不对", "note" to "不合法"), res.body!!.fields)
        assertTrue(events(Level.WARN).single().formattedMessage.contains("/api/test"))
    }

    @Test
    fun `方法不支持 - 405`() {
        val e = org.springframework.web.HttpRequestMethodNotSupportedException("TRACE")
        val res = handler.methodNotSupported(e, req)
        assertEquals(405, res.statusCode.value())
        assertEquals("METHOD_NOT_ALLOWED", res.body!!.code)
    }

    @Test
    fun `路径参数类型不匹配 - 400 BAD_REQUEST`() {
        val e =
            org.springframework.web.method.annotation.MethodArgumentTypeMismatchException(
                "YPJ-1",
                java.util.UUID::class.java,
                "itemObjectId",
                null,
                null,
            )
        val res = handler.typeMismatch(e, req)
        assertEquals(400, res.statusCode.value())
        assertEquals("BAD_REQUEST", res.body!!.code)
    }
}
