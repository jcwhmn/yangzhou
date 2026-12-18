package yangzhou.api.general

import org.slf4j.MDC
import java.util.UUID

/** YPJ-428(spec 0344):请求级 traceId 的唯一入口——MDC 键、生成、读取都从这里走,避免字面量散落。 */
object TraceId {
    const val KEY = "traceId"

    /** 8 位十六进制:单机并发下碰撞可忽略,grep 与肉眼对齐友好。 */
    fun newId(): String = UUID.randomUUID().toString().take(8)

    /** 当前请求的 id;非请求线程(或请求已结束)返回 null。 */
    fun current(): String? = MDC.get(KEY)
}
