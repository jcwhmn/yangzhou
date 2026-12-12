package yangzhou.api.security

import yangzhou.api.AbstractApiTest
import kotlin.test.Test
import kotlin.test.assertTrue

/** YPJ-451(spec 0284 §3.6):文档公开按 profile 收紧 + 错误文案通用化。 */
class DocsPublicApiTest : AbstractApiTest() {
    @Test
    fun `test profile 未登录可读 api-docs(docs-public=true)`() {
        rest
            .get()
            .uri("/v3/api-docs")
            .exchange()
            .expectStatus()
            .isOk()
    }

    @Test
    fun `项目不存在 404 文案通用不回显 key`() {
        val authed = bootstrapAndAuth()
        val response =
            authed
                .get()
                .uri("/api/projects/NOPE-KEY-LEAK")
                .exchange()
                .expectStatus()
                .isNotFound()
                .expectBody(String::class.java)
                .returnResult()
                .responseBody!!
        val body = json.readTree(response)
        // 防探测语义:不存在与无权不区分(可能为「项目不存在」或「无权访问该项目」);验收本意 = 不回显用户输入 key
        assertTrue(
            !body["message"].asText().contains("NOPE-KEY-LEAK"),
            "404 文案不应回显用户输入 key,实际: ${body["message"].asText()}",
        )
    }
}
