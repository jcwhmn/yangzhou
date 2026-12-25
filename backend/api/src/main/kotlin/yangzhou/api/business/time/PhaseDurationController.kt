package yangzhou.api.business.time

import org.springframework.web.bind.annotation.GetMapping
import org.springframework.web.bind.annotation.PathVariable
import org.springframework.web.bind.annotation.RequestMapping
import org.springframework.web.bind.annotation.RestController
import java.util.UUID

/** YPJ-661(spec 0423):阶段历时读端点(item 级 + 项目按状态聚合)。 */
@RestController
@RequestMapping("/api")
class PhaseDurationController(
    private val service: PhaseDurationService,
) {
    @GetMapping("/items/{itemId}/phase-durations")
    fun itemDurations(
        @PathVariable itemId: UUID,
    ): ItemPhaseDurationsResponse = service.itemDurations(itemId)

    @GetMapping("/projects/{key}/phase-durations")
    fun projectDurations(
        @PathVariable key: String,
    ): ProjectPhaseDurationsResponse = service.projectDurations(key)
}
