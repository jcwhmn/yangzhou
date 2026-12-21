package yangzhou.api.general

import yangzhou.api.error.BadRequestException
import yangzhou.markdown.ContentSurface
import yangzhou.markdown.MarkdownContentValidator

/**
 * 内容校验的 api 侧包装(YPJ-612 / spec 0373 §3.5):
 * 违规 → `400 BAD_REQUEST`, `fields` 键 = **请求字段名**(description / body / closeNote)。
 * 校验规则本身在 markdown 模块(纯 Kotlin),这里只做 HTTP 语义映射。
 */
fun MarkdownContentValidator.requireValid(
    surface: ContentSurface,
    text: String?,
    field: String,
) {
    val messages = validate(surface, text)
    if (messages.isNotEmpty()) {
        val joined = messages.joinToString(";")
        throw BadRequestException(joined, mapOf(field to joined))
    }
}
