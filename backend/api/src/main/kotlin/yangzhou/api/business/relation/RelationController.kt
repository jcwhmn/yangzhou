package yangzhou.api.business.relation

import org.springframework.http.HttpStatus
import org.springframework.web.bind.annotation.DeleteMapping
import org.springframework.web.bind.annotation.GetMapping
import org.springframework.web.bind.annotation.PathVariable
import org.springframework.web.bind.annotation.PostMapping
import org.springframework.web.bind.annotation.RequestBody
import org.springframework.web.bind.annotation.RequestMapping
import org.springframework.web.bind.annotation.ResponseStatus
import org.springframework.web.bind.annotation.RestController
import java.util.UUID

@RestController
@RequestMapping("/api")
class RelationController(
    private val service: RelationService,
) {
    @GetMapping("/items/{itemId}/relations")
    fun list(
        @PathVariable itemId: UUID,
    ): RelationService.RelationListDto = service.list(itemId)

    @PostMapping("/items/{itemId}/relations")
    @ResponseStatus(HttpStatus.CREATED)
    fun add(
        @PathVariable itemId: UUID,
        @RequestBody request: RelationService.CreateRelationRequest,
    ): RelationService.RelationDto = service.add(itemId, request)

    @DeleteMapping("/relations/{relationItemId}")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    fun remove(
        @PathVariable relationItemId: UUID,
    ) = service.remove(relationItemId)
}
