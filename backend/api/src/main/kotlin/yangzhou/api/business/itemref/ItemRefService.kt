package yangzhou.api.business.itemref

import org.springframework.stereotype.Service
import yangzhou.api.guard.ProjectGuard
import yangzhou.persistence.repository.SearchRepository
import java.util.UUID

/** spec 0395(YPJ-620):正文 `KEY-编号` 引用批量解析。一刀 SQL 解全部键(无 N+1),可见性条件下推。 */
@Service
class ItemRefService(
    private val searchRepo: SearchRepository,
    private val projectGuard: ProjectGuard,
) {
    data class ItemRef(
        val key: String,
        val itemId: UUID,
        val projectKey: String,
        val title: String,
        val status: String,
    )

    /** 规范化:去空白、只留大写 `KEY-编号` 形态、去重保序、上限 50(§3.3)。 */
    fun normalize(keys: Collection<String>): List<String> = keys
        .map(String::trim)
        .filter { KEY_RE.matches(it) }
        .distinct()
        .take(MAX_KEYS)

    fun resolve(rawKeys: Collection<String>): List<ItemRef> {
        val keys = normalize(rawKeys)
        if (keys.isEmpty()) return emptyList()
        val visible = projectGuard.visibleProjectObjectIds() // YPJ-443 同规:null = admin 全量
        val rows =
            when {
                visible == null -> searchRepo.resolveRefs(keys)
                visible.isEmpty() -> emptyList()
                else -> searchRepo.resolveRefsVisible(keys, visible)
            }
        // 未命中/不可见/已删的键不出现在响应里(§3.4),前端据此降级为纯文本
        return rows.map { ItemRef(it.number, it.itemId, it.projectKey, it.title, it.status ?: "") }
    }

    companion object {
        const val MAX_KEYS = 50
        val KEY_RE = Regex("^[A-Z][A-Z0-9]*-[1-9][0-9]*$")
    }
}
