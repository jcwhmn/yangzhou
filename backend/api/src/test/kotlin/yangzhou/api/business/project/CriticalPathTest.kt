package yangzhou.api.business.project

import java.util.UUID
import kotlin.test.Test
import org.junit.jupiter.api.Nested
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/** YPJ-211(spec 0415 §4):关键路径最长路真值表(纯函数直测)。 */
class CriticalPathTest {
    private var seq = 0

    private fun node(hours: Double): CriticalPath.Node {
        seq += 1
        return CriticalPath.Node(UUID.randomUUID(), hours, seq - 1)
    }

    private fun edge(from: CriticalPath.Node, to: CriticalPath.Node) = CriticalPath.Edge(from.id, to.id)

    @Nested
    inner class compute {
        @Test
        fun `should take longest chain on single chain`() {
            // 真值表 1:A(8)→B(16)→C(4)
            val a = node(8.0)
            val b = node(16.0)
            val c = node(4.0)
            assertEquals(listOf(a.id, b.id, c.id), CriticalPath.compute(listOf(a, b, c), listOf(edge(a, b), edge(b, c))))
        }

        @Test
        fun `should pick branch with larger dist`() {
            // 真值表 2:A(8)→B(16)→C(4) 与 A→D(24):取 A,D(32 > 28)
            val a = node(8.0)
            val b = node(16.0)
            val c = node(4.0)
            val d = node(24.0)
            assertEquals(listOf(a.id, d.id), CriticalPath.compute(listOf(a, b, c, d), listOf(edge(a, b), edge(b, c), edge(a, d))))
        }

        @Test
        fun `should return empty when no edges`() {
            // 真值表 3:无边
            val a = node(8.0)
            val b = node(16.0)
            assertEquals(emptyList(), CriticalPath.compute(listOf(a, b), emptyList()))
        }

        @Test
        fun `should return empty when all durations zero`() {
            // 真值表 4:有边但时长全 0
            val a = node(0.0)
            val b = node(0.0)
            assertEquals(emptyList(), CriticalPath.compute(listOf(a, b), listOf(edge(a, b))))
        }

        @Test
        fun `should break tie by row order`() {
            // 真值表 5:两条同长链,取行序靠前者 A,B
            val a = node(8.0)
            val b = node(8.0)
            val c = node(8.0)
            val d = node(8.0)
            assertEquals(
                listOf(a.id, b.id),
                CriticalPath.compute(listOf(a, b, c, d), listOf(edge(a, b), edge(c, d))),
            )
        }

        @Test
        fun `should exclude cycle nodes from result`() {
            // 真值表 6:A→B→A 环 + 无环链 E(3)→F(2):只取 E,F
            val a = node(5.0)
            val b = node(5.0)
            val e = node(3.0)
            val f = node(2.0)
            assertEquals(
                listOf(e.id, f.id),
                CriticalPath.compute(listOf(a, b, e, f), listOf(edge(a, b), edge(b, a), edge(e, f))),
            )
        }

        @Test
        fun `should return empty for pure cycle graph`() {
            // 真值表 6 变体:只有环
            val a = node(5.0)
            val b = node(5.0)
            assertEquals(emptyList(), CriticalPath.compute(listOf(a, b), listOf(edge(a, b), edge(b, a))))
        }

        @Test
        fun `should ignore self loop`() {
            // 真值表 7:自环 A→A + 孤立 B(5)
            val a = node(5.0)
            val b = node(5.0)
            assertEquals(emptyList(), CriticalPath.compute(listOf(a, b), listOf(edge(a, a))))
        }

        @Test
        fun `should attach zero duration node to chain`() {
            // 真值表 9:零时长节点在有正时长链上可随链出现
            val a = node(8.0)
            val z = node(0.0)
            assertEquals(listOf(a.id, z.id), CriticalPath.compute(listOf(a, z), listOf(edge(a, z))))
        }

        @Test
        fun `should dedupe duplicate edges`() {
            val a = node(8.0)
            val b = node(4.0)
            assertEquals(listOf(a.id, b.id), CriticalPath.compute(listOf(a, b), listOf(edge(a, b), edge(a, b))))
        }

        @Test
        fun `should prefer earlier row on equal dist predecessor`() {
            // 并列前置:两个前置 dist 相等 → 取行序靠前者作路径前驱
            val p1 = node(4.0)
            val p2 = node(4.0)
            val child = node(2.0)
            assertEquals(
                listOf(p1.id, child.id),
                CriticalPath.compute(listOf(p1, p2, child), listOf(edge(p1, child), edge(p2, child))),
            )
        }

        @Test
        fun `should drop edges referencing unknown nodes`() {
            val a = node(8.0)
            val b = node(4.0)
            val ghost = UUID.randomUUID()
            assertEquals(
                listOf(a.id, b.id),
                CriticalPath.compute(listOf(a, b), listOf(edge(a, b), CriticalPath.Edge(a.id, ghost))),
            )
        }

        @Test
        fun `should never produce negative or zero path`() {
            // 负时长(防御)不入路径
            val a = node(-1.0)
            val b = node(0.0)
            val r = CriticalPath.compute(listOf(a, b), listOf(edge(a, b)))
            assertTrue(r.isEmpty() || r.all { it != a.id })
        }
    }
}
