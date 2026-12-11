package yangzhou.api.business.metrics

import org.springframework.web.bind.annotation.GetMapping
import org.springframework.web.bind.annotation.PathVariable
import org.springframework.web.bind.annotation.RequestMapping
import org.springframework.web.bind.annotation.RequestParam
import org.springframework.web.bind.annotation.RestController
import yangzhou.api.guard.ProjectGuard
import java.util.UUID

/** YPJ-45 Flow Metrics 只读 API(spec 0037 §四 / 0038)。纯读,无状态变更。 */
@RestController
@RequestMapping("/api")
class MetricsController(
    private val service: MetricsService,
    private val projectGuard: ProjectGuard,
) {
    @GetMapping("/projects/{key}/metrics/workload")
    fun workload(
        @PathVariable key: String,
    ): WorkloadResponse {
        projectGuard.requireMember(key)
        return service.workload(key)
    }

    @GetMapping("/projects/{key}/metrics/throughput")
    fun throughput(
        @PathVariable key: String,
        @RequestParam from: String?,
        @RequestParam to: String?,
        @RequestParam(defaultValue = "week") bucket: String,
        @RequestParam groupId: UUID?,
    ): ThroughputResponse {
        projectGuard.requireMember(key)
        return service.throughput(key, from, to, bucket, groupId)
    }

    @GetMapping("/projects/{key}/metrics/flow-times")
    fun flowTimes(
        @PathVariable key: String,
        @RequestParam from: String?,
        @RequestParam to: String?,
    ): FlowTimesResponse {
        projectGuard.requireMember(key)
        return service.flowTimes(key, from, to)
    }

    @GetMapping("/projects/{key}/metrics/cfd")
    fun cfd(
        @PathVariable key: String,
        @RequestParam from: String?,
        @RequestParam to: String?,
    ): CfdResponse {
        projectGuard.requireMember(key)
        return service.cfd(key, from, to)
    }

    @GetMapping("/projects/{key}/metrics/aging")
    fun aging(
        @PathVariable key: String,
    ): AgingResponse {
        projectGuard.requireMember(key)
        return service.aging(key)
    }

    @GetMapping("/projects/{key}/metrics/burndown")
    fun burndown(
        @PathVariable key: String,
        @RequestParam groupId: UUID,
    ): BurndownResponse {
        projectGuard.requireMember(key)
        return service.burndown(key, groupId)
    }

    @GetMapping("/projects/{key}/metrics/burnup")
    fun burnup(
        @PathVariable key: String,
        @RequestParam groupId: UUID,
    ): BurnupResponse {
        projectGuard.requireMember(key)
        return service.burnup(key, groupId)
    }

    @GetMapping("/projects/{key}/metrics/scope-change")
    fun scopeChange(
        @PathVariable key: String,
        @RequestParam groupId: UUID,
    ): ScopeChangeResponse {
        projectGuard.requireMember(key)
        return service.scopeChange(key, groupId)
    }

    @GetMapping("/projects/{key}/metrics/reopen-rate")
    fun reopenRate(
        @PathVariable key: String,
        @RequestParam from: String?,
        @RequestParam to: String?,
    ): ReopenRateResponse {
        projectGuard.requireMember(key)
        return service.reopenRate(key, from, to)
    }

    @GetMapping("/projects/{key}/metrics/velocity")
    fun velocity(
        @PathVariable key: String,
    ): VelocityResponse {
        projectGuard.requireMember(key)
        return service.velocity(key)
    }
}
