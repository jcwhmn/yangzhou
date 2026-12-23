package yangzhou.api.business.mention

import org.springframework.stereotype.Service
import yangzhou.persistence.repository.MemberRepository
import java.util.UUID

/**
 * spec 0400(YPJ-619):提及批量解析——`@{uuid}` 渲染成**当前**显示名(改名安全)。
 *
 * 为什么不复用 `GET /api/members`(需 requireEditorAnywhere):普通成员拿不到目录,
 * 渲染会把所有提及降级成「未知成员」。本端点只回 id→显示名,不泄露目录全貌。
 */
@Service
class MentionService(
    private val members: MemberRepository,
) {
    fun resolve(ids: List<String>): Map<String, String> {
        val parsed =
            ids
                .take(MAX_IDS)
                .mapNotNull { runCatching { UUID.fromString(it) }.getOrNull() }
                .toSet()
        if (parsed.isEmpty()) return emptyMap()
        return members.findAllByObjectIdIn(parsed).associate { it.objectId.toString() to it.displayName }
    }

    companion object {
        const val MAX_IDS = 100
    }
}
