package yangzhou.api.business.time

import org.springframework.http.HttpStatus
import org.springframework.web.bind.annotation.DeleteMapping
import org.springframework.web.bind.annotation.GetMapping
import org.springframework.web.bind.annotation.PatchMapping
import org.springframework.web.bind.annotation.PathVariable
import org.springframework.web.bind.annotation.PostMapping
import org.springframework.web.bind.annotation.RequestBody
import org.springframework.web.bind.annotation.RequestMapping
import org.springframework.web.bind.annotation.RequestParam
import org.springframework.web.bind.annotation.ResponseStatus
import org.springframework.web.bind.annotation.RestController
import java.util.UUID

@RestController
@RequestMapping("/api")
class TimeEntryController(
    private val service: TimeEntryService,
    private val projectGuard: yangzhou.api.guard.ProjectGuard,
) {
    @PostMapping("/items/{itemId}/time-entries")
    @ResponseStatus(HttpStatus.CREATED)
    fun create(
        @PathVariable itemId: UUID,
        @RequestBody request: CreateTimeEntryRequest,
    ): TimeEntryService.TimeEntryDto = service.create(itemId, request.minutes, request.startedAt, request.endedAt, request.note?.takeIf { it.isNotBlank() })

    @PostMapping("/time-entries/{entryId}/stop")
    fun stop(
        @PathVariable entryId: UUID,
    ): TimeEntryService.TimeEntryDto = service.stop(entryId)

    /** spec 0255(YPJ-272):修正分钟/备注或确认冻结;区间不可改。 */
    @PatchMapping("/time-entries/{entryId}")
    fun update(
        @PathVariable entryId: UUID,
        @RequestBody request: UpdateTimeEntryRequest,
    ): TimeEntryService.TimeEntryDto = service.update(entryId, request.minutes, request.note, request.confirm)

    /** spec 0255(YPJ-272):删除;auto 段写墓碑,引擎不再重建。 */
    @DeleteMapping("/time-entries/{entryId}")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    fun delete(
        @PathVariable entryId: UUID,
    ) = service.delete(entryId)

    @GetMapping("/items/{itemId}/time-entries")
    fun listForItem(
        @PathVariable itemId: UUID,
    ): TimeEntryService.ItemTimeLog = service.listForItem(itemId)

    @GetMapping("/projects/{key}/time-summary")
    fun summary(
        @PathVariable key: String,
    ): List<TimeEntryService.MemberSummary> {
        projectGuard.requireMember(key) // 行 6/7 读门(spec 0182)
        return service.summary(key)
    }

    /** YPJ-179(spec 0124):项目工时报表(byMember/byType/byDay;from/to ISO-8601 闭区间,groupId 限组成员 item)。 */
    @GetMapping("/projects/{key}/time-report")
    fun report(
        @PathVariable key: String,
        @RequestParam from: String?,
        @RequestParam to: String?,
        @RequestParam groupId: UUID?,
    ): TimeReportDto {
        projectGuard.requireMember(key) // 行 6/7 读门(spec 0182)
        return service.report(key, from, to, groupId)
    }

    @GetMapping("/items/{itemId}/time-entry-suggestions")
    fun suggestions(
        @PathVariable itemId: UUID,
    ): List<TimeEntryService.SuggestedEntry> = service.suggest(itemId)
}
