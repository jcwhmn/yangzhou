package yangzhou.persistence.repository

import org.springframework.data.jdbc.repository.query.Modifying
import org.springframework.data.jdbc.repository.query.Query
import org.springframework.data.repository.CrudRepository
import org.springframework.data.repository.Repository
import yangzhou.persistence.Attachment
import yangzhou.persistence.AttributeDefinition
import yangzhou.persistence.BoardItemOrder
import yangzhou.persistence.Capability
import yangzhou.persistence.ChecklistItem
import yangzhou.persistence.Comment
import yangzhou.persistence.ContentTemplate
import yangzhou.persistence.Favorite
import yangzhou.persistence.GroupActivity
import yangzhou.persistence.GroupStatus
import yangzhou.persistence.GroupStatusHistory
import yangzhou.persistence.Invite
import yangzhou.persistence.Item
import yangzhou.persistence.ItemActivity
import yangzhou.persistence.ItemAttribute
import yangzhou.persistence.ItemCommitSnapshot
import yangzhou.persistence.ItemDependency
import yangzhou.persistence.ItemGitRef
import yangzhou.persistence.ItemGroup
import yangzhou.persistence.ItemGroupBaseline
import yangzhou.persistence.ItemGroupMember
import yangzhou.persistence.ItemGroupMemberHistory
import yangzhou.persistence.ItemGroupType
import yangzhou.persistence.ItemLabel
import yangzhou.persistence.ItemParticipant
import yangzhou.persistence.ItemRelation
import yangzhou.persistence.ItemStatusHistory
import yangzhou.persistence.ItemType
import yangzhou.persistence.Member
import yangzhou.persistence.MemberBlacklist
import yangzhou.persistence.MemberRole
import yangzhou.persistence.MemberToken
import yangzhou.persistence.Milestone
import yangzhou.persistence.MilestoneItem
import yangzhou.persistence.Nomination
import yangzhou.persistence.Notification
import yangzhou.persistence.Project
import yangzhou.persistence.ProjectMember
import yangzhou.persistence.ProjectRepo
import yangzhou.persistence.ProjectView
import yangzhou.persistence.ProjectWorkflowRule
import yangzhou.persistence.Release
import yangzhou.persistence.ReleaseItem
import yangzhou.persistence.ReleaseItemHistory
import yangzhou.persistence.Requirement
import yangzhou.persistence.Status
import yangzhou.persistence.Team
import yangzhou.persistence.TeamMember
import yangzhou.persistence.TimeEntry
import yangzhou.persistence.WorkActivityEvent
import yangzhou.persistence.WorkTimeDismissal
import yangzhou.persistence.Workspace
import java.time.Instant
import java.time.LocalDate
import java.util.UUID

interface WorkspaceRepository : CrudRepository<Workspace, Long> {
    /** D6(spec 0052):bootstrap 并发占位锁(事务级 advisory lock,事务提交自动释放);包一层 select 使行可映射。 */
    @org.springframework.data.jdbc.repository.query.Query(
        "select 0 as locked where (select pg_advisory_xact_lock(hashtext('bootstrap'))) is null",
    )
    fun lockBootstrap(): Int?
}

interface MemberRepository : CrudRepository<Member, Long> {
    fun findAllByObjectIdIn(objectIds: Collection<UUID>): List<Member>

    fun findByUsername(username: String): Member?

    fun findByObjectId(objectId: UUID): Member?

    fun findByWorkspaceObjectId(workspaceObjectId: UUID): List<Member>

    fun findByWorkspaceObjectIdAndGithubUsername(
        workspaceObjectId: UUID,
        githubUsername: String,
    ): Member?
}

interface TeamRepository : CrudRepository<Team, Long> {
    fun findByWorkspaceObjectId(workspaceObjectId: UUID): List<Team>

    fun findByWorkspaceObjectIdAndName(
        workspaceObjectId: UUID,
        name: String,
    ): Team?

    fun findByObjectId(objectId: UUID): Team?

    fun existsByWorkspaceObjectIdAndName(
        workspaceObjectId: UUID,
        name: String,
    ): Boolean
}

interface TeamMemberRepository : CrudRepository<TeamMember, Long> {
    fun findByTeamObjectId(teamObjectId: UUID): List<TeamMember>

    fun existsByTeamObjectIdAndMemberObjectId(
        teamObjectId: UUID,
        memberObjectId: UUID,
    ): Boolean
}

interface ItemActivityRepository : CrudRepository<ItemActivity, Long> {
    fun findByItemObjectIdOrderByCreatedAtDesc(item_object_id: UUID): List<ItemActivity>

    fun findByKindAndCreatedAtBetween(
        kind: String,
        start: java.time.Instant,
        end: java.time.Instant,
    ): List<ItemActivity>

    fun countByActorMemberObjectId(actorMemberObjectId: UUID?): Long
}

interface ItemStatusHistoryRepository : CrudRepository<ItemStatusHistory, Long> {
    fun findByItemObjectIdOrderByCreatedAtAsc(item_object_id: UUID): List<ItemStatusHistory>

    /** YPJ-132(spec 0171):批量取生命周期派生用迁移行;created_at+id 排序与 forProject 同序(序即破并列序)。 */
    fun findByItemObjectIdInOrderByCreatedAtAscIdAsc(item_object_ids: Collection<UUID>): List<ItemStatusHistory>

    /** spec 0424(YPJ-657):该票是否曾进入过指定状态集合(首次进 ACTIVE 判定)。 */
    fun existsByItemObjectIdAndToStatusObjectIdIn(itemObjectId: UUID, toStatusObjectIds: Collection<UUID>): Boolean

    /** YPJ-575(spec 0339):completedAt 下推;0377(YPJ-635)当前轮口径——仅当**末条迁移**(任意目标)就是迁入 FINAL 才返回,与 LifecycleTimes.completedAt 逐字等价。 */
    @Query(
        """SELECT h.item_object_id AS item_object_id, h.created_at AS completed_at
            FROM item_status_history h
            WHERE h.item_object_id IN (:itemObjectIds)
              AND h.id = (SELECT MAX(h2.id) FROM item_status_history h2 WHERE h2.item_object_id = h.item_object_id)
              AND h.to_status_object_id IN (:finalIds)""",
    )
    fun completedAtByItemIn(itemObjectIds: Collection<UUID>, finalIds: Collection<UUID>): List<ItemCompletedAtByItem>

    /**
     * YPJ-575(spec 0339 D1):startedAt 下推——SQL 窗口复刻 LifecycleTimes.startedAt 轮次口径(0262/YPJ-377):
     * lag 补 prevTo 推断 from 缺失;origin = 末条 eff_from ∈ start∪final 的 created_at;
     * 末条 to ∈ start(回退待办)→ NULL;origin 缺失回落首条 created_at。
     */
    @Query(
        """WITH w AS (
            SELECT h.item_object_id,
                   COALESCE(h.from_status_object_id, LAG(h.to_status_object_id) OVER (PARTITION BY h.item_object_id ORDER BY h.created_at, h.id)) AS eff_from,
                   h.created_at,
                   h.to_status_object_id,
                   ROW_NUMBER() OVER (PARTITION BY h.item_object_id ORDER BY h.created_at, h.id) AS rn,
                   COUNT(*) OVER (PARTITION BY h.item_object_id) AS total
            FROM item_status_history h
            WHERE h.item_object_id IN (:itemObjectIds)
        )
        SELECT item_object_id AS item_object_id,
               CASE
                 WHEN MAX(CASE WHEN rn = total AND to_status_object_id IN (:startIds) THEN 1 END) = 1 THEN NULL
                 ELSE COALESCE(
                     MAX(CASE WHEN eff_from IN (:startIds) OR eff_from IN (:finalIds) THEN created_at END),
                     MIN(created_at)
                 )
               END AS started_at
        FROM w
        GROUP BY item_object_id""",
    )
    fun startedAtByItemIn(itemObjectIds: Collection<UUID>, startIds: Collection<UUID>, finalIds: Collection<UUID>): List<ItemStartedAtByItem>

    fun countByActorMemberObjectId(actorMemberObjectId: UUID?): Long

    /** YPJ-222(spec 0147):项目内全部状态迁移行(软删 item 排除),供甘特实际起止推导;序即破并列序。 */
    @Query(
        """SELECT h.* FROM item_status_history h
            JOIN item i ON i.object_id = h.item_object_id
            WHERE i.project_object_id = :projectId AND i.deleted_at IS NULL
            ORDER BY h.item_object_id, h.created_at, h.id""",
    )
    fun forProject(projectId: UUID): List<ItemStatusHistory>
}

/** YPJ-269(spec 0174):组状态史——每次组状态变更一行(from null=初始进入);生命周期派生数据源。 */
interface GroupStatusHistoryRepository : CrudRepository<GroupStatusHistory, Long> {
    fun findByGroupObjectIdOrderByCreatedAtAscIdAsc(groupObjectId: UUID): List<GroupStatusHistory>

    /** spec 0263:列表端点批量派生 completedAt(一次取一批组的史行,不逐组查)。 */
    fun findByGroupObjectIdInOrderByCreatedAtAscIdAsc(groupObjectIds: Collection<UUID>): List<GroupStatusHistory>
}

interface AttributeDefinitionRepository : CrudRepository<AttributeDefinition, Long> {
    fun findAllByObjectIdIn(objectIds: Collection<UUID>): List<AttributeDefinition>

    fun findByWorkspaceObjectId(workspaceObjectId: UUID): List<AttributeDefinition>

    fun findByWorkspaceObjectIdAndName(
        workspaceObjectId: UUID,
        name: String,
    ): AttributeDefinition?

    fun findByWorkspaceObjectIdAndObjectId(
        workspaceObjectId: UUID,
        objectId: UUID,
    ): AttributeDefinition?

    fun existsByWorkspaceObjectIdAndName(
        workspaceObjectId: UUID,
        name: String,
    ): Boolean

    fun findByWorkspaceObjectIdAndParentObjectIdIsNullOrderByKindAscIdAsc(workspaceObjectId: UUID): List<AttributeDefinition>

    fun findByWorkspaceObjectIdAndKind(workspaceObjectId: UUID, kind: String): List<AttributeDefinition>

    fun findByWorkspaceObjectIdAndKindAndName(workspaceObjectId: UUID, kind: String, name: String): AttributeDefinition?
}

/** spec 0422(YPJ-658):提名。transition*IfPending 为原子条件迁移(并发双 accept 只有一个命中)。 */
interface NominationRepository : CrudRepository<Nomination, Long> {
    fun findByObjectId(objectId: UUID): Nomination?

    fun findByItemObjectIdAndStatus(itemObjectId: UUID, status: String): List<Nomination>

    fun findByItemObjectIdOrderByCreatedAtDescIdDesc(itemObjectId: UUID): List<Nomination>

    fun findByNomineeMemberObjectIdAndStatusOrderByCreatedAtDescIdDesc(nomineeMemberObjectId: UUID, status: String): List<Nomination>

    fun findByNomineeMemberObjectIdOrderByCreatedAtDescIdDesc(nomineeMemberObjectId: UUID): List<Nomination>

    fun findByNominatorMemberObjectIdAndStatusOrderByCreatedAtDescIdDesc(nominatorMemberObjectId: UUID, status: String): List<Nomination>

    fun findByNominatorMemberObjectIdOrderByCreatedAtDescIdDesc(nominatorMemberObjectId: UUID): List<Nomination>

    /** 看板徽标:按项目拉 pending(跨 item,一次查询防 N+1)。 */
    @Query(
        """select n.* from nomination n
            join item i on i.object_id = n.item_object_id
            where i.project_object_id = :projectObjectId and n.status = :status""",
    )
    fun findByProjectObjectIdAndStatus(projectObjectId: UUID, status: String): List<Nomination>

    @Modifying
    @Query(
        """update nomination set status = :to, note = :note, responded_at = :now
            where object_id = :objectId and status = 'pending'""",
    )
    fun transitionIfPending(
        objectId: UUID,
        to: String,
        note: String?,
        now: Instant,
    ): Int

    @Modifying
    @Query(
        """update nomination set status = 'cancelled', reason = :reason, responded_at = :now
            where item_object_id = :itemObjectId and status = 'pending'""",
    )
    fun cancelAllPendingByItem(
        itemObjectId: UUID,
        reason: String,
        now: Instant,
    ): Int

    /** 接受后作废同票其它 pending(不含刚接受这条);返回被作废行集供逐条通知提名者。 */
    @Query(
        """select * from nomination where item_object_id = :itemObjectId and status = 'pending'""",
    )
    fun findPendingByItem(itemObjectId: UUID): List<Nomination>

    /** spec 0422 §6.8(YPJ-660):票转终态/软删整棵子树时一次取 pending,避免逐票查询。 */
    @Query(
        """select * from nomination where item_object_id in (:itemObjectIds) and status = 'pending'""",
    )
    fun findPendingByItemObjectIdIn(itemObjectIds: Collection<UUID>): List<Nomination>

    @Modifying
    @Query(
        """update nomination set status = 'cancelled', reason = :reason, responded_at = :now
            where item_object_id in (:itemObjectIds) and status = 'pending'""",
    )
    fun cancelAllPendingByItemObjectIdIn(
        itemObjectIds: Collection<UUID>,
        reason: String,
        now: Instant,
    ): Int

    /** spec 0422 §6.4(YPJ-660):成员维度的作废走事件点(停用/移出项目),不靠定时扫。 */
    @Query(
        """select n.* from nomination n
            join item i on i.object_id = n.item_object_id
            where n.status = 'pending' and n.nominator_member_object_id = :memberObjectId
              and i.project_object_id = :projectObjectId""",
    )
    fun findPendingByNominatorInProject(
        memberObjectId: UUID,
        projectObjectId: UUID,
    ): List<Nomination>

    /** 单行作废(成员停用/移出项目扫路):带 reason,条件 UPDATE 幂等。 */
    @Modifying
    @Query(
        """update nomination set status = 'cancelled', reason = :reason, responded_at = :now
            where object_id = :objectId and status = 'pending'""",
    )
    fun cancelIfPending(
        objectId: UUID,
        reason: String,
        now: Instant,
    ): Int
}

/** spec 0424(YPJ-657):票参与者。回填查询为幂等 INSERT ... WHERE NOT EXISTS(含软移出)。 */
interface ItemParticipantRepository : CrudRepository<ItemParticipant, Long> {
    fun findByItemObjectIdAndRemovedAtIsNullOrderByAddedAtAscIdAsc(itemObjectId: UUID): List<ItemParticipant>

    fun existsByItemObjectIdAndMemberObjectIdAndRoleObjectIdAndRemovedAtIsNull(
        itemObjectId: UUID,
        memberObjectId: UUID,
        roleObjectId: UUID,
    ): Boolean

    @Modifying
    @Query(
        """INSERT INTO item_participant (object_id, item_object_id, member_object_id, role_object_id, source, added_at, removed_at, created_by_object_id)
            SELECT gen_random_uuid(), i.object_id, i.assignee_object_id, r.object_id, 'derived', now(), null, null
            FROM item i
            JOIN project p ON p.object_id = i.project_object_id
            JOIN attribute_definition r ON r.workspace_object_id = p.workspace_object_id AND r.kind = 'role' AND r.name = 'developer'
            WHERE i.assignee_object_id IS NOT NULL
              AND NOT EXISTS (SELECT 1 FROM item_participant ip
                              WHERE ip.item_object_id = i.object_id AND ip.member_object_id = i.assignee_object_id AND ip.role_object_id = r.object_id)""",
    )
    fun backfillFromAssignee(): Int

    @Modifying
    @Query(
        """WITH dedup AS (
            SELECT DISTINCT i.object_id AS item_oid, m.object_id AS member_oid, r.object_id AS role_oid
            FROM item_activity a
            JOIN item i ON i.object_id = a.item_object_id
            JOIN project p ON p.object_id = i.project_object_id
            JOIN attribute_definition r ON r.workspace_object_id = p.workspace_object_id AND r.kind = 'role' AND r.name = 'developer'
            JOIN member m ON m.workspace_object_id = p.workspace_object_id
             AND ((a.kind = 'claimed' AND m.object_id = a.actor_member_object_id)
               OR (a.kind IN ('assigned', 'reassigned') AND m.display_name = a.new_value
                   AND (SELECT COUNT(*) FROM member m2 WHERE m2.workspace_object_id = p.workspace_object_id AND m2.display_name = a.new_value) = 1))
            WHERE a.kind IN ('assigned', 'reassigned', 'claimed')
        )
        INSERT INTO item_participant (object_id, item_object_id, member_object_id, role_object_id, source, added_at, removed_at, created_by_object_id)
        SELECT gen_random_uuid(), d.item_oid, d.member_oid, d.role_oid, 'derived', now(), null, null
        FROM dedup d
        WHERE NOT EXISTS (SELECT 1 FROM item_participant ip
                          WHERE ip.item_object_id = d.item_oid AND ip.member_object_id = d.member_oid AND ip.role_object_id = d.role_oid)""",
    )
    fun backfillFromActivity(): Int

    @Modifying
    @Query(
        """WITH dedup AS (
            SELECT DISTINCT i.object_id AS item_oid, t.member_object_id AS member_oid, r.object_id AS role_oid
            FROM time_entry t
            JOIN item i ON i.object_id = t.item_object_id
            JOIN project p ON p.object_id = i.project_object_id
            JOIN attribute_definition r ON r.workspace_object_id = p.workspace_object_id AND r.kind = 'role' AND r.name = 'developer'
        )
        INSERT INTO item_participant (object_id, item_object_id, member_object_id, role_object_id, source, added_at, removed_at, created_by_object_id)
        SELECT gen_random_uuid(), d.item_oid, d.member_oid, d.role_oid, 'derived', now(), null, null
        FROM dedup d
        WHERE NOT EXISTS (SELECT 1 FROM item_participant ip
                          WHERE ip.item_object_id = d.item_oid AND ip.member_object_id = d.member_oid AND ip.role_object_id = d.role_oid)""",
    )
    fun backfillFromTimeEntries(): Int
}

interface CapabilityRepository : CrudRepository<Capability, Long> {
    fun findByMemberObjectId(memberObjectId: UUID): List<Capability>

    /** YPJ-583:成员页一次读全部成员的能力目录(1 条查询替掉 N 条)。 */
    fun findAllByMemberObjectIdIn(memberObjectIds: Collection<UUID>): List<Capability>

    fun findByMemberObjectIdAndAttributeDefinitionObjectId(
        memberObjectId: UUID,
        attributeDefinitionObjectId: UUID,
    ): Capability?

    fun deleteByMemberObjectId(memberObjectId: UUID)
}

interface ProjectRepository : CrudRepository<Project, Long> {
    // YPJ-128:写事务统一锁序——FOR UPDATE 拿 project 行锁,消 project/item 反序环(spec 0096)
    @Query("select object_id from project where object_id = :id for update")
    fun lockByObjectId(id: UUID): UUID?
    fun findByKey(key: String): Project?

    fun findByObjectId(objectId: UUID): Project?

    fun findAllByObjectIdIn(objectIds: Collection<UUID>): List<Project>

    fun existsByKey(key: String): Boolean

    /**
     * YPJ-593(spec 0362 §3):项目响应版本元组——覆盖影响 /items、/board 响应体的全部表。
     * 无审计列可用的表(status/member/time_entry/item_group_member/item_dependency/board_item_order)改取值聚合
     * (board_item_order 的 move 不碰 updated_at,必须按 position 聚合);
     * 运行中计时按分钟口径计入 sum(ended_at 折算分钟数),分钟数不跳则元组不变。
     */
    @Query(
        """SELECT concat_ws('|',
            (SELECT count(*) FROM item i WHERE i.project_object_id = :projectObjectId AND i.deleted_at IS NULL),
            (SELECT COALESCE(max(i.updated_at)::text, '-') FROM item i WHERE i.project_object_id = :projectObjectId),
            (SELECT count(*) FROM item_attribute a JOIN item i ON i.object_id = a.item_object_id WHERE i.project_object_id = :projectObjectId),
            (SELECT COALESCE(max(a.updated_at)::text, '-') FROM item_attribute a JOIN item i ON i.object_id = a.item_object_id WHERE i.project_object_id = :projectObjectId),
            (SELECT count(*) FROM item_label l JOIN item i ON i.object_id = l.item_object_id WHERE i.project_object_id = :projectObjectId),
            (SELECT COALESCE(max(l.updated_at)::text, '-') FROM item_label l JOIN item i ON i.object_id = l.item_object_id WHERE i.project_object_id = :projectObjectId),
            (SELECT count(*) FROM requirement r JOIN item i ON i.object_id = r.item_object_id WHERE i.project_object_id = :projectObjectId),
            (SELECT COALESCE(max(r.updated_at)::text, '-') FROM requirement r JOIN item i ON i.object_id = r.item_object_id WHERE i.project_object_id = :projectObjectId),
            (SELECT count(*) FROM item_dependency d JOIN item i ON i.object_id = d.item_object_id WHERE i.project_object_id = :projectObjectId),
            (SELECT COALESCE(max(d.created_at)::text, '-') FROM item_dependency d JOIN item i ON i.object_id = d.item_object_id WHERE i.project_object_id = :projectObjectId),
            (SELECT COALESCE(md5(string_agg(d.item_object_id::text || '>' || d.depends_on_item_object_id::text, ',')) , '-') FROM item_dependency d JOIN item i ON i.object_id = d.item_object_id WHERE i.project_object_id = :projectObjectId),
            (SELECT count(*) FROM item_status_history h JOIN item i ON i.object_id = h.item_object_id WHERE i.project_object_id = :projectObjectId),
            (SELECT COALESCE(max(h.updated_at)::text, '-') FROM item_status_history h JOIN item i ON i.object_id = h.item_object_id WHERE i.project_object_id = :projectObjectId),
            (SELECT count(*) FROM time_entry t JOIN item i ON i.object_id = t.item_object_id WHERE i.project_object_id = :projectObjectId),
            (SELECT COALESCE(sum(COALESCE(t.minutes, FLOOR(EXTRACT(EPOCH FROM (COALESCE(t.ended_at, now()) - t.started_at)) / 60)::bigint)), 0)::text FROM time_entry t JOIN item i ON i.object_id = t.item_object_id WHERE i.project_object_id = :projectObjectId),
            (SELECT COALESCE(max(t.started_at)::text, '-') FROM time_entry t JOIN item i ON i.object_id = t.item_object_id WHERE i.project_object_id = :projectObjectId),
            (SELECT COALESCE(max(t.ended_at)::text, '-') FROM time_entry t JOIN item i ON i.object_id = t.item_object_id WHERE i.project_object_id = :projectObjectId),
            (SELECT count(*) FROM board_item_order b WHERE b.project_object_id = :projectObjectId),
            (SELECT COALESCE(md5(string_agg(b.item_object_id::text || '>' || b.position::text, ',' ORDER BY b.item_object_id)), '-') FROM board_item_order b WHERE b.project_object_id = :projectObjectId),
            (SELECT count(*) FROM item_group g WHERE g.project_object_id = :projectObjectId),
            (SELECT COALESCE(max(g.updated_at)::text, '-') FROM item_group g WHERE g.project_object_id = :projectObjectId),
            (SELECT count(*) FROM item_group_member m JOIN item_group g ON g.object_id = m.group_object_id WHERE g.project_object_id = :projectObjectId),
            (SELECT COALESCE(max(m.created_at)::text, '-') FROM item_group_member m JOIN item_group g ON g.object_id = m.group_object_id WHERE g.project_object_id = :projectObjectId),
            (SELECT count(*) FROM status s WHERE s.project_object_id = :projectObjectId),
            (SELECT COALESCE(md5(string_agg(s.name || COALESCE(s.icon, '') || s.status_type || COALESCE(s.wip_limit::text, '') || s.position::text, ',' ORDER BY s.object_id)), '-') FROM status s WHERE s.project_object_id = :projectObjectId),
            (SELECT count(*) FROM attribute_definition ad JOIN project p ON p.object_id = :projectObjectId WHERE ad.workspace_object_id = p.workspace_object_id),
            (SELECT COALESCE(max(ad.updated_at)::text, '-') FROM attribute_definition ad JOIN project p ON p.object_id = :projectObjectId WHERE ad.workspace_object_id = p.workspace_object_id),
            (SELECT count(*) FROM member mb JOIN project p ON p.object_id = :projectObjectId WHERE mb.workspace_object_id = p.workspace_object_id),
            (SELECT COALESCE(md5(string_agg(mb.display_name || COALESCE(mb.color, ''), ',' ORDER BY mb.object_id)), '-') FROM member mb JOIN project p ON p.object_id = :projectObjectId WHERE mb.workspace_object_id = p.workspace_object_id),
            (SELECT p.updated_at::text FROM project p WHERE p.object_id = :projectObjectId))""",
    )
    fun responseVersionTuple(projectObjectId: UUID): String?
}

interface ProjectMemberRepository : CrudRepository<ProjectMember, Long> {
    fun findByProjectObjectId(projectObjectId: UUID): List<ProjectMember>

    fun findByProjectObjectIdOrderByIdAsc(projectObjectId: UUID): List<ProjectMember>

    fun existsByProjectObjectIdAndMemberObjectId(
        projectObjectId: UUID,
        memberObjectId: UUID,
    ): Boolean

    fun findByProjectObjectIdAndMemberObjectId(
        projectObjectId: UUID,
        memberObjectId: UUID,
    ): ProjectMember?

    /** S3(YPJ-299):成员的池行全集(可见性过滤/requirePoolEditor 交集用)。 */
    fun findByMemberObjectId(memberObjectId: UUID): List<ProjectMember>

    /** YPJ-306:目录 projectIds 批取(池∪角色≡池:setRole 必在池、remove 出池即撤角色)。 */
    fun findByMemberObjectIdIn(memberObjectIds: Collection<UUID>): List<ProjectMember>
}

interface CommentRepository : CrudRepository<Comment, Long> {
    fun findByItemObjectIdOrderByCreatedAtDesc(itemObjectId: UUID): List<Comment>

    fun findByItemObjectId(itemObjectId: UUID): List<Comment>

    fun findByObjectId(objectId: UUID): Comment?

    fun countByAuthorMemberObjectId(authorMemberObjectId: UUID): Long
}

interface StatusRepository : CrudRepository<Status, Long> {
    fun findAllByObjectIdIn(objectIds: Collection<UUID>): List<Status>

    fun findByProjectObjectIdOrderByPosition(projectObjectId: UUID): List<Status>

    fun findByProjectObjectIdAndObjectId(
        projectObjectId: UUID,
        objectId: UUID,
    ): Status?

    fun findByObjectId(objectId: UUID): Status?

    fun deleteByObjectId(objectId: UUID)
}

interface ItemRepository : CrudRepository<Item, Long> {
    fun findByObjectId(objectId: UUID): Item?

    fun findAllByObjectIdIn(objectIds: Collection<UUID>): List<Item>

    fun findByProjectObjectIdAndStatusObjectId(
        projectObjectId: UUID,
        statusObjectId: UUID,
    ): List<Item>

    fun findByProjectObjectIdAndDeletedAtIsNullOrderByNumber(projectObjectId: UUID): List<Item>

    fun findByDeletedAtIsNotNullOrderByDeletedAtDesc(): List<Item>

    /** spec 0117(YPJ-173):S0→有组转换清标记(有组项目二元模型：sprint ∨ backlog，标记仅存于无组项目）。 */
    @Modifying
    @Query("UPDATE item SET on_board = false WHERE project_object_id = :pid AND on_board = true")
    fun clearOnBoard(pid: UUID): Int

    fun findByProjectObjectIdAndNumber(
        projectObjectId: UUID,
        number: Int,
    ): Item?

    fun findByAssigneeObjectIdAndDeletedAtIsNull(assigneeObjectId: UUID): List<Item>

    fun findByProjectObjectIdAndExternalRef(
        projectObjectId: UUID,
        externalRef: String,
    ): Item?

    fun existsByParentObjectId(parentObjectId: UUID): Boolean

    fun existsByParentObjectIdAndDeletedAtIsNull(parentObjectId: UUID): Boolean

    /** spec 0276(YPJ-421):未删子票的父 objectId 集合——container 派生口径唯一来源。 */
    @Query("select distinct i.parent_object_id from item i where i.parent_object_id in (:ids) and i.deleted_at is null")
    fun findParentObjectIdsIn(ids: Collection<UUID>): List<UUID>

    /** YPJ-571(spec 0336):board/items 过滤未删票只取 object_id(替代 findAllByObjectIdIn 拉整行实体)。 */
    @Query("select i.object_id from item i where i.object_id in (:ids) and i.deleted_at is null")
    fun findActiveObjectIdsIn(ids: Collection<UUID>): List<UUID>

    fun findByObjectIdIn(objectIds: Collection<UUID>): List<Item>

    /** spec 0422 §5.4(0428 §4):待提名兜底——无 owner、建票早于 cutoff(工作日时长后续精算)、未删除、非终态、
     *  已进入工作范围(上板/有排期,backlog 未排期不算)、且该票未发过 `nomination_reminder` 留痕(同票只提醒一次)。 */
    @Query(
        """select i.* from item i
            where i.assignee_object_id is null
              and i.deleted_at is null
              and i.created_at < :cutoff
              and (i.on_board or i.start_date is not null or i.due_date is not null)
              and not exists (select 1 from status s
                              where s.object_id = i.status_object_id and s.status_type = 'FINAL')
              and not exists (select 1 from nomination n
                              where n.item_object_id = i.object_id and n.status = 'pending' and n.target = 'owner')
              and not exists (select 1 from item_activity a
                              where a.item_object_id = i.object_id and a.kind = 'nomination_reminder')""",
    )
    fun findUnownedForReminder(cutoff: Instant): List<Item>

    /** YPJ-177(spec 0123):item type 删除守卫——类型在用计数。注意方法名用实体真实属性 type(非 typeKey,派生查询按属性路径解析)。 */
    fun countByProjectObjectIdAndType(
        projectObjectId: UUID,
        type: String,
    ): Long
}

/** YPJ-177(spec 0123):item type 项目级运行时定义——镜像 ItemGroupTypeRepository 用法。 */
interface ItemTypeRepository : CrudRepository<ItemType, Long> {
    fun findByProjectObjectIdOrderByCreatedAt(projectObjectId: UUID): List<ItemType>

    fun findByProjectObjectIdAndTypeKey(
        projectObjectId: UUID,
        typeKey: String,
    ): ItemType?

    fun existsByProjectObjectIdAndTypeKey(
        projectObjectId: UUID,
        typeKey: String,
    ): Boolean
}

interface ProjectRepoRepository : CrudRepository<ProjectRepo, Long> {
    fun findByProjectObjectId(projectObjectId: UUID): List<ProjectRepo>

    fun findByProjectObjectIdAndRepo(
        projectObjectId: UUID,
        repo: String,
    ): ProjectRepo?

    fun findByObjectId(objectId: UUID): ProjectRepo?

    fun existsByProjectObjectIdAndRepo(
        projectObjectId: UUID,
        repo: String,
    ): Boolean

    fun findByRepo(repo: String): List<ProjectRepo>
}

interface ItemGitRefRepository : CrudRepository<ItemGitRef, Long> {
    fun findByItemObjectId(itemObjectId: UUID): List<ItemGitRef>

    /** YPJ-607(spec 0367):定时重算批量预载。 */
    fun findByItemObjectIdIn(itemObjectIds: Collection<UUID>): List<ItemGitRef>

    /** spec 0254 v2(YPJ-271):定时重算候选——有分支 ref 的 item。 */
    @Query("select distinct item_object_id from item_git_ref where kind = 'branch'")
    fun findItemObjectIdsWithBranch(): List<UUID>

    fun findByRepoAndKindAndRef(
        repo: String,
        kind: String,
        ref: String,
    ): List<ItemGitRef>

    /** spec 0425(YPJ-663):branch 幂等命中判定——同票同 ref 已挂即放行。 */
    fun findByItemObjectIdAndRepoAndKindAndRef(
        itemObjectId: UUID,
        repo: String,
        kind: String,
        ref: String,
    ): ItemGitRef?

    /** YPJ-39:补挂行继承锚点行的入册时刻(@CreatedDate 审计会覆盖实体显式值,落库后校正)。 */
    @Modifying
    @Query("update item_git_ref set created_at = :createdAt where id = :id")
    fun updateCreatedAt(
        id: Long,
        createdAt: java.time.Instant,
    ): Int
}

/** YPJ-184(spec 0125):快照行整 ref 消费;upsert 判存按 (item, repo, ref)。 */
interface ItemCommitSnapshotRepository : CrudRepository<ItemCommitSnapshot, Long> {
    fun findByItemObjectId(itemObjectId: UUID): List<ItemCommitSnapshot>

    fun findByItemObjectIdAndRepoAndRef(
        itemObjectId: UUID,
        repo: String,
        ref: String,
    ): ItemCommitSnapshot?
}

/** YPJ-270(spec 0253):活动事件出口;幂等键判存 + 事件流读取。 */
interface WorkActivityEventRepository : CrudRepository<WorkActivityEvent, Long> {
    fun findByDedupeKey(dedupeKey: String): WorkActivityEvent?

    fun findByItemObjectIdOrderByOccurredAt(itemObjectId: UUID): List<WorkActivityEvent>

    /** YPJ-607(spec 0367):定时重算批量预载。 */
    fun findByItemObjectIdIn(itemObjectIds: Collection<UUID>): List<WorkActivityEvent>
}

/** YPJ-50:附件元数据;objectKey 唯一,行随 item 硬删级联。 */
interface AttachmentRepository : CrudRepository<Attachment, Long> {
    fun findByItemObjectId(itemObjectId: UUID): List<Attachment>

    fun findByObjectId(objectId: UUID): Attachment?

    /** YPJ-500(spec 0301):评论渲染缩略图取附件。 */
    fun findByCommentObjectId(commentObjectId: UUID): List<Attachment>

    fun findByObjectIdAndItemObjectId(
        objectId: UUID,
        itemObjectId: UUID,
    ): Attachment?
}

interface ProjectWorkflowRuleRepository : CrudRepository<ProjectWorkflowRule, Long> {
    fun findByProjectObjectId(projectObjectId: UUID): List<ProjectWorkflowRule>

    fun findByProjectObjectIdAndEventType(
        projectObjectId: UUID,
        eventType: String,
    ): ProjectWorkflowRule?

    fun deleteByProjectObjectId(projectObjectId: UUID)
}

interface NotificationRepository : CrudRepository<Notification, Long> {
    fun findByRecipientMemberObjectId(recipientMemberObjectId: UUID): List<Notification>

    /** YPJ-576(spec 0341)排序语义「未读在前 → createdAt 降序 → id 降序」不变;YPJ-592(spec 0354)改写为未读/已读两段 UNION ALL(各走索引取前 50,已够外层 LIMIT),
     *  未读段命中 V111 部分索引、已读段命中 V108 idx_notification_recipient_created,消除 (read_at IS NULL) 表达式排序。 */
    @Query(
        """SELECT * FROM (
            (SELECT * FROM notification
              WHERE recipient_member_object_id = :recipientMemberObjectId AND read_at IS NULL
              ORDER BY created_at DESC, id DESC LIMIT 50)
            UNION ALL
            (SELECT * FROM notification
              WHERE recipient_member_object_id = :recipientMemberObjectId AND read_at IS NOT NULL
              ORDER BY created_at DESC, id DESC LIMIT 50)
          ) n
          ORDER BY (read_at IS NULL) DESC, created_at DESC, id DESC
          LIMIT 50""",
    )
    fun findLatestForRecipient(recipientMemberObjectId: UUID): List<Notification>

    /** YPJ-666(spec 0429):增量事件流;>= 含边界(续拉取最后 createdAt 不丢同分截断行,调用方按 notificationId 去重)。 */
    @Query(
        """SELECT * FROM notification
           WHERE recipient_member_object_id = :recipientMemberObjectId
             AND created_at >= :since
           ORDER BY created_at ASC, id ASC
           LIMIT :limit""",
    )
    fun findByRecipientSince(
        recipientMemberObjectId: UUID,
        since: Instant,
        limit: Int,
    ): List<Notification>

    fun findByObjectId(objectId: UUID): Notification?

    fun countByRecipientMemberObjectIdAndReadAtIsNull(recipientMemberObjectId: UUID): Long

    fun countByActorMemberObjectId(actorMemberObjectId: UUID?): Long

    /** YPJ-590(spec 0353 §4-5):全部已读一次批量 UPDATE(N 条 save → 1 条 update)。 */
    @Modifying
    @Query("update notification set read_at = :now where recipient_member_object_id = :me and read_at is null")
    fun markAllRead(
        me: UUID,
        now: Instant,
    ): Int
}

interface TimeEntryRepository : CrudRepository<TimeEntry, Long> {

    fun findByItemObjectIdOrderByStartedAtDesc(itemObjectId: UUID): List<TimeEntry>

    /** spec 0254 v2(YPJ-271):重算只删 auto 行(手工/冻结行永不触碰);冻结/墓碑语义归 272。 */
    @Modifying
    @Query("delete from time_entry where item_object_id = :itemObjectId and source = 'auto'")
    fun deleteAutoByItemObjectId(itemObjectId: UUID): Int

    fun findByItemObjectIdAndEndedAtIsNull(itemObjectId: UUID): List<TimeEntry>

    fun findByMemberObjectIdAndEndedAtIsNull(memberObjectId: UUID): List<TimeEntry>

    fun findByItemObjectIdIn(itemObjectIds: Collection<UUID>): List<TimeEntry>

    /** YPJ-592(spec 0354):report from/to 区间下推,语义逐字等价原内存过滤(闭区间,锚 started_at,区间可选)。 */
    @Query(
        """SELECT * FROM time_entry t
        WHERE t.item_object_id IN (:itemObjectIds)
          AND (CAST(:from AS timestamptz) IS NULL OR t.started_at >= :from)
          AND (CAST(:to AS timestamptz) IS NULL OR t.started_at <= :to)""",
    )
    fun findByItemObjectIdInAndStartedAtRange(
        itemObjectIds: Collection<UUID>,
        from: Instant?,
        to: Instant?,
    ): List<TimeEntry>

    /** YPJ-575(spec 0339 D2):分钟合计下推——口径同 TimeEntryService.minutesOf(minutes 优先,否则起止折算截断取整,进行中折算到服务端同一 now)。 */
    @Query(
        """SELECT t.item_object_id AS item_object_id,
               SUM(COALESCE(t.minutes, FLOOR(EXTRACT(EPOCH FROM (COALESCE(t.ended_at, :now) - t.started_at)) / 60)::bigint)) AS minutes
        FROM time_entry t
        WHERE t.item_object_id IN (:itemObjectIds)
        GROUP BY t.item_object_id""",
    )
    fun sumMinutesByItemIn(itemObjectIds: Collection<UUID>, now: Instant): List<TimeMinutesByItem>

    fun findByObjectId(objectId: UUID): TimeEntry?

    fun countByMemberObjectId(memberObjectId: UUID): Long
}

interface ChecklistItemRepository : CrudRepository<ChecklistItem, Long> {
    fun findByItemObjectIdOrderByPositionAscIdAsc(itemObjectId: UUID): List<ChecklistItem>

    fun findByObjectId(objectId: UUID): ChecklistItem?

    fun deleteByObjectId(objectId: UUID)

    /** YPJ-222(spec 0147):项目内各 item 清单完成计数,供甘特进度遮罩;无清单的 item 不在结果里。 */
    @Query(
        """SELECT ci.item_object_id AS item_id, COUNT(*) AS total,
            SUM(CASE WHEN ci.done THEN 1 ELSE 0 END) AS done
            FROM checklist_item ci
            JOIN item i ON i.object_id = ci.item_object_id
            WHERE i.project_object_id = :projectId AND i.deleted_at IS NULL
            GROUP BY ci.item_object_id""",
    )
    fun countByProject(projectId: UUID): List<ChecklistCount>
}

/** ChecklistItemRepository.countByProject 出参投影(别名 snake_case 经命名策略映到驼峰,同 Metrics*Row)。 */
data class ChecklistCount(
    val itemId: UUID,
    val total: Long,
    val done: Long,
)

interface ItemDependencyRepository : CrudRepository<ItemDependency, Long> {
    fun findByItemObjectId(itemObjectId: UUID): List<ItemDependency>

    fun findByItemObjectIdIn(itemObjectIds: Collection<UUID>): List<ItemDependency>

    fun findByDependsOnItemObjectId(dependsOnItemObjectId: UUID): List<ItemDependency>

    // YPJ-212(spec 0416):联动重排 BFS 逐层取后继边
    fun findByDependsOnItemObjectIdIn(dependsOnItemObjectIds: Collection<UUID>): List<ItemDependency>

    fun findByObjectId(objectId: UUID): ItemDependency?

    fun existsByItemObjectIdAndDependsOnItemObjectId(
        itemObjectId: UUID,
        dependsOnItemObjectId: UUID,
    ): Boolean

    fun deleteByObjectId(objectId: UUID)
}

interface ItemRelationRepository : CrudRepository<ItemRelation, Long> {
    fun findByItemObjectId(itemObjectId: UUID): List<ItemRelation>

    fun findByRelatedItemObjectId(relatedItemObjectId: UUID): List<ItemRelation>

    fun findByObjectId(objectId: UUID): ItemRelation?
}

interface FavoriteRepository : CrudRepository<Favorite, Long> {
    fun findByMemberObjectIdOrderByCreatedAtAsc(memberObjectId: UUID): List<Favorite>

    fun findByMemberObjectIdAndProjectObjectId(
        memberObjectId: UUID,
        projectObjectId: UUID,
    ): Favorite?

    fun existsByMemberObjectIdAndProjectObjectId(
        memberObjectId: UUID,
        projectObjectId: UUID,
    ): Boolean

    fun deleteByMemberObjectIdAndProjectObjectId(
        memberObjectId: UUID,
        projectObjectId: UUID,
    )
}

interface ItemAttributeRepository : CrudRepository<ItemAttribute, Long> {
    fun findByItemObjectId(itemObjectId: UUID): List<ItemAttribute>

    fun findByItemObjectIdIn(itemObjectIds: Collection<UUID>): List<ItemAttribute>

    fun deleteByItemObjectId(itemObjectId: UUID)
}

interface ItemLabelRepository : CrudRepository<ItemLabel, Long> {
    fun findByItemObjectIdIn(itemObjectIds: Collection<UUID>): List<ItemLabel>

    fun deleteByItemObjectId(itemObjectId: UUID)

    /** YPJ-322(spec 0269):按词表项聚合标签使用计数(d=未使用标记;b=项目级在用排序);b 走按项目过滤版。 */
    @Query(
        """SELECT l.attribute_definition_object_id AS attribute_id, COUNT(*) AS cnt
            FROM item_label l
            GROUP BY l.attribute_definition_object_id""",
    )
    fun countAllByDefinition(): List<LabelUsageCount>

    @Query(
        """SELECT l.attribute_definition_object_id AS attribute_id, COUNT(*) AS cnt
            FROM item_label l
            JOIN item i ON i.object_id = l.item_object_id
            WHERE i.project_object_id = :projectId AND i.deleted_at IS NULL
            GROUP BY l.attribute_definition_object_id""",
    )
    fun countByProject(projectId: UUID): List<LabelUsageCount>
}

/** YPJ-575(spec 0339):time_entry 分钟合计投影(别名 snake_case 经命名策略映到驼峰,同 LabelUsageCount)。 */
data class TimeMinutesByItem(
    val itemObjectId: UUID,
    val minutes: Long?,
)

/** YPJ-575(spec 0339):startedAt 窗口轮次投影。 */
data class ItemStartedAtByItem(
    val itemObjectId: UUID,
    val startedAt: Instant?,
)

/** YPJ-575(spec 0339):completedAt 末条 FINAL 投影。 */
data class ItemCompletedAtByItem(
    val itemObjectId: UUID,
    val completedAt: Instant?,
)

/** ItemLabelRepository 使用计数投影(别名 snake_case 经命名策略映到驼峰,同 ChecklistCount)。 */
data class LabelUsageCount(
    val attributeId: UUID,
    val cnt: Long,
)

interface RequirementRepository : CrudRepository<Requirement, Long> {
    fun findByItemObjectId(itemObjectId: UUID): List<Requirement>

    fun findByItemObjectIdIn(itemObjectIds: Collection<UUID>): List<Requirement>

    fun deleteByItemObjectId(itemObjectId: UUID)
}

interface ItemGroupRepository : CrudRepository<ItemGroup, Long> {
    fun findAllByObjectIdIn(objectIds: Collection<UUID>): List<ItemGroup>

    fun findByProjectObjectIdOrderByCreatedAt(projectObjectId: UUID): List<ItemGroup>

    /** spec 0111:某父组下的子组(固定两层树)。 */
    fun findAllByProjectObjectIdAndParentObjectId(
        projectObjectId: UUID,
        parentObjectId: UUID,
    ): List<ItemGroup>

    fun findByProjectObjectIdAndObjectId(
        projectObjectId: UUID,
        objectId: UUID,
    ): ItemGroup?
}

interface GroupStatusRepository : CrudRepository<GroupStatus, Long> {
    fun findByGroupTypeIdOrderByPosition(groupTypeId: Long): List<GroupStatus>

    /** YPJ-607(spec 0367):listGroups 多类型 completed 派生一次批量取回,内存按 groupTypeId 分组。 */
    fun findByGroupTypeIdIn(groupTypeIds: Collection<Long>): List<GroupStatus>

    fun findByGroupTypeIdAndName(groupTypeId: Long, name: String): GroupStatus?

    fun findByGroupTypeIdAndObjectId(groupTypeId: Long, objectId: UUID): GroupStatus?

    fun deleteByGroupTypeId(groupTypeId: Long)
}

interface ItemGroupTypeRepository : CrudRepository<ItemGroupType, Long> {
    fun findByProjectObjectIdOrderByCreatedAt(projectObjectId: UUID): List<ItemGroupType>

    fun findByProjectObjectIdAndTypeKey(
        projectObjectId: UUID,
        typeKey: String,
    ): ItemGroupType?

    fun existsByProjectObjectIdAndTypeKey(
        projectObjectId: UUID,
        typeKey: String,
    ): Boolean

    fun findByProjectObjectIdAndLevel(projectObjectId: UUID, level: Int): ItemGroupType?
}

interface ItemGroupMemberRepository : CrudRepository<ItemGroupMember, Long> {
    fun findByGroupObjectId(groupObjectId: UUID): List<ItemGroupMember>

    fun findByGroupObjectIdIn(groupObjectIds: Collection<UUID>): List<ItemGroupMember>

    fun existsByGroupObjectId(groupObjectId: UUID): Boolean

    fun findByItemObjectIdIn(itemObjectIds: Collection<UUID>): List<ItemGroupMember>
}

/** YPJ-210(spec 0412):甘特基线快照;进入 ACTIVE 时按组先删后插重定格。 */
interface ItemGroupBaselineRepository : CrudRepository<ItemGroupBaseline, Long> {
    fun findAllByItemObjectIdIn(itemObjectIds: Collection<UUID>): List<ItemGroupBaseline>

    @Modifying
    @Query("DELETE FROM item_group_baseline WHERE group_object_id = :groupObjectId")
    fun deleteByGroupObjectId(groupObjectId: UUID): Int
}

/** V32 YPJ-54:成员加/离留痕(episode 式);recordAdd/recordRemove 供服务写入点在既有事务内调用。 */
interface ItemGroupMemberHistoryRepository : CrudRepository<ItemGroupMemberHistory, Long> {
    fun findByGroupObjectId(groupObjectId: UUID): List<ItemGroupMemberHistory>

    /** spec 0261(YPJ-403)B2:恢复时按 item 取回组籍史(认最近一次 leave=deleted 的组)。 */
    fun findByItemObjectIdIn(itemObjectIds: Collection<UUID>): List<ItemGroupMemberHistory>

    fun findFirstByGroupObjectIdAndItemObjectIdAndRemovedAtIsNull(
        groupObjectId: UUID,
        itemObjectId: UUID,
    ): ItemGroupMemberHistory?

    /** spec 0201(YPJ-329):join 行可携来源组、addedReason;YPJ-387:actor。缺省空=不标注(直写点零改动)。 */
    fun recordAdd(
        groupObjectId: UUID,
        itemObjectId: UUID,
        at: Instant,
        fromGroupObjectId: UUID? = null,
        addedReason: String? = null,
        actorMemberObjectId: UUID? = null,
    ): ItemGroupMemberHistory = save(
        ItemGroupMemberHistory(
            groupObjectId = groupObjectId,
            itemObjectId = itemObjectId,
            addedAt = at,
            fromGroupObjectId = fromGroupObjectId,
            addedReason = addedReason,
            actorMemberObjectId = actorMemberObjectId,
        ),
    )

    /** 无在册行即 no-op(存量态/幂等防护);removed 不可回填,见 spec 0041。spec 0201:leave 行携去向组(null=回 Backlog)与 removedReason(不动 addedReason);YPJ-387:actor。 */
    fun recordRemove(
        groupObjectId: UUID,
        itemObjectId: UUID,
        at: Instant,
        toGroupObjectId: UUID? = null,
        removedReason: String? = null,
        actorMemberObjectId: UUID? = null,
    ) {
        findFirstByGroupObjectIdAndItemObjectIdAndRemovedAtIsNull(groupObjectId, itemObjectId)?.let {
            save(
                it.copy(
                    removedAt = at,
                    toGroupObjectId = toGroupObjectId,
                    removedReason = removedReason,
                    actorMemberObjectId = actorMemberObjectId,
                ),
            )
        }
    }
}

/** YPJ-387(spec 0270):组级事件(改名/起止/搬父/收尾聚合)。 */
interface GroupActivityRepository : CrudRepository<GroupActivity, Long> {
    fun findByGroupObjectIdOrderByCreatedAtAsc(groupObjectId: UUID): List<GroupActivity>
}

/** YPJ-171(spec 0116 §3.2):gate 挂接存取;全量替换删除走 @Modifying(ADR-0004 唯一授权扩展点)。 */
interface MilestoneItemRepository : CrudRepository<MilestoneItem, Long> {
    fun findByItemObjectId(itemObjectId: UUID): List<MilestoneItem>

    fun findByMilestoneObjectId(milestoneObjectId: UUID): List<MilestoneItem>

    fun findByMilestoneObjectIdIn(milestoneObjectIds: Collection<UUID>): List<MilestoneItem>

    @Modifying
    @Query("DELETE FROM milestone_item WHERE milestone_object_id = :milestoneObjectId")
    fun deleteByMilestoneObjectId(milestoneObjectId: UUID): Int
}

interface MilestoneRepository : CrudRepository<Milestone, Long> {
    fun findByObjectId(objectId: UUID): Milestone?

    fun findByProjectObjectIdOrderByCreatedAt(projectObjectId: UUID): List<Milestone>

    fun findByProjectObjectIdAndObjectId(
        projectObjectId: UUID,
        objectId: UUID,
    ): Milestone?

    fun findByProjectObjectIdAndStatus(
        projectObjectId: UUID,
        status: String,
    ): List<Milestone>
}

/** V63 Release(spec 0132):交付集合 CRUD。 */
interface ReleaseRepository : CrudRepository<Release, Long> {
    fun findByObjectId(objectId: UUID): Release?

    fun findAllByObjectIdIn(objectIds: Collection<UUID>): List<Release>

    fun findByProjectObjectIdOrderByCreatedAt(projectObjectId: UUID): List<Release>

    fun findByProjectObjectIdAndObjectId(
        projectObjectId: UUID,
        objectId: UUID,
    ): Release?
}

/** YPJ-200(spec 0133):item ↔ release 挂接。 */
interface ReleaseItemRepository : CrudRepository<ReleaseItem, Long> {
    fun findByItemObjectId(itemObjectId: UUID): List<ReleaseItem>

    fun findByReleaseObjectId(releaseObjectId: UUID): List<ReleaseItem>

    fun findByReleaseObjectIdIn(releaseObjectIds: Collection<UUID>): List<ReleaseItem>

    fun findByItemObjectIdIn(itemObjectIds: Collection<UUID>): List<ReleaseItem>

    fun deleteByReleaseObjectId(releaseObjectId: UUID): Int
}

/** YPJ-202(spec 0135):US-R6 留痕查询——release 侧倒序。 */
interface ReleaseItemHistoryRepository : CrudRepository<ReleaseItemHistory, Long> {
    fun findByReleaseObjectIdOrderByCreatedAtDesc(releaseObjectId: UUID): List<ReleaseItemHistory>
}

// ---------- YPJ-45 Flow Metrics 只读聚合(spec 0037/0038)----------
// Spring Data JDBC @Query 自定义查询(ADR-0004 唯一授权的持久层扩展点);
// 列别名 snake_case(经命名策略映射到 DTO 驼峰属性,实测引号驼峰脱靶);出参一律公共 id(UUID)。

interface MetricsRepository : Repository<Status, Long> {
    @Query(
        """SELECT s.object_id AS status_object_id, s.name,
            s.status_type, s.position
            FROM status s JOIN project p ON p.object_id = s.project_object_id
            WHERE p.key = :key ORDER BY s.position""",
    )
    fun statuses(key: String): List<MetricsStatusRow>

    @Query(
        """SELECT i.object_id AS item_object_id, i.number,
            i.title, i.type, i.status_object_id,
            i.assignee_object_id, i.created_at
            FROM item i JOIN project p ON p.object_id = i.project_object_id
            WHERE p.key = :key AND i.deleted_at IS NULL""",
    )
    fun items(key: String): List<MetricsItemRow>

    @Query(
        """SELECT h.item_object_id, h.from_status_object_id,
            h.to_status_object_id, h.created_at
            FROM item_status_history h
            JOIN item i ON i.object_id = h.item_object_id JOIN project p ON p.object_id = i.project_object_id
            WHERE p.key = :key ORDER BY h.item_object_id, h.created_at""",
    )
    fun history(key: String): List<MetricsHistoryRow>

    @Query(
        """SELECT DISTINCT m.object_id AS member_object_id, m.display_name
            FROM member m
            JOIN item i ON i.assignee_object_id = m.object_id
            JOIN project p ON p.object_id = i.project_object_id
            WHERE p.key = :key AND i.deleted_at IS NULL""",
    )
    fun assignees(key: String): List<MetricsMemberRow>

    @Query(
        """SELECT g.object_id AS group_object_id, g.type, g.name,
            g.status, g.start_date, g.end_date, g.created_at
            FROM item_group g JOIN project p ON p.object_id = g.project_object_id
            WHERE p.key = :key AND (:type IS NULL OR g.type = :type)
            ORDER BY g.start_date NULLS LAST, g.id""",
    )
    fun groups(
        key: String,
        type: String?,
    ): List<MetricsGroupRow>

    /** YPJ-591(spec 0354):单 sprint 端点(spec 0041/0261)不再拉全项目组再 find——按 (key, group) 直取一行。 */
    @Query(
        """SELECT g.object_id AS group_object_id, g.type, g.name,
            g.status, g.start_date, g.end_date, g.created_at
            FROM item_group g JOIN project p ON p.object_id = g.project_object_id
            WHERE p.key = :key AND g.object_id = :groupObjectId""",
    )
    fun group(
        key: String,
        groupObjectId: UUID,
    ): MetricsGroupRow?

    /** level-1 类型 key(spec 0100 切片B 唯一口径);无则空表。 */
    @Query(
        """SELECT t.type_key FROM item_group_type t JOIN project p ON p.object_id = t.project_object_id
            WHERE p.key = :key AND t.level = 1""",
    )
    fun level1TypeKey(key: String): List<String>

    @Query(
        """SELECT gm.group_object_id, gm.item_object_id, gm.created_at
            FROM item_group_member gm
            JOIN item_group g ON g.object_id = gm.group_object_id JOIN project p ON p.object_id = g.project_object_id
            WHERE p.key = :key""",
    )
    fun groupMembers(key: String): List<MetricsGroupMemberRow>
}

data class MetricsStatusRow(
    val statusObjectId: UUID,
    val name: String,
    val statusType: String,
    val position: Int,
)

data class MetricsItemRow(
    val itemObjectId: UUID,
    val number: Int,
    val title: String,
    val type: String,
    val statusObjectId: UUID,
    val assigneeObjectId: UUID?,
    val createdAt: Instant,
)

data class MetricsHistoryRow(
    val itemObjectId: UUID,
    val fromStatusObjectId: UUID?,
    val toStatusObjectId: UUID,
    val createdAt: Instant,
)

data class MetricsMemberRow(
    val memberObjectId: UUID,
    val displayName: String,
)

data class MetricsGroupRow(
    val groupObjectId: UUID,
    val type: String,
    val name: String,
    val status: String,
    val startDate: LocalDate?,
    val endDate: LocalDate?,
    val createdAt: Instant,
)

data class MetricsGroupMemberRow(
    val groupObjectId: UUID,
    val itemObjectId: UUID,
    val createdAt: Instant,
)

interface ProjectViewRepository : CrudRepository<ProjectView, Long> {
    fun findByProjectObjectIdAndCreatorObjectIdOrderByCreatedAt(
        projectObjectId: UUID,
        creatorObjectId: UUID,
    ): List<ProjectView>

    fun findByObjectIdAndCreatorObjectId(
        objectId: UUID,
        creatorObjectId: UUID,
    ): ProjectView?

    fun existsByProjectObjectIdAndCreatorObjectIdAndName(
        projectObjectId: UUID,
        creatorObjectId: UUID,
        name: String,
    ): Boolean

    fun countByCreatorObjectId(creatorObjectId: UUID): Long
}

// ---------- YPJ-64 持久层收敛(spec 0049):JDBC client 清退,@Query 唯一扩展点 ----------

data class SearchHitRow(
    val itemId: UUID,
    val projectObjectId: UUID,
    val projectKey: String,
    val number: String,
    val title: String,
    val status: String?,
)

interface SearchRepository : Repository<Item, Long> {
    @Query(
        """SELECT i.object_id AS item_id, i.project_object_id AS project_object_id, p.key AS project_key,
            p.key || '-' || i.number AS number, i.title, s.name AS status
            FROM item i JOIN project p ON i.project_object_id = p.object_id
            LEFT JOIN status s ON i.status_object_id = s.object_id
            WHERE (i.title ILIKE :q ESCAPE '\' OR i.description ILIKE :q ESCAPE '\' OR (p.key || '-' || i.number::text) ILIKE :q ESCAPE '\'
                OR EXISTS (SELECT 1 FROM item_attribute ia WHERE ia.item_object_id = i.object_id AND ia.value ILIKE :q ESCAPE '\'))
            AND i.deleted_at IS NULL
            ORDER BY p.key, i.number
            LIMIT 50""",
    )
    fun search(q: String): List<SearchHitRow>

    /** YPJ-576(spec 0341 §3.1):可见项目条件下推——LIMIT 50 在过滤之后生效(旧实现先全局 50 再内存过滤,可见项目少时返回不足)。 */
    @Query(
        """SELECT i.object_id AS item_id, i.project_object_id AS project_object_id, p.key AS project_key,
            p.key || '-' || i.number AS number, i.title, s.name AS status
            FROM item i JOIN project p ON i.project_object_id = p.object_id
            LEFT JOIN status s ON i.status_object_id = s.object_id
            WHERE (i.title ILIKE :q ESCAPE '\' OR i.description ILIKE :q ESCAPE '\' OR (p.key || '-' || i.number::text) ILIKE :q ESCAPE '\'
                OR EXISTS (SELECT 1 FROM item_attribute ia WHERE ia.item_object_id = i.object_id AND ia.value ILIKE :q ESCAPE '\'))
            AND i.deleted_at IS NULL
            AND i.project_object_id in (:visible)
            ORDER BY p.key, i.number
            LIMIT 50""",
    )
    fun searchVisible(q: String, visible: Collection<UUID>): List<SearchHitRow>

    /** spec 0395(YPJ-620):按「KEY-编号」批量精确解析引用键;admin(visible=null)走全量版。 */
    @Query(
        """SELECT i.object_id AS item_id, i.project_object_id AS project_object_id, p.key AS project_key,
            p.key || '-' || i.number AS number, i.title, s.name AS status
            FROM item i JOIN project p ON i.project_object_id = p.object_id
            LEFT JOIN status s ON i.status_object_id = s.object_id
            WHERE (p.key || '-' || i.number::text) IN (:keys)
            AND i.deleted_at IS NULL
            ORDER BY p.key, i.number""",
    )
    fun resolveRefs(keys: Collection<String>): List<SearchHitRow>

    /** 同 resolveRefs,限定可见项目(spec 0395 §3.3)。 */
    @Query(
        """SELECT i.object_id AS item_id, i.project_object_id AS project_object_id, p.key AS project_key,
            p.key || '-' || i.number AS number, i.title, s.name AS status
            FROM item i JOIN project p ON i.project_object_id = p.object_id
            LEFT JOIN status s ON i.status_object_id = s.object_id
            WHERE (p.key || '-' || i.number::text) IN (:keys)
            AND i.deleted_at IS NULL
            AND i.project_object_id in (:visible)
            ORDER BY p.key, i.number""",
    )
    fun resolveRefsVisible(keys: Collection<String>, visible: Collection<UUID>): List<SearchHitRow>
}

data class DeletionPreviewRow(
    val itemCount: Long,
    val groupCount: Long,
    val milestoneCount: Long,
    val viewCount: Long,
    val statusCount: Long,
    val memberCount: Long,
)

interface ProjectDeletionRepository : Repository<Project, Long> {
    @Query(
        """SELECT (SELECT count(*) FROM item WHERE project_object_id = :pid)           AS item_count,
            (SELECT count(*) FROM item_group WHERE project_object_id = :pid)     AS group_count,
            (SELECT count(*) FROM milestone WHERE project_object_id = :pid)      AS milestone_count,
            (SELECT count(*) FROM project_view WHERE project_object_id = :pid)   AS view_count,
            (SELECT count(*) FROM status WHERE project_object_id = :pid)         AS status_count,
            (SELECT count(*) FROM project_member WHERE project_object_id = :pid) AS member_count""",
    )
    fun deletionPreview(pid: UUID): DeletionPreviewRow

    @Modifying
    @Query("DELETE FROM requirement WHERE item_object_id IN (SELECT object_id FROM item WHERE project_object_id = :pid)")
    fun purgeRequirements(pid: UUID): Int

    @Modifying
    @Query(
        "DELETE FROM item_group_member WHERE item_object_id IN (SELECT object_id FROM item WHERE project_object_id = :pid) " +
            "OR group_object_id IN (SELECT object_id FROM item_group WHERE project_object_id = :pid)",
    )
    fun purgeItemGroupMembers(pid: UUID): Int

    @Modifying
    @Query("DELETE FROM item WHERE project_object_id = :pid")
    fun purgeItems(pid: UUID): Int

    @Modifying
    @Query("DELETE FROM item_group WHERE project_object_id = :pid")
    fun purgeItemGroups(pid: UUID): Int

    @Modifying
    @Query("DELETE FROM item_group_type WHERE project_object_id = :pid")
    fun purgeItemGroupTypes(pid: UUID): Int

    /** YPJ-177(spec 0123):item_type 随项目清(FK 到 project,不清会挡 deleteProject)。 */
    @Modifying
    @Query("DELETE FROM item_type WHERE project_object_id = :pid")
    fun purgeItemTypes(pid: UUID): Int

    @Modifying
    @Query("DELETE FROM milestone WHERE project_object_id = :pid")
    fun purgeMilestones(pid: UUID): Int

    /** YPJ-461:release_item 是无 FK 弱引用叉表(V64),release 删了不先清会留孤儿挂接;history 按 V65 审计约定永不删。 */
    @Modifying
    @Query("DELETE FROM release_item WHERE release_object_id IN (SELECT object_id FROM release WHERE project_object_id = :pid)")
    fun purgeReleaseItems(pid: UUID): Int

    /** YPJ-461:release 的 fk_release_project(V63)是删项目 409 的根因;已发布 release 一并清(项目物理删 = admin 清场)。 */
    @Modifying
    @Query("DELETE FROM release WHERE project_object_id = :pid")
    fun purgeReleases(pid: UUID): Int

    @Modifying
    @Query("DELETE FROM status WHERE project_object_id = :pid")
    fun purgeStatuses(pid: UUID): Int

    @Modifying
    @Query("DELETE FROM project_view WHERE project_object_id = :pid")
    fun purgeProjectViews(pid: UUID): Int

    @Modifying
    @Query("UPDATE member SET last_project_key = NULL WHERE last_project_key = :key")
    fun clearLastProjectKey(key: String): Int

    @Modifying
    @Query("DELETE FROM project WHERE object_id = :pid")
    fun deleteProject(pid: UUID): Int
}

interface ItemTreeRepository : Repository<Item, Long> {
    /** 软删/恢复共用:at=null 即恢复(替换旧字符串插值,参数化)。 */
    @Modifying
    @Query(
        """WITH RECURSIVE subtree AS (
            SELECT id, object_id FROM item WHERE id = :rootId
            UNION ALL
            SELECT i.id, i.object_id FROM item i JOIN subtree s ON i.parent_object_id = s.object_id
        )
        UPDATE item SET deleted_at = :at WHERE id IN (SELECT id FROM subtree)""",
    )
    fun updateSubtreeDeletedAt(
        rootId: Long,
        at: java.time.Instant?,
    ): Int

    /** spec 0261(YPJ-403)B2:子树成员 object_id(软删清组籍/恢复回挂用)。 */
    @Query(
        """WITH RECURSIVE subtree AS (
            SELECT id, object_id FROM item WHERE id = :rootId
            UNION ALL
            SELECT i.id, i.object_id FROM item i JOIN subtree s ON i.parent_object_id = s.object_id
        )
        SELECT object_id FROM subtree""",
    )
    fun subtreeObjectIds(rootId: Long): List<UUID>

    /** YPJ-274(spec 0167 §4.3):回收站恢复后,子树内无理由的终态票补 done(存量软删除票迁移未回填)。 */
    @Modifying
    @Query(
        """WITH RECURSIVE subtree AS (
            SELECT id, object_id FROM item WHERE id = :rootId
            UNION ALL
            SELECT i.id, i.object_id FROM item i JOIN subtree s ON i.parent_object_id = s.object_id
        )
        UPDATE item SET close_reason = 'done'
         WHERE id IN (SELECT id FROM subtree) AND close_reason IS NULL
           AND status_object_id IN (SELECT object_id FROM status WHERE status_type = 'FINAL')""",
    )
    fun backfillCloseReasonInSubtree(rootId: Long): Int

    @Modifying
    @Query(
        """WITH RECURSIVE subtree AS (
            SELECT id, object_id FROM item WHERE id = :rootId
            UNION ALL
            SELECT i.id, i.object_id FROM item i JOIN subtree s ON i.parent_object_id = s.object_id
        )
        DELETE FROM requirement WHERE item_object_id IN (SELECT object_id FROM subtree)""",
    )
    fun purgeRequirementsInSubtree(rootId: Long): Int

    @Modifying
    @Query(
        """WITH RECURSIVE subtree AS (
            SELECT id, object_id FROM item WHERE id = :rootId
            UNION ALL
            SELECT i.id, i.object_id FROM item i JOIN subtree s ON i.parent_object_id = s.object_id
        )
        DELETE FROM item WHERE id IN (SELECT id FROM subtree)""",
    )
    fun purgeItemsInSubtree(rootId: Long): Int

    @Query("SELECT parent_object_id FROM item WHERE object_id = :objectId")
    fun findParentObjectId(objectId: UUID): UUID?
}

/** YPJ-238(spec 0166):看板视图级排序记忆(项目 × item);仅派生查询,无自定义 SQL。 */
interface BoardItemOrderRepository : CrudRepository<BoardItemOrder, Long> {
    fun findByProjectObjectId(projectObjectId: UUID): List<BoardItemOrder>

    fun findByProjectObjectIdAndItemObjectId(
        projectObjectId: UUID,
        itemObjectId: UUID,
    ): BoardItemOrder?

    fun findByItemObjectId(itemObjectId: UUID): BoardItemOrder?

    fun findByItemObjectIdIn(itemObjectIds: Collection<UUID>): List<BoardItemOrder>

    fun deleteByProjectObjectIdAndItemObjectIdIn(
        projectObjectId: UUID,
        itemObjectIds: Collection<UUID>,
    )
}

/** spec 0177(S1)§4.3:member 级黑名单;每成员至多一行(唯一约束)。 */
interface MemberBlacklistRepository : CrudRepository<MemberBlacklist, Long> {
    fun findByMemberId(memberId: Long): MemberBlacklist?

    fun deleteByMemberId(memberId: Long)
}

/** spec 0240:单点登录 jti 注册表;每 (member_id, client_type) 至多一行。 */
interface MemberTokenRepository : CrudRepository<MemberToken, Long> {
    fun findByMemberIdAndClientType(memberId: Long, clientType: String): MemberToken?

    /** YPJ-371(spec 0245):单条原子 UPSERT(ADR-0004 唯一授权扩展点)——替代读-改-写,并发登录竞窗消除:
     * 两请求都 200,仅后写 jti 有效。冲突路径不覆盖 object_id/created_at(行身份保持),updated_at 刷新为当前时刻;
     * RETURNING 全行供集成断言。 */
    @Query(
        """insert into member_token (object_id, member_id, client_type, jti, created_at, updated_at)
            values (:objectId, :memberId, :clientType, :jti, now(), now())
            on conflict (member_id, client_type) do update set jti = excluded.jti, updated_at = now()
            returning id, object_id, member_id, client_type, jti, created_at, updated_at""",
    )
    fun upsertCurrentJti(objectId: UUID, memberId: Long, clientType: String, jti: UUID): MemberToken?
}

/** spec 0177(S1)§3.1:统一角色叉表;S2 启用 project 级查询。 */
interface MemberRoleRepository : CrudRepository<MemberRole, Long> {
    fun findByMemberId(memberId: Long): List<MemberRole>

    /** YPJ-574(spec 0340 §3.4):hasProjectRole 定向 exists,替代拉全量角色行内存过滤。 */
    @Query(
        "select count(*) > 0 from member_role where member_id = :memberId and project_id = :projectId and role in (:roles)",
    )
    fun existsAnyRole(memberId: Long, projectId: Long, roles: List<String>): Boolean

    /** YPJ-597(spec 0364):workspace 级 admin 定向 exists,替代拉全量角色行内存过滤。 */
    @Query(
        "select count(*) > 0 from member_role where member_id = :memberId and role = :role and project_id is null",
    )
    fun existsWorkspaceAdmin(
        memberId: Long,
        role: String,
    ): Boolean

    /** S2(YPJ-293):workspace 级 admin 行(whoami/最后 admin 守卫);role 传 Role.ADMIN.value(YPJ-314 前为 MemberRole.ROLE_ADMIN 常量)。 */
    fun findByRoleAndProjectIdIsNull(role: String): List<MemberRole>

    fun findByMemberIdAndRoleAndProjectIdIsNull(
        memberId: Long,
        role: String,
    ): MemberRole?

    fun deleteByMemberIdAndRoleAndProjectIdIsNull(
        memberId: Long,
        role: String,
    )

    /** S3(YPJ-299):成员在某项目的全部角色行(池角色读/授收 upsert 用)。 */
    fun findByMemberIdAndProjectId(memberId: Long, projectId: Long): List<MemberRole>

    /** YPJ-590(spec 0353 §4-1):池列表一次批量取角色行,替掉「每成员一查」。 */
    fun findByMemberIdInAndProjectId(
        memberIds: Collection<Long>,
        projectId: Long,
    ): List<MemberRole>

    /** spec 0422 §5.4(YPJ-660):项目 lead 名单(待提名兜底提醒的收件人)。 */
    fun findByProjectIdAndRole(
        projectId: Long,
        role: String,
    ): List<MemberRole>
}

/** YPJ-292(spec 0248):邀请;token 只落 hash,markUsed 原子置位防并发双注册。 */
interface InviteRepository : CrudRepository<Invite, Long> {
    fun findByTokenHash(tokenHash: String): Invite?

    fun findByObjectId(objectId: UUID): Invite?

    fun findByProjectObjectIdAndUsedAtIsNull(projectObjectId: UUID): List<Invite>

    @Modifying
    @Query("update invite set used_at = :now, used_by = :usedBy where token_hash = :tokenHash and used_at is null")
    fun markUsed(
        tokenHash: String,
        now: java.time.Instant,
        usedBy: UUID,
    ): Int
}

interface WorkTimeDismissalRepository : CrudRepository<WorkTimeDismissal, Long> {
    fun findByItemObjectId(itemObjectId: UUID): List<WorkTimeDismissal>

    /** YPJ-607(spec 0367):定时重算批量预载。 */
    fun findByItemObjectIdIn(itemObjectIds: Collection<UUID>): List<WorkTimeDismissal>

    fun findByItemObjectIdAndSourceKey(
        itemObjectId: UUID,
        sourceKey: String,
    ): WorkTimeDismissal?
}

interface ContentTemplateRepository : CrudRepository<ContentTemplate, Long> {
    fun findByObjectId(objectId: UUID): ContentTemplate?

    fun findByAliasIgnoreCase(alias: String): ContentTemplate?

    fun existsByAliasIgnoreCaseAndObjectIdNot(
        alias: String,
        objectId: UUID,
    ): Boolean

    fun findAllByEnabledTrueOrderBySortOrderAscIdAsc(): List<ContentTemplate>

    fun findAllByOrderBySortOrderAscIdAsc(): List<ContentTemplate>
}
