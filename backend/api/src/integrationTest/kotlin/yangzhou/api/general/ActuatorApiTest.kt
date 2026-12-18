package yangzhou.api.general

import org.junit.jupiter.api.Test
import org.springframework.boot.test.web.server.LocalManagementPort
import org.springframework.test.web.servlet.client.RestTestClient
import yangzhou.api.AbstractApiTest
import kotlin.test.assertTrue

/**
 * YPJ-430(spec 0346):指标走独立管理端口(§3.2 容器内 0.0.0.0,宿主只发布 127.0.0.1)、
 * 不经 JWT(§3.3 管理子上下文不挂 SecurityFilterChain)——两条都是行为依赖,必须有断言守。
 * 管理端口由 `gradle integrationTest` 的 `management.server.port=0` 置随机口,避免与 docker test 实例的 9092 撞。
 */
class ActuatorApiTest : AbstractApiTest() {
    @LocalManagementPort
    private var managementPort: Int = 0

    private fun management(): RestTestClient = RestTestClient
        .bindToServer()
        .baseUrl("http://localhost:$managementPort")
        .build()

    @Test
    fun `管理端口无 token 可取 prometheus 指标`() {
        // 先造一条 http.server.requests 样本(计时器只在首次记录后出现在抓取结果里)
        rest.get().uri("/api/version").exchange().expectStatus().isOk()

        val body =
            management()
                .get()
                .uri("/actuator/prometheus")
                .exchange()
                .expectStatus()
                .isOk()
                .expectBody(String::class.java)
                .returnResult()
                .responseBody!!

        assertTrue(
            body.contains("http_server_requests_seconds_count"),
            "抓取结果缺 http_server_requests_seconds_count,前 5 行:${body.lineSequence().take(5).joinToString(" | ")}",
        )
    }

    @Test
    fun `业务端口不提供 actuator 指标`() {
        // 业务上下文没有 actuator handler,但既有 GlobalExceptionHandler 把
        // NoResourceFoundException 当 500 INTERNAL(仓内既有缺陷,不在本票范围)
        // ——所以断言写「不返回指标」,不锁 status(404 现在是 500)。
        val body =
            rest
                .get()
                .uri("/actuator/prometheus")
                .exchange()
                .expectBody(String::class.java)
                .returnResult()
                .responseBody ?: ""
        assertTrue(
            !body.contains("http_server_requests_seconds_count"),
            "业务端口返回了 actuator 指标:${body.take(200)}",
        )
    }
}
