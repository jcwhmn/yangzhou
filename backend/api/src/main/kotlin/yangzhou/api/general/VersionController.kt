package yangzhou.api.general

import org.springframework.core.io.ClassPathResource
import org.springframework.web.bind.annotation.GetMapping
import org.springframework.web.bind.annotation.RequestMapping
import org.springframework.web.bind.annotation.RestController
import java.util.Properties

/**
 * YPJ-101:构建期注入的版本号(git 最近 tag,见 api/build.gradle.kts processResources);无 git 环境 = dev。
 * YPJ-601(spec 0359):另带 commit / commitSubject / builtAt / dirty,让 jar 自证构建来源。
 */
@RestController
@RequestMapping("/api")
class VersionController {
    @GetMapping("/version")
    fun version(): Map<String, String> = buildMap {
        put("version", VERSION)
        putAll(GIT_INFO)
    }

    companion object {
        private val VERSION: String by lazy {
            runCatching {
                ClassPathResource("version.txt").getContentAsString(java.nio.charset.StandardCharsets.UTF_8).trim()
            }.getOrNull()?.takeIf { it.isNotEmpty() && it != "__VERSION__" } ?: "dev"
        }

        /** 键恒定在:资源缺失(无 git 构建)也给 unknown,调用方无需判空。 */
        private val GIT_INFO: Map<String, String> by lazy {
            val props =
                runCatching {
                    ClassPathResource("git-info.properties").inputStream.use { Properties().apply { load(it) } }
                }.getOrNull()
            listOf("commit", "commitSubject", "builtAt", "dirty").associateWith { props?.getProperty(it) ?: "unknown" }
        }
    }
}
