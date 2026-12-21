package yangzhou.api.business.content

import org.springframework.test.web.servlet.client.RestTestClient
import yangzhou.api.AbstractApiTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/**
 * YPJ-612(spec 0373):内容规范校验黑盒——四 surface 的 400 与字段级错误、存量形态零回归、不重写。
 * 规则细节在 markdown 模块单测;这里只锁 HTTP 契约(状态码 / fields 键 / 内容原样落库)。
 */
class ContentValidationApiTest : AbstractApiTest() {
    private fun postItem(
        authed: RestTestClient,
        key: String,
        body: Map<String, Any?>,
    ) = authed.post().uri("/api/projects/$key/items").body(body).exchange()

    private fun errorFields(body: String?): Map<String, String> {
        val node = json.readTree(body!!)
        assertEquals("BAD_REQUEST", node["code"].asText())
        val out = mutableMapOf<String, String>()
        val it = node["fields"].fields()
        while (it.hasNext()) {
            val e = it.next()
            out[e.key] = e.value.asText()
        }
        return out
    }

    private fun statusId(
        authed: RestTestClient,
        key: String,
        name: String,
    ): String {
        val body = authed.get().uri("/api/projects/$key").exchange().expectBody(String::class.java).returnResult().responseBody!!
        return json.readTree(body)["statuses"].first { it["name"].asText() == name }["statusId"].asText()
    }

    @Test
    fun `should reject over-long description with field error`() {
        val authed = bootstrapAndAuth()
        val key = "CVLONG"
        createProject(authed, key, seedSprint = false)
        val r = postItem(authed, key, mapOf("title" to "long", "description" to "好".repeat(50_001))).expectStatus().isBadRequest()
        val fields = errorFields(r.expectBody(String::class.java).returnResult().responseBody)
        assertTrue(fields.containsKey("description"), fields.toString())
        assertTrue(fields["description"]!!.contains("50000"), fields["description"])
    }

    @Test
    fun `should reject deep heading list table and protocol violations`() {
        val authed = bootstrapAndAuth()
        val key = "CVBAD"
        createProject(authed, key, seedSprint = false)

        val h4 = postItem(authed, key, mapOf("title" to "h4", "description" to "#### 四级")).expectStatus().isBadRequest()
        assertTrue(errorFields(h4.expectBody(String::class.java).returnResult().responseBody).containsKey("description"))

        val deepList = (1..6).joinToString("\n") { "  ".repeat(it - 1) + "- 层$it" }
        val list = postItem(authed, key, mapOf("title" to "deep", "description" to deepList)).expectStatus().isBadRequest()
        assertTrue(errorFields(list.expectBody(String::class.java).returnResult().responseBody)["description"]!!.contains("5 层"))

        val js = postItem(authed, key, mapOf("title" to "js", "description" to "[x](javascript:alert(1))")).expectStatus().isBadRequest()
        assertTrue(errorFields(js.expectBody(String::class.java).returnResult().responseBody)["description"]!!.contains("协议"))

        val img = postItem(authed, key, mapOf("title" to "img", "description" to "![x](https://evil.example/a.png)")).expectStatus().isBadRequest()
        assertTrue(errorFields(img.expectBody(String::class.java).returnResult().responseBody)["description"]!!.contains("外链图片"))
    }

    @Test
    fun `should accept legacy content and not rewrite it`() {
        val authed = bootstrapAndAuth()
        val key = "CVOK"
        createProject(authed, key, seedSprint = false)
        val legacy =
            "# 背景\n分支 <branch> 已合并,见 <YPJ-123>\n\n| 项 | 值 |\n|---|---|\n| a | 1 |\n\n" +
                "```kt\nval a = 1\n```\n\n- [ ] 待办\n- snake_case_标识符"
        val r = postItem(authed, key, mapOf("title" to "legacy", "description" to legacy)).expectStatus().isCreated()
        val created = json.readTree(r.expectBody(String::class.java).returnResult().responseBody!!)
        assertEquals(legacy, created["description"].asText(), "服务端只校验不重写(D22)")
    }

    @Test
    fun `should reject bad comment with body field error`() {
        val authed = bootstrapAndAuth()
        val key = "CVCMT"
        createProject(authed, key, seedSprint = false)
        val itemId = createItem(authed, key, "c")["itemId"].asText()

        val long = authed.post().uri("/api/items/$itemId/comments").body(mapOf("body" to "好".repeat(20_001))).exchange().expectStatus().isBadRequest()
        assertTrue(errorFields(long.expectBody(String::class.java).returnResult().responseBody).containsKey("body"))

        val js = authed.post().uri("/api/items/$itemId/comments").body(mapOf("body" to "[x](javascript:alert(1))")).exchange().expectStatus().isBadRequest()
        assertTrue(errorFields(js.expectBody(String::class.java).returnResult().responseBody)["body"]!!.contains("协议"))

        val ok = authed.post().uri("/api/items/$itemId/comments").body(mapOf("body" to "正常评论 **粗**")).exchange().expectStatus().isCreated()
        assertEquals("正常评论 **粗**", json.readTree(ok.expectBody(String::class.java).returnResult().responseBody!!)["body"].asText())
    }

    @Test
    fun `should roundtrip html XSS payloads as-is and reject dangerous protocols`() {
        // YPJ-614(spec 0379 §2.2):存储侧边界——原始 HTML 载荷(X1/X2/X6/X7)字节级原样往返;危险协议(X3/X4)400
        // 载荷与 markdown 模块 RoundtripFixtures / web roundtripFixtures.ts 的 X 编号逐字一致(源集分离,不共享常量)
        val authed = bootstrapAndAuth()
        val key = "CVXSS"
        createProject(authed, key, seedSprint = false)

        val htmlPayloads = mapOf(
            "X1" to "<script>alert(1)</script>",
            "X2" to "<img src=x onerror=alert(1)>",
            "X6" to "<iframe src=//evil></iframe>",
            "X7" to "<div onclick=\"alert(1)\">z</div>",
        )
        for ((id, payload) in htmlPayloads) {
            val r = postItem(authed, key, mapOf("title" to "xss-$id", "description" to payload)).expectStatus().isCreated()
            assertEquals(payload, json.readTree(r.expectBody(String::class.java).returnResult().responseBody!!)["description"].asText(), "$id 应原样落库")
        }

        for (id in listOf("X3", "X4")) {
            val payload = if (id == "X3") "[x](javascript:alert(1))" else "[x](data:text/html,<script>)"
            val r = postItem(authed, key, mapOf("title" to "xss-$id", "description" to payload)).expectStatus().isBadRequest()
            assertTrue(errorFields(r.expectBody(String::class.java).returnResult().responseBody)["description"]!!.contains("协议"), "$id 应被协议负则拒")
        }
    }

    @Test
    fun `should validate close note when closing`() {
        val authed = bootstrapAndAuth()
        val key = "CVCLOSE"
        createProject(authed, key, seedSprint = false)
        val itemId = createItem(authed, key, "close")["itemId"].asText()
        val done = statusId(authed, key, "Done")

        val bad = authed.patch().uri("/api/items/$itemId").body(mapOf("statusItemId" to done, "closeNote" to "#### 四级")).exchange().expectStatus().isBadRequest()
        assertTrue(errorFields(bad.expectBody(String::class.java).returnResult().responseBody).containsKey("closeNote"))

        // closeNote 仅在非 done 理由下保留(既有语义),故用 superseded
        val ok = authed.patch().uri("/api/items/$itemId")
            .body(mapOf("statusItemId" to done, "closeReason" to "superseded", "closeNote" to "已合并 **说明**"))
            .exchange().expectStatus().isOk()
        assertEquals("已合并 **说明**", json.readTree(ok.expectBody(String::class.java).returnResult().responseBody!!)["closeNote"].asText())
    }

    @Test
    fun `should validate milestone description`() {
        val authed = bootstrapAndAuth()
        val key = "CVMIL"
        createProject(authed, key, seedSprint = false)

        val bad = authed.post().uri("/api/projects/$key/milestones").body(mapOf("name" to "m", "description" to "好".repeat(20_001))).exchange().expectStatus().isBadRequest()
        assertTrue(errorFields(bad.expectBody(String::class.java).returnResult().responseBody).containsKey("description"))

        authed.post().uri("/api/projects/$key/milestones").body(mapOf("name" to "m2", "description" to "### 正常")).exchange().expectStatus().is2xxSuccessful()
    }
}
