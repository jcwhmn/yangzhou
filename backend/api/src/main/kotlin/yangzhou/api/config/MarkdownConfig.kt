package yangzhou.api.config

import org.springframework.context.annotation.Bean
import org.springframework.context.annotation.Configuration
import yangzhou.markdown.ContentPolicy
import yangzhou.markdown.MarkdownContentValidator

/**
 * YPJ-612(spec 0373 §3.1):markdown 模块是纯 Kotlin(零 Spring),装配在 api 侧。
 * `ContentPolicy.load()` 读 classpath 的 content-policy.json(构建期从仓库根拷贝),缺/坏直接启动失败。
 */
@Configuration
class MarkdownConfig {
    @Bean
    fun contentPolicy(): ContentPolicy = ContentPolicy.load()

    @Bean
    fun markdownContentValidator(policy: ContentPolicy): MarkdownContentValidator = MarkdownContentValidator(policy)
}
