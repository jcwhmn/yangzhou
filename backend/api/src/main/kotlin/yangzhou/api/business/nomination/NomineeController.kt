package yangzhou.api.business.nomination

import org.springframework.web.bind.annotation.GetMapping
import org.springframework.web.bind.annotation.PathVariable
import org.springframework.web.bind.annotation.RequestMapping
import org.springframework.web.bind.annotation.RequestParam
import org.springframework.web.bind.annotation.RestController
import java.util.UUID

/** spec 0427(YPJ-659):提名候选只读端点(排序复用 rankCandidates,不落笔)。 */
@RestController
@RequestMapping("/api")
class NomineeController(
    private val service: NomineeService,
) {
    @GetMapping("/items/{itemId}/nominees")
    fun nominees(
        @PathVariable itemId: UUID,
        @RequestParam(required = false) role: String?,
    ): List<NomineeService.NomineeDto> = service.nominees(itemId, role ?: "")
}
