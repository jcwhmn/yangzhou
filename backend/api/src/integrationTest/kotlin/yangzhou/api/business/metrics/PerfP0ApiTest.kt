package yangzhou.api.business.metrics

import org.junit.jupiter.api.Nested
import org.junit.jupiter.api.Test
import yangzhou.api.AbstractApiTest
import java.net.URI
import java.net.http.HttpClient
import java.net.http.HttpRequest
import java.net.http.HttpResponse
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/**
 * YPJ-573(spec 0337):性能 P0-4 —— V108 索引/扩展守卫 + 响应压缩。
 * 索引守卫防「迁移写了没生效/被回滚」;压缩走真 HTTP(Java HttpClient 不自动解压,头可见)。
 */
class PerfP0ApiTest : AbstractApiTest() {
    @Nested
    inner class v108PerfIndexes {
        @Test
        fun `should have pg_trgm extension and all five indexes`() {
            val trgm =
                jdbc
                    .queryForObject("select count(*) from pg_extension where extname = 'pg_trgm'", Int::class.java)
            assertEquals(1, trgm, "pg_trgm 扩展未安装")

            val expected =
                setOf(
                    "idx_item_title_trgm",
                    "idx_item_description_trgm",
                    "idx_item_attribute_value_trgm",
                    "idx_notification_recipient_created",
                    "ix_item_group_project_created",
                )
            val actual =
                jdbc
                    .queryForList("select indexname from pg_indexes where indexname in (?, ?, ?, ?, ?)", String::class.java, *expected.toTypedArray())
                    .toSet()
            assertEquals(expected, actual, "V108 索引缺失:$actual")
        }
    }

    @Nested
    inner class responseCompression {
        @Test
        fun `should gzip large json response when client accepts`() {
            val authed = bootstrapAndAuth()
            createProject(authed, "GZ")
            repeat(15) { createItem(authed, "GZ", "压缩锤项目条目第 $it 号——标题拉长以让响应超过 1KB 阈值") }

            val token = login("me", "secret123", mapOf("clientType" to "cli"))["token"].asText()
            val client = HttpClient.newHttpClient()
            val uri = "http://localhost:$port/api/projects/GZ/items"

            val gzipResp =
                client.send(
                    HttpRequest
                        .newBuilder()
                        .uri(URI.create(uri))
                        .header("Authorization", "Bearer $token")
                        .header("Accept-Encoding", "gzip")
                        .GET()
                        .build(),
                    HttpResponse.BodyHandlers.ofByteArray(),
                )
            assertEquals(200, gzipResp.statusCode())
            assertTrue(
                gzipResp.headers().firstValue("Content-Encoding").orElse("").contains("gzip"),
                ">1KB 响应应压缩,实际头=${gzipResp.headers().map()}",
            )

            val plainResp =
                client.send(
                    HttpRequest
                        .newBuilder()
                        .uri(URI.create(uri))
                        .header("Authorization", "Bearer $token")
                        .GET()
                        .build(),
                    HttpResponse.BodyHandlers.ofByteArray(),
                )
            assertEquals(200, plainResp.statusCode())
            assertFalse(
                plainResp.headers().firstValue("Content-Encoding").isPresent,
                "不带 Accept-Encoding 不应压缩",
            )
        }
    }
}
