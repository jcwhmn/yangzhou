package yangzhou.api.cache

import org.springframework.cache.CacheManager
import org.springframework.cache.annotation.Cacheable
import org.springframework.stereotype.Component
import yangzhou.persistence.ItemGroupType
import yangzhou.persistence.Member
import yangzhou.persistence.MemberRole
import yangzhou.persistence.Project
import yangzhou.persistence.Status
import yangzhou.persistence.repository.ItemGroupTypeRepository
import yangzhou.persistence.repository.MemberRepository
import yangzhou.persistence.repository.MemberRoleRepository
import yangzhou.persistence.repository.ProjectRepository
import yangzhou.persistence.repository.StatusRepository
import java.util.UUID

/**
 * YPJ-574(spec 0340):五类读多写少实体的缓存门面。
 * 读 = @Cacheable(跨 bean 调用走代理);写侧在各业务 service 落库后显式调 evict*。
 * TTL(10m,YPJ-603)是逐出遗漏的兜底;JWT filter 不走 member 缓存(禁用即时生效,spec §4)。
 */
@Component
class LookupCache(
    private val cacheManager: CacheManager,
    private val members: MemberRepository,
    private val projects: ProjectRepository,
    private val memberRoles: MemberRoleRepository,
    private val statuses: StatusRepository,
    private val types: ItemGroupTypeRepository,
) {
    @Cacheable(cacheNames = ["member"], key = "#objectId")
    fun memberByObjectId(objectId: UUID): Member? = members.findByObjectId(objectId)

    @Cacheable(cacheNames = ["project"], key = "#key")
    fun projectByKey(key: String): Project? = projects.findByKey(key)

    /** YPJ-588(spec 0352):同名缓存第二把键。与 [projectByKey] 必须成对逐出([evictProject])。 */
    @Cacheable(cacheNames = ["project"], key = "'id:' + #objectId")
    fun projectByObjectId(objectId: UUID): Project? = projects.findByObjectId(objectId)

    @Cacheable(cacheNames = ["member_role"], key = "#memberId")
    fun memberRolesByMember(memberId: Long): List<MemberRole> = memberRoles.findByMemberId(memberId)

    @Cacheable(cacheNames = ["status"], key = "#projectObjectId")
    fun statusesByProject(projectObjectId: UUID): List<Status> = statuses.findByProjectObjectIdOrderByPosition(projectObjectId)

    /** spec §3.2 的 key(projectObjectId+level)在此拆成三个按需查询;三者共用 item_group_type 缓存名,写侧按 project 整体逐出。 */
    @Cacheable(cacheNames = ["item_group_type"], key = "'list:' + #projectObjectId")
    fun groupTypesByProject(projectObjectId: UUID): List<ItemGroupType> = types.findByProjectObjectIdOrderByCreatedAt(projectObjectId)

    @Cacheable(cacheNames = ["item_group_type"], key = "'key:' + #projectObjectId + ':' + #typeKey")
    fun groupTypeByKey(
        projectObjectId: UUID,
        typeKey: String,
    ): ItemGroupType? = types.findByProjectObjectIdAndTypeKey(projectObjectId, typeKey)

    @Cacheable(cacheNames = ["item_group_type"], key = "'level:' + #projectObjectId + ':' + #level")
    fun groupTypeAtLevel(
        projectObjectId: UUID,
        level: Int,
    ): ItemGroupType? = types.findByProjectObjectIdAndLevel(projectObjectId, level)

    fun clearAll() {
        cacheManager.cacheNames.forEach { cacheManager.getCache(it)?.clear() }
    }

    // 写侧逐出:各业务 service 落库后调用(正确性靠这里,TTL 10m 兼遗漏兜底,YPJ-603)
    fun evictMember(objectId: UUID?) = objectId?.let { cacheManager.getCache("member")?.evict(it) }

    /** 项目缓存两把键(key 与 'id:'+objectId)成对清:只清一把会留下互相矛盾的副本。 */
    fun evictProject(project: Project) {
        val cache = cacheManager.getCache("project") ?: return
        cache.evict(project.key)
        project.objectId?.let { cache.evict("id:" + it) }
    }

    fun evictMemberRoles(memberId: Long) = cacheManager.getCache("member_role")?.evict(memberId)

    fun evictStatuses(projectObjectId: UUID) = cacheManager.getCache("status")?.evict(projectObjectId)

    /** 三把 key 都含 projectObjectId,按缓存名整体清(条目少,不值逐键枚举)。 */
    fun evictGroupTypes(projectObjectId: UUID) = cacheManager.getCache("item_group_type")?.clear()
}
