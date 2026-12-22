package yangzhou.api.business.item

import org.springframework.test.web.servlet.client.RestTestClient
import yangzhou.api.AbstractApiTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/** YPJ-421(spec 0276):纯父票免必设预估——建票 container 豁免 + 有子票放行清空 + container 派生回显。真值表 T1–T5。 */
class ItemContainerApiTest : AbstractApiTest() {
    private fun requiredProject(authed: RestTestClient, key: String) {
        createProject(authed, key)
        authed
            .patch()
            .uri("/api/projects/$key/settings")
            .body(mapOf("estimateRequired" to true))
            .exchange()
            .expectStatus()
            .isOk()
    }

    private fun post(authed: RestTestClient, key: String, body: Map<String, Any?>) = authed.post().uri("/api/projects/$key/items").body(body).exchange()

    private fun patch(authed: RestTestClient, itemId: String, body: Map<String, Any?>) = authed.patch().uri("/api/items/$itemId").body(body).exchange()

    private fun detail(authed: RestTestClient, itemId: String) = json.readTree(
        authed.get().uri("/api/items/$itemId").exchange()
            .expectStatus().isOk()
            .expectBody(String::class.java).returnResult().responseBody!!,
    )

    @Test
    fun `U1 建票——无声明无预估400、container免填、container带预估照落`() {
        val authed = bootstrapAndAuth()
        requiredProject(authed, "CT1")

        // T1
        post(authed, "CT1", mapOf("title" to "缺预估")).expectStatus().isBadRequest()
        // T2
        val container =
            json.readTree(
                post(authed, "CT1", mapOf("title" to "父票", "container" to true))
                    .expectStatus().isCreated()
                    .expectBody(String::class.java).returnResult().responseBody!!,
            )
        assertTrue(container["estimateValue"].isNull, "container 建票预估为 null")
        assertTrue(container["itemId"].asText().isNotEmpty())
        // T3
        val withEstimate =
            json.readTree(
                post(authed, "CT1", mapOf("title" to "父票带值", "container" to true, "estimateValue" to "2", "estimateUnit" to "hour"))
                    .expectStatus().isCreated()
                    .expectBody(String::class.java).returnResult().responseBody!!,
            )
        assertEquals(2.0, withEstimate["estimateValue"].asDouble(), "声明是豁免不是约束,带值照落")
    }

    @Test
    fun `U2 清空——有子票放行且留痕、无子票400、container派生回显`() {
        val authed = bootstrapAndAuth()
        requiredProject(authed, "CT2")
        val parent =
            json.readTree(
                post(authed, "CT2", mapOf("title" to "父", "container" to true, "estimateValue" to "12", "estimateUnit" to "hour"))
                    .expectStatus().isCreated()
                    .expectBody(String::class.java).returnResult().responseBody!!,
            )["itemId"].asText()

        // 未挂子票前:container 派生 false(声明不落库);清空被拦(T5)
        assertTrue(!detail(authed, parent)["container"].asBoolean(), "无子票 → container=false(派生)")
        patch(authed, parent, mapOf("estimateValue" to "", "estimateUnit" to "")).expectStatus().isBadRequest()

        // 挂子票 → 派生 true;清空放行(T4)+ estimate_changed 留痕
        post(authed, "CT2", mapOf("title" to "子", "parentItemId" to parent, "estimateValue" to "1", "estimateUnit" to "hour"))
            .expectStatus().isCreated()
        assertTrue(detail(authed, parent)["container"].asBoolean(), "有未删子票 → container=true")
        patch(authed, parent, mapOf("estimateValue" to "", "estimateUnit" to "")).expectStatus().isOk()
        assertTrue(detail(authed, parent)["estimateValue"].isNull)

        val changed =
            json.readTree(
                authed.get().uri("/api/items/$parent/activity").exchange()
                    .expectStatus().isOk()
                    .expectBody(String::class.java).returnResult().responseBody!!,
            ).first { it["kind"].asText() == "estimate_changed" }
        assertEquals("12 hour", changed["oldValue"].asText())
        assertEquals("(空)", changed["newValue"].asText(), "清空 new=「(空)」(estimateText 口径,非 null)")
    }

    @Test
    fun `U4 看板卡片载荷带 container(spec 0359 白名单裁剪后才显商标记)`() {
        val authed = bootstrapAndAuth()
        createProject(authed, "CT4", seedSprint = false) // S0:board = 非 backlog 全量,无需 sprint
        val parent = post(authed, "CT4", mapOf("title" to "父")).expectStatus().isCreated()
            .expectBody(String::class.java).returnResult().responseBody!!.let { json.readTree(it) }["itemId"].asText()
        post(authed, "CT4", mapOf("title" to "子", "parentItemId" to parent)).expectStatus().isCreated()
        val plain = post(authed, "CT4", mapOf("title" to "普通")).expectStatus().isCreated()
            .expectBody(String::class.java).returnResult().responseBody!!.let { json.readTree(it) }["itemId"].asText()
        listOf(parent, plain).forEach {
            authed.put().uri("/api/items/$it/board-membership").body(mapOf("onBoard" to true)).exchange().expectStatus().isOk()
        }
        val cards =
            json.readTree(
                authed.get().uri("/api/projects/CT4/board").exchange()
                    .expectStatus().isOk()
                    .expectBody(String::class.java).returnResult().responseBody!!,
            )["items"].associateBy { it["itemId"].asText() }
        assertTrue(cards[parent]!!["container"].asBoolean(), "父票卡片 container=true(否则看板「伞票」标记永不出现)")
        assertTrue(!cards[plain]!!["container"].asBoolean(), "无子票卡片 container=false")
    }

    @Test
    fun `U3 软删子票后父票失去 container 身份`() {
        val authed = bootstrapAndAuth()
        requiredProject(authed, "CT3")
        val parent =
            json.readTree(
                post(authed, "CT3", mapOf("title" to "父", "container" to true))
                    .expectStatus().isCreated()
                    .expectBody(String::class.java).returnResult().responseBody!!,
            )["itemId"].asText()
        val child =
            json.readTree(
                post(authed, "CT3", mapOf("title" to "子", "parentItemId" to parent, "estimateValue" to "1", "estimateUnit" to "hour"))
                    .expectStatus().isCreated()
                    .expectBody(String::class.java).returnResult().responseBody!!,
            )["itemId"].asText()
        assertTrue(detail(authed, parent)["container"].asBoolean())
        authed.delete().uri("/api/items/$child").exchange().expectStatus().isNoContent()
        assertTrue(!detail(authed, parent)["container"].asBoolean(), "子票软删 → 未删子票为零 → container=false")
    }
}
