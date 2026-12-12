package yangzhou.api.business.search

import org.springframework.web.bind.annotation.GetMapping
import org.springframework.web.bind.annotation.RequestMapping
import org.springframework.web.bind.annotation.RequestParam
import org.springframework.web.bind.annotation.RestController
import yangzhou.api.guard.LoginOnly

@RestController
@RequestMapping("/api")
class SearchController(
    private val service: SearchService,
) {
    @LoginOnly
    @GetMapping("/search")
    fun search(
        @RequestParam q: String,
    ): List<SearchService.SearchResult> = service.search(q)
}
