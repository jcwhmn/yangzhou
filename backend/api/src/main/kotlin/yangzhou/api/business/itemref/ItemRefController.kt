package yangzhou.api.business.itemref

import io.swagger.v3.oas.annotations.tags.Tag
import jakarta.validation.Valid
import org.springframework.web.bind.annotation.PostMapping
import org.springframework.web.bind.annotation.RequestBody
import org.springframework.web.bind.annotation.RequestMapping
import org.springframework.web.bind.annotation.RestController
import yangzhou.api.guard.LoginOnly

/** spec 0395(YPJ-620):`YPJ-123` 引用批量解析;可见性由 service 内 ProjectGuard 把关。 */
@Tag(name = "ItemRef", description = "正文 Item 引用批量解析(KEY-编号 → item 标题/状态,受项目可见性)")
@RequestMapping("/api")
@RestController
class ItemRefController(
    private val service: ItemRefService,
) {
    @LoginOnly
    @PostMapping("/item-refs/resolve")
    fun resolve(
        @Valid @RequestBody request: ItemRefResolveRequest,
    ): List<ItemRefService.ItemRef> = service.resolve(request.keys)

    data class ItemRefResolveRequest(
        val keys: List<String> = emptyList(),
    )
}
