package yangzhou.api.business.github

import jakarta.validation.Valid
import org.springframework.http.HttpStatus
import org.springframework.http.ResponseEntity
import org.springframework.web.bind.annotation.PathVariable
import org.springframework.web.bind.annotation.PostMapping
import org.springframework.web.bind.annotation.RequestBody
import org.springframework.web.bind.annotation.RequestMapping
import org.springframework.web.bind.annotation.RestController
import java.util.UUID

@RestController
@RequestMapping("/api")
class GithubBranchController(
    private val service: GithubBranchService,
) {
    @PostMapping("/items/{itemId}/git-refs")
    fun attachGitRef(
        @PathVariable itemId: UUID,
        @Valid @RequestBody request: AttachGitRefRequest,
    ): GithubBranchService.BranchDto = service.attach(itemId, request.repo, request.ref)

    @PostMapping("/items/{itemId}/branches")
    fun createBranch(
        @PathVariable itemId: UUID,
        @Valid @RequestBody request: CreateBranchRequest,
    ): ResponseEntity<GithubBranchService.BranchDto> {
        val dto = service.createBranch(itemId, request.repoId!!, request.baseBranch, request.name)
        // spec 0425(YPJ-663):首次建 201,幂等命中 200
        val status = if (dto.created) HttpStatus.CREATED else HttpStatus.OK
        return ResponseEntity.status(status).body(dto)
    }
}
