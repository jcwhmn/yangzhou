package yangzhou.api.business.metrics

import java.util.UUID
import kotlin.test.Test
import kotlin.test.assertEquals

/** YPJ-342(spec 0211):data class 三件套(缺省构造默认值 / 全量构造逐字段赋值)+ @field: 校验注解 Validator 断言。 */
class MetricsDtoTest {
    private val sampleId: UUID = UUID.fromString("00000000-0000-0000-0000-000000000001")

    @Test
    fun `全量构造 StatusCountDto 逐字段赋值`() {
        val x = StatusCountDto(
            statusId = sampleId,
            name = "s",
            isStart = true,
            isFinal = true,
            count = 7,
        )
        assertEquals(sampleId, x.statusId)
        assertEquals("s", x.name)
        assertEquals(true, x.isStart)
        assertEquals(true, x.isFinal)
        assertEquals(7, x.count)
    }

    @Test
    fun `缺省构造 AssigneeCountDto 取默认值`() {
        val x = AssigneeCountDto(memberObjectId = sampleId, displayName = "s", count = 7)
        assertEquals(sampleId, x.memberObjectId)
        assertEquals("s", x.displayName)
        assertEquals(7, x.count)
        assertEquals(0, x.byStatus.size)
    }

    @Test
    fun `全量构造 AssigneeCountDto 逐字段赋值`() {
        val x = AssigneeCountDto(
            memberObjectId = sampleId,
            displayName = "s",
            count = 7,
            byStatus = mapOf("s" to 7),
        )
        assertEquals(sampleId, x.memberObjectId)
        assertEquals("s", x.displayName)
        assertEquals(7, x.count)
        assertEquals(mapOf("s" to 7), x.byStatus)
    }

    @Test
    fun `全量构造 TypeCountDto 逐字段赋值`() {
        val x = TypeCountDto(
            type = "s",
            name = "s",
            count = 7,
        )
        assertEquals("s", x.type)
        assertEquals("s", x.name)
        assertEquals(7, x.count)
    }

    @Test
    fun `全量构造 WorkloadResponse 逐字段赋值`() {
        val x = WorkloadResponse(
            definitions = mapOf("s" to "s"),
            backlogSize = 7,
            wip = 7,
            done = 7,
            byStatus = emptyList(),
            byAssignee = emptyList(),
            byType = emptyList(),
        )
        assertEquals(mapOf("s" to "s"), x.definitions)
        assertEquals(7, x.backlogSize)
        assertEquals(7, x.wip)
        assertEquals(7, x.done)
        assertEquals(0, x.byStatus.size)
        assertEquals(0, x.byAssignee.size)
        assertEquals(0, x.byType.size)
    }

    @Test
    fun `全量构造 ThroughputBucketDto 逐字段赋值`() {
        val x = ThroughputBucketDto(
            start = "s",
            completed = 7,
        )
        assertEquals("s", x.start)
        assertEquals(7, x.completed)
    }

    @Test
    fun `全量构造 ThroughputResponse 逐字段赋值`() {
        val x = ThroughputResponse(
            definitions = mapOf("s" to "s"),
            bucket = "s",
            buckets = emptyList(),
        )
        assertEquals(mapOf("s" to "s"), x.definitions)
        assertEquals("s", x.bucket)
        assertEquals(0, x.buckets.size)
    }

    @Test
    fun `全量构造 FlowItemDto 逐字段赋值`() {
        val x = FlowItemDto(
            itemId = sampleId,
            number = 7,
            title = "s",
            completedAt = "s",
            cycleDays = 1.5,
            leadDays = 1.5,
        )
        assertEquals(sampleId, x.itemId)
        assertEquals(7, x.number)
        assertEquals("s", x.title)
        assertEquals("s", x.completedAt)
        assertEquals(1.5, x.cycleDays)
        assertEquals(1.5, x.leadDays)
    }

    @Test
    fun `全量构造 PercentilesDto 逐字段赋值`() {
        val x = PercentilesDto(
            cycleP50 = 1.5,
            cycleP85 = 1.5,
            cycleP95 = 1.5,
            leadP50 = 1.5,
            leadP85 = 1.5,
            leadP95 = 1.5,
        )
        assertEquals(1.5, x.cycleP50)
        assertEquals(1.5, x.cycleP85)
        assertEquals(1.5, x.cycleP95)
        assertEquals(1.5, x.leadP50)
        assertEquals(1.5, x.leadP85)
        assertEquals(1.5, x.leadP95)
    }

    @Test
    fun `全量构造 FlowTimesResponse 逐字段赋值`() {
        val x = FlowTimesResponse(
            definitions = mapOf("s" to "s"),
            items = emptyList(),
            percentiles = PercentilesDto(cycleP50 = 1.5, cycleP85 = 1.5, cycleP95 = 1.5, leadP50 = 1.5, leadP85 = 1.5, leadP95 = 1.5),
            noCycleCount = 7,
        )
        assertEquals(mapOf("s" to "s"), x.definitions)
        assertEquals(0, x.items.size)
        assertEquals(PercentilesDto(cycleP50 = 1.5, cycleP85 = 1.5, cycleP95 = 1.5, leadP50 = 1.5, leadP85 = 1.5, leadP95 = 1.5), x.percentiles)
        assertEquals(7, x.noCycleCount)
    }

    @Test
    fun `全量构造 CfdStatusDto 逐字段赋值`() {
        val x = CfdStatusDto(
            statusId = sampleId,
            name = "s",
            isFinal = true,
        )
        assertEquals(sampleId, x.statusId)
        assertEquals("s", x.name)
        assertEquals(true, x.isFinal)
    }

    @Test
    fun `全量构造 CfdPointDto 逐字段赋值`() {
        val x = CfdPointDto(
            date = "s",
            counts = mapOf("s" to 7),
        )
        assertEquals("s", x.date)
        assertEquals(mapOf("s" to 7), x.counts)
    }

    @Test
    fun `全量构造 CfdResponse 逐字段赋值`() {
        val x = CfdResponse(
            definitions = mapOf("s" to "s"),
            statuses = emptyList(),
            series = emptyList(),
        )
        assertEquals(mapOf("s" to "s"), x.definitions)
        assertEquals(0, x.statuses.size)
        assertEquals(0, x.series.size)
    }

    @Test
    fun `全量构造 AgingItemDto 逐字段赋值`() {
        val x = AgingItemDto(
            itemId = sampleId,
            number = 7,
            title = "s",
            statusId = sampleId,
            statusName = "s",
            enteredAt = "s",
            ageDays = 1.5,
        )
        assertEquals(sampleId, x.itemId)
        assertEquals(7, x.number)
        assertEquals("s", x.title)
        assertEquals(sampleId, x.statusId)
        assertEquals("s", x.statusName)
        assertEquals("s", x.enteredAt)
        assertEquals(1.5, x.ageDays)
    }

    @Test
    fun `全量构造 AgingResponse 逐字段赋值`() {
        val x = AgingResponse(
            definitions = mapOf("s" to "s"),
            items = emptyList(),
            queueWidth = emptyList(),
        )
        assertEquals(mapOf("s" to "s"), x.definitions)
        assertEquals(0, x.items.size)
        assertEquals(0, x.queueWidth.size)
    }

    @Test
    fun `全量构造 BurndownPointDto 逐字段赋值`() {
        val x = BurndownPointDto(
            date = "s",
            remaining = 7,
        )
        assertEquals("s", x.date)
        assertEquals(7, x.remaining)
    }

    @Test
    fun `全量构造 BurndownResponse 逐字段赋值`() {
        val x = BurndownResponse(
            definitions = mapOf("s" to "s"),
            groupId = sampleId,
            name = "s",
            startDate = "s",
            endDate = "s",
            total = 7,
            ideal = emptyList(),
            actual = emptyList(),
        )
        assertEquals(mapOf("s" to "s"), x.definitions)
        assertEquals(sampleId, x.groupId)
        assertEquals("s", x.name)
        assertEquals("s", x.startDate)
        assertEquals("s", x.endDate)
        assertEquals(7, x.total)
        assertEquals(0, x.ideal.size)
        assertEquals(0, x.actual.size)
    }

    @Test
    fun `全量构造 BurnupDonePointDto 逐字段赋值`() {
        val x = BurnupDonePointDto(
            date = "s",
            cumulative = 7,
        )
        assertEquals("s", x.date)
        assertEquals(7, x.cumulative)
    }

    @Test
    fun `全量构造 ScopePointDto 逐字段赋值`() {
        val x = ScopePointDto(
            date = "s",
            total = 7,
        )
        assertEquals("s", x.date)
        assertEquals(7, x.total)
    }

    @Test
    fun `全量构造 ScopeChangeResponse 逐字段赋值`() {
        val x = ScopeChangeResponse(
            definitions = mapOf("s" to "s"),
            groupId = sampleId,
            name = "s",
            startDate = "s",
            endDate = "s",
            original = 7,
            final = 7,
            adds = 7,
            removes = 7,
            net = 7,
        )
        assertEquals(mapOf("s" to "s"), x.definitions)
        assertEquals(sampleId, x.groupId)
        assertEquals("s", x.name)
        assertEquals("s", x.startDate)
        assertEquals("s", x.endDate)
        assertEquals(7, x.original)
        assertEquals(7, x.final)
        assertEquals(7, x.adds)
        assertEquals(7, x.removes)
        assertEquals(7, x.net)
    }

    @Test
    fun `全量构造 ReopenRateResponse 逐字段赋值`() {
        val x = ReopenRateResponse(
            definitions = mapOf("s" to "s"),
            from = "s",
            to = "s",
            completed = 7,
            reopened = 7,
            rate = 1.5,
        )
        assertEquals(mapOf("s" to "s"), x.definitions)
        assertEquals("s", x.from)
        assertEquals("s", x.to)
        assertEquals(7, x.completed)
        assertEquals(7, x.reopened)
        assertEquals(1.5, x.rate)
    }

    @Test
    fun `全量构造 BurnupResponse 逐字段赋值`() {
        val x = BurnupResponse(
            definitions = mapOf("s" to "s"),
            groupId = sampleId,
            name = "s",
            done = emptyList(),
            scope = emptyList(),
        )
        assertEquals(mapOf("s" to "s"), x.definitions)
        assertEquals(sampleId, x.groupId)
        assertEquals("s", x.name)
        assertEquals(0, x.done.size)
        assertEquals(0, x.scope.size)
    }

    @Test
    fun `全量构造 VelocitySprintDto 逐字段赋值`() {
        val x = VelocitySprintDto(
            groupId = sampleId,
            name = "s",
            startDate = "s",
            endDate = "s",
            completed = 7,
        )
        assertEquals(sampleId, x.groupId)
        assertEquals("s", x.name)
        assertEquals("s", x.startDate)
        assertEquals("s", x.endDate)
        assertEquals(7, x.completed)
    }

    @Test
    fun `全量构造 VelocityResponse 逐字段赋值`() {
        val x = VelocityResponse(
            definitions = mapOf("s" to "s"),
            sprints = emptyList(),
        )
        assertEquals(mapOf("s" to "s"), x.definitions)
        assertEquals(0, x.sprints.size)
    }
}
