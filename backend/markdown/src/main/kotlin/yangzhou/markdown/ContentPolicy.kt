package yangzhou.markdown

import tools.jackson.databind.ObjectMapper
import tools.jackson.module.kotlin.jacksonObjectMapper

/**
 * 内容策略(YPJ-612 / spec 0373 §3.3):单源 = 仓库根 `content-policy.json`,
 * 构建期 processResources 拷进 classpath;缺文件/缺节/字段类型错一律 fail-fast,不留默认值。
 */
data class ContentPolicy(
    val version: Int,
    val surfaces: Map<String, SurfacePolicy>,
    val linkProtocols: List<String>,
    val attachmentImagePattern: String,
    val collapseThreshold: CollapseThreshold,
) {
    fun surface(key: String): SurfacePolicy = surfaces[key] ?: error("content-policy 缺 surface:$key(应含 ${REQUIRED_SURFACES.joinToString()})")

    companion object {
        const val RESOURCE = "/content-policy.json"
        val REQUIRED_SURFACES = listOf("description", "comment", "milestone", "closeNote")

        /** 从 classpath 读(api/cli 的运行期形态)。 */
        fun load(mapper: ObjectMapper = jacksonObjectMapper()): ContentPolicy {
            val stream = ContentPolicy::class.java.getResourceAsStream(RESOURCE)
                ?: error("classpath 缺 $RESOURCE(构建期应从仓库根拷贝,见 backend/markdown/build.gradle.kts)")
            return load(stream.readBytes(), mapper)
        }

        /** 从字节读(测试与显式来源用)。 */
        fun load(bytes: ByteArray, mapper: ObjectMapper = jacksonObjectMapper()): ContentPolicy {
            val policy =
                try {
                    mapper.readValue(bytes, ContentPolicy::class.java)
                } catch (e: Exception) {
                    error("content-policy.json 解析失败:${e.message}")
                }
            val missing = REQUIRED_SURFACES.filter { it !in policy.surfaces }
            require(missing.isEmpty()) { "content-policy 缺 surface:$missing" }
            require(policy.version >= 1) { "content-policy.version 必须 ≥1" }
            require(policy.linkProtocols.isNotEmpty()) { "content-policy.linkProtocols 不得为空" }
            require(policy.collapseThreshold.chars > 0 && policy.collapseThreshold.lines > 0) {
                "content-policy.collapseThreshold 必须为正"
            }
            return policy
        }
    }
}

/**
 * 单个 surface 的上限。**可空 = 不设上限**(例如表格列数:总量由 maxChars 封顶,列数只影响渲染横滚)。
 */
data class SurfacePolicy(
    val maxChars: Int,
    val maxHeadingLevel: Int,
    val maxListDepth: Int,
    val maxTableRows: Int,
    val maxTableCols: Int?,
    val maxLinks: Int,
    val maxImages: Int,
    val maxMentions: Int?,
)

data class CollapseThreshold(
    val chars: Int,
    val lines: Int,
)
