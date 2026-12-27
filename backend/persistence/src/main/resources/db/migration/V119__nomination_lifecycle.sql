-- YPJ-660(spec 0422 §6.8 / 0428 §3/§4):提名过期与反向清理。
-- 1) nomination.reason 白名单扩终态/软删/被提名者失效/提名者离场(3 → 7);
-- 2) item_activity.reason 同步(作废留痕 reason 取同值);
-- 3) item_activity.kind 增 nomination_reminder(兜底提醒留痕兼去重);
-- 4) notification.kind 增 nomination_reminder。
-- 注意:三处 CHECK 均**全量重抄**(V117/V118 已有两次漏值的教训)。

alter table nomination drop constraint ck_nomination_reason;
alter table nomination add constraint ck_nomination_reason
    check (reason in ('claimed', 'reassigned', 'superseded',
                      'item_closed', 'item_deleted', 'nominee_disabled', 'nominator_removed'));

alter table item_activity drop constraint ck_item_activity_kind;
alter table item_activity add constraint ck_item_activity_kind
    check (kind in ('created', 'status_changed', 'title_changed', 'description_changed',
                    'assigned', 'unassigned', 'requirement_changed', 'github_status_changed',
                    'github_branch_created', 'dates_changed', 'attribute_changed', 'estimate_changed',
                    'close_reason_changed', 'label_changed', 'membership_changed',
                    'parent_promoted', 'children_promoted', 'parent_changed',
                    'parent_attached', 'parent_detached',
                    'deleted', 'restored', 'type_changed', 'priority_changed',
                    'checklist_added', 'checklist_removed',
                    'dependency_added', 'dependency_removed',
                    'milestone_changed', 'release_changed',
                    'relation_added', 'relation_removed',
                    'time_logged', 'time_started', 'time_stopped',
                    'time_edited', 'time_deleted', 'reported',
                    'claimed', 'reassigned',
                    'ci_failed', 'auto_rescheduled',
                    'participant_added', 'participant_removed',
                    'nominated', 'nomination_accepted', 'nomination_declined',
                    'nomination_cancelled', 'nomination_expired',
                    'nomination_reminder'));

alter table item_activity drop constraint ck_item_activity_reason;
alter table item_activity add constraint ck_item_activity_reason
    check (reason in ('promote_auto', 'promote_restore', 'detach_manual', 'attach_manual',
                      'claimed', 'reassigned', 'superseded',
                      'item_closed', 'item_deleted', 'nominee_disabled', 'nominator_removed'));

alter table notification drop constraint ck_notification_kind;
alter table notification add constraint ck_notification_kind
    check (kind in ('status_changed', 'assigned', 'commented', 'parent_promoted', 'mentioned',
                    'auto_rescheduled', 'nomination', 'nomination_reminder'));