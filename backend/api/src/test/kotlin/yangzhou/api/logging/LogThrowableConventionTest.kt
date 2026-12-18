package yangzhou.api.logging

import java.nio.file.Files
import java.nio.file.Path
import kotlin.io.path.readText
import kotlin.test.Test
import kotlin.test.assertTrue

/**
 * YPJ-427(spec 0343):机械门——日志调用不得只打 `e.message`(NPE 时 message 为 null,一行字都留不下)。
 * 异常对象必须是最后一个参数,SLF4J 自动补栈。新增违规写法会在此红。
 */
class LogThrowableConventionTest {
    @Test
    fun `log warn-error 不把 message 当末参`() {
        // Gradle test 的 workdir = 模块根(backend/api)
        val root = Path.of("src/main/kotlin")
        assertTrue(Files.isDirectory(root), "找不到源码目录 $root(workdir=${Path.of(".").toAbsolutePath()})")
        val bad = Regex("""log\.(warn|error)\([^)]*\.message""")
        val offenders =
            Files.walk(root).use { paths ->
                paths
                    .filter { it.toString().endsWith(".kt") }
                    .filter { bad.containsMatchIn(it.readText()) }
                    .map { root.relativize(it).toString() }
                    .toList()
            }
        assertTrue(offenders.isEmpty(), "以下文件日志只打 e.message、丢异常栈:$offenders")
    }
}
