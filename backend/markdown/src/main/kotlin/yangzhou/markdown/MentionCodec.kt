package yangzhou.markdown

import java.util.UUID

/**
 * spec 0400(YPJ-619):提及的稳定语法 `@{<memberObjectId>}`。
 *
 * 为什么是纯文本 token 而不是 Markdown 链接/自定义 schema:链接要走 URL 协议白名单(只放行 http(s)),
 * 自定义节点要改 schema + 序列化 + 渲染三处;`@{uuid}` 复制/粘贴/导出不掉语义,渲染时才解析名字(改名安全)。
 */
object MentionCodec {
    /** 代码块/行内代码:里面的 @ 不算提及(与通知侧 0335 同口径)。fenced 放前面,吞掉其内的行内 code。 */
    private val CODE = Regex("```[\\s\\S]*?```|`[^`\\n]*`")
    private val TOKEN =
        Regex("@\\{([0-9a-fA-F]{8}-[0-9a-fA-F]{4}-[0-9a-fA-F]{4}-[0-9a-fA-F]{4}-[0-9a-fA-F]{12})\\}")

    const val UNKNOWN = "未知成员"

    /** 正文里所有稳定提及的成员 id(去重;非法 UUID 忽略)。 */
    fun ids(body: String): Set<UUID> =
        TOKEN
            .findAll(CODE.replace(body, " "))
            .mapNotNull { runCatching { UUID.fromString(it.groupValues[1]) }.getOrNull() }
            .toSet()

    /** 渲染用:token → `@显示名`;查不到名字回落 `@未知成员`(不裸露 uuid);代码块内原样保留。 */
    fun render(
        body: String,
        names: Map<UUID, String?>,
    ): String {
        val out = StringBuilder(body.length)
        var last = 0
        for (code in CODE.findAll(body)) {
            out.append(replaceTokens(body.substring(last, code.range.first), names))
            out.append(code.value)
            last = code.range.last + 1
        }
        out.append(replaceTokens(body.substring(last), names))
        return out.toString()
    }

    private fun replaceTokens(
        text: String,
        names: Map<UUID, String?>,
    ): String =
        TOKEN.replace(text) { m ->
            val id = runCatching { UUID.fromString(m.groupValues[1]) }.getOrNull()
            "@" + (id?.let { names[it] } ?: UNKNOWN)
        }
}
