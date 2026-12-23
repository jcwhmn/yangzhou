package yangzhou.api.business.mention

import io.swagger.v3.oas.annotations.tags.Tag
import org.springframework.web.bind.annotation.PostMapping
import org.springframework.web.bind.annotation.RequestBody
import org.springframework.web.bind.annotation.RequestMapping
import org.springframework.web.bind.annotation.RestController
import yangzhou.api.guard.LoginOnly

/** spec 0400(YPJ-619):`@{uuid}` 批量解析成当前显示名(改名安全;未知 id 静默不返回)。 */
@Tag(name = "Mention", description = "提及 id → 当前显示名批量解析")
@RequestMapping("/api")
@RestController
class MentionController(
    private val service: MentionService,
) {
    @LoginOnly
    @PostMapping("/mentions/resolve")
    fun resolve(
        @RequestBody request: MentionResolveRequest,
    ): Map<String, String> = service.resolve(request.ids)

    data class MentionResolveRequest(
        val ids: List<String> = emptyList(),
    )
}
