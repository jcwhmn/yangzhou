package yangzhou.api.business.contenttemplate

import org.junit.jupiter.api.Nested
import org.junit.jupiter.api.Test
import kotlin.test.assertEquals

/** spec 0392(YPJ-647):alias 归一化纯函数。 */
class ContentTemplateAliasNormalizeUnitTest {
    @Nested
    inner class normalizeAlias {
        @Test
        fun `should trim and lowercase`() {
            assertEquals("standup", normalizeAlias("  StandUp  "))
        }

        @Test
        fun `should keep already normalized alias`() {
            assertEquals("task-list", normalizeAlias("task-list"))
        }
    }
}
