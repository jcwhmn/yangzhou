package yangzhou.api.general

import org.junit.jupiter.api.Nested
import org.junit.jupiter.api.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotEquals
import kotlin.test.assertTrue

/** YPJ-593(spec 0357 §7):弱比较与 ETag 构造纯函数。 */
class ConditionalGetTest {
    @Nested
    inner class matches {
        @Test
        fun `should not match when header absent`() {
            assertFalse(ConditionalGet.matches(null, "W/\"P-items-0123456789abcdef\""))
        }

        @Test
        fun `should match same weak etag`() {
            assertTrue(ConditionalGet.matches("W/\"P-items-0123456789abcdef\"", "W/\"P-items-0123456789abcdef\""))
        }

        @Test
        fun `should match strong form of same value`() {
            assertTrue(ConditionalGet.matches("\"P-items-0123456789abcdef\"", "W/\"P-items-0123456789abcdef\""))
        }

        @Test
        fun `should match any value in comma separated header`() {
            assertTrue(ConditionalGet.matches("\"other\",  W/\"P-items-0123456789abcdef\"", "W/\"P-items-0123456789abcdef\""))
        }

        @Test
        fun `should match star`() {
            assertTrue(ConditionalGet.matches("*", "W/\"P-items-0123456789abcdef\""))
        }

        @Test
        fun `should not match different value`() {
            assertFalse(ConditionalGet.matches("\"P-items-fedcba9876543210\"", "W/\"P-items-0123456789abcdef\""))
        }
    }

    @Nested
    inner class etagOf {
        @Test
        fun `should be stable for same tuple`() {
            assertEquals(
                ConditionalGet.etagOf("P", "items", "a|b|c"),
                ConditionalGet.etagOf("P", "items", "a|b|c"),
            )
        }

        @Test
        fun `should differ by projection and by tuple`() {
            assertNotEquals(
                ConditionalGet.etagOf("P", "items", "a|b|c"),
                ConditionalGet.etagOf("P", "nav", "a|b|c"),
            )
            assertNotEquals(
                ConditionalGet.etagOf("P", "items", "a|b|c"),
                ConditionalGet.etagOf("P", "items", "a|b|d"),
            )
        }

        @Test
        fun `should expose weak quoted 16 hex format`() {
            val tag = ConditionalGet.etagOf("YPJ", "board", "x")
            assertTrue(Regex("""^W/"YPJ-board-[0-9a-f]{16}"$""").matches(tag), tag)
        }
    }
}
