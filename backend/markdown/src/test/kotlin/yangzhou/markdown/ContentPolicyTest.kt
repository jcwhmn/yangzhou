package yangzhou.markdown

import tools.jackson.module.kotlin.jacksonObjectMapper
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertNull
import kotlin.test.assertTrue

class ContentPolicyTest {
    private val mapper = jacksonObjectMapper()

    @Test
    fun `should load the repo policy from classpath`() {
        val policy = ContentPolicy.load(mapper)
        assertEquals(1, policy.version)
        assertEquals(50_000, policy.surface("description").maxChars)
        assertEquals(20_000, policy.surface("comment").maxChars)
        assertNull(policy.surface("description").maxTableCols, "列数不设上限")
        assertEquals(200, policy.surface("description").maxTableRows)
        assertEquals(20, policy.surface("comment").maxMentions)
        assertNull(policy.surface("closeNote").maxMentions, "关闭说明不计提及")
        assertEquals(listOf("http", "https"), policy.linkProtocols)
        assertTrue(policy.attachmentImagePattern.isNotBlank())
        assertEquals(800, policy.collapseThreshold.chars)
    }

    @Test
    fun `should fail fast on malformed json`() {
        val e = assertFailsWith<IllegalStateException> {
            ContentPolicy.load("{ not json".toByteArray(), mapper)
        }
        assertTrue(e.message!!.contains("解析失败"), e.message)
    }

    @Test
    fun `should fail fast when a surface is missing`() {
        val json =
            """
            {"version":1,"surfaces":{"description":{"maxChars":1,"maxHeadingLevel":3,"maxListDepth":5,
            "maxTableRows":100,"maxTableCols":null,"maxLinks":1,"maxImages":1,"maxMentions":1}},
            "linkProtocols":["http","https"],"attachmentImagePattern":"x","collapseThreshold":{"chars":800,"lines":24}}
            """.trimIndent()
        val e = assertFailsWith<IllegalArgumentException> {
            ContentPolicy.load(json.toByteArray(), mapper)
        }
        assertTrue(e.message!!.contains("comment"), e.message)
    }

    @Test
    fun `should fail fast when link protocols are empty`() {
        val json = javaClass.getResourceAsStream(ContentPolicy.RESOURCE)!!.readBytes().decodeToString()
            .replace("\"linkProtocols\": [\"http\", \"https\"]", "\"linkProtocols\": []")
        assertFailsWith<IllegalArgumentException> { ContentPolicy.load(json.toByteArray(), mapper) }
    }
}
