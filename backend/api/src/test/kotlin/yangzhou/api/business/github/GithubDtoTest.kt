package yangzhou.api.business.github

import jakarta.validation.Validation
import jakarta.validation.Validator
import java.util.UUID
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** YPJ-342(spec 0211):data class 三件套(缺省构造默认值 / 全量构造逐字段赋值)+ @field: 校验注解 Validator 断言。 */
class GithubDtoTest {
    private val sampleId: UUID = UUID.fromString("00000000-0000-0000-0000-000000000001")
    private val validator: Validator = Validation.buildDefaultValidatorFactory().validator

    @Test
    fun `全量构造 BranchDto 逐字段赋值`() {
        val x = GithubBranchService.BranchDto(
            repo = "s",
            branch = "s",
            url = "s",
        )
        assertEquals("s", x.repo)
        assertEquals("s", x.branch)
        assertEquals("s", x.url)
    }

    @Test
    fun `全量构造 CreateBranchRequest 逐字段赋值`() {
        val x = CreateBranchRequest(
            repoId = sampleId,
            baseBranch = "s",
            name = "s",
        )
        assertEquals(sampleId, x.repoId)
        assertEquals("s", x.baseBranch)
        assertEquals("s", x.name)
    }

    @Test
    fun `CreateBranchRequest 全量合法值通过校验`() {
        val x = CreateBranchRequest(
            repoId = sampleId,
            baseBranch = "s",
            name = "s",
        )
        assertTrue(validator.validate(x).isEmpty())
    }

    @Test
    fun `CreateBranchRequest 的 repoId 被 NotNull 拒`() {
        val x = CreateBranchRequest(
            repoId = null,
            baseBranch = "s",
            name = "s",
        )
        val violations = validator.validate(x)
        assertTrue(violations.any { it.propertyPath.toString() == "repoId" })
    }

    @Test
    fun `CreateBranchRequest 的 baseBranch 被 NotBlank 拒`() {
        val x = CreateBranchRequest(
            repoId = sampleId,
            baseBranch = " ",
            name = "s",
        )
        val violations = validator.validate(x)
        assertTrue(violations.any { it.propertyPath.toString() == "baseBranch" })
    }

    @Test
    fun `CreateBranchRequest 的 name 被 NotBlank 拒`() {
        val x = CreateBranchRequest(
            repoId = sampleId,
            baseBranch = "s",
            name = " ",
        )
        val violations = validator.validate(x)
        assertTrue(violations.any { it.propertyPath.toString() == "name" })
    }

    @Test
    fun `全量构造 AttachGitRefRequest 逐字段赋值`() {
        val x = AttachGitRefRequest(
            repo = "s",
            ref = "s",
        )
        assertEquals("s", x.repo)
        assertEquals("s", x.ref)
    }

    @Test
    fun `AttachGitRefRequest 全量合法值通过校验`() {
        val x = AttachGitRefRequest(
            repo = "s",
            ref = "s",
        )
        assertTrue(validator.validate(x).isEmpty())
    }

    @Test
    fun `AttachGitRefRequest 的 repo 被 NotBlank 拒`() {
        val x = AttachGitRefRequest(
            repo = " ",
            ref = "s",
        )
        val violations = validator.validate(x)
        assertTrue(violations.any { it.propertyPath.toString() == "repo" })
    }

    @Test
    fun `AttachGitRefRequest 的 ref 被 NotBlank 拒`() {
        val x = AttachGitRefRequest(
            repo = "s",
            ref = " ",
        )
        val violations = validator.validate(x)
        assertTrue(violations.any { it.propertyPath.toString() == "ref" })
    }

    @Test
    fun `全量构造 CommitDto 逐字段赋值`() {
        val x = GithubCommitService.CommitDto(
            sha = "s",
            message = "s",
            author = "s",
            date = "s",
            url = "s",
        )
        assertEquals("s", x.sha)
        assertEquals("s", x.message)
        assertEquals("s", x.author)
        assertEquals("s", x.date)
        assertEquals("s", x.url)
    }

    @Test
    fun `缺省构造 RefCommitsDto 取默认值`() {
        val x = GithubCommitService.RefCommitsDto(repo = "s", ref = "s", commits = emptyList())
        assertEquals("s", x.repo)
        assertEquals("s", x.ref)
        assertFalse(x.viaPr)
        assertNull(x.prNumber)
        assertEquals(emptyList(), x.commits)
    }

    @Test
    fun `全量构造 RefCommitsDto 逐字段赋值`() {
        val x = GithubCommitService.RefCommitsDto(
            repo = "s",
            ref = "s",
            viaPr = true,
            prNumber = 7,
            commits = emptyList(),
        )
        assertEquals("s", x.repo)
        assertEquals("s", x.ref)
        assertEquals(true, x.viaPr)
        assertEquals(7, x.prNumber)
        assertEquals(0, x.commits.size)
    }

    @Test
    fun `全量构造 TokenResponse 逐字段赋值`() {
        val x = GithubConfigService.TokenResponse(
            configured = true,
            tokenHint = "s",
        )
        assertEquals(true, x.configured)
        assertEquals("s", x.tokenHint)
    }

    @Test
    fun `全量构造 RepoDto 逐字段赋值`() {
        val x = GithubConfigService.RepoDto(
            repoId = sampleId,
            repo = "s",
        )
        assertEquals(sampleId, x.repoId)
        assertEquals("s", x.repo)
    }

    @Test
    fun `全量构造 RuleDto 逐字段赋值`() {
        val x = GithubConfigService.RuleDto(
            eventType = "s",
            statusId = sampleId,
            statusName = "s",
        )
        assertEquals("s", x.eventType)
        assertEquals(sampleId, x.statusId)
        assertEquals("s", x.statusName)
    }

    @Test
    fun `全量构造 SetTokenRequest 逐字段赋值`() {
        val x = SetTokenRequest(
            token = "s",
        )
        assertEquals("s", x.token)
    }

    @Test
    fun `SetTokenRequest 全量合法值通过校验`() {
        val x = SetTokenRequest(
            token = "s",
        )
        assertTrue(validator.validate(x).isEmpty())
    }

    @Test
    fun `SetTokenRequest 的 token 被 NotBlank 拒`() {
        val x = SetTokenRequest(
            token = " ",
        )
        val violations = validator.validate(x)
        assertTrue(violations.any { it.propertyPath.toString() == "token" })
    }

    @Test
    fun `全量构造 AddRepoRequest 逐字段赋值`() {
        val x = AddRepoRequest(
            repo = "s",
        )
        assertEquals("s", x.repo)
    }

    @Test
    fun `AddRepoRequest 全量合法值通过校验`() {
        val x = AddRepoRequest(
            repo = "s",
        )
        assertTrue(validator.validate(x).isEmpty())
    }

    @Test
    fun `AddRepoRequest 的 repo 被 NotBlank 拒`() {
        val x = AddRepoRequest(
            repo = " ",
        )
        val violations = validator.validate(x)
        assertTrue(violations.any { it.propertyPath.toString() == "repo" })
    }

    @Test
    fun `全量构造 RuleInput 逐字段赋值`() {
        val x = RuleInput(
            eventType = "s",
            statusId = sampleId,
        )
        assertEquals("s", x.eventType)
        assertEquals(sampleId, x.statusId)
    }

    @Test
    fun `全量构造 ReplaceRulesRequest 逐字段赋值`() {
        val x = ReplaceRulesRequest(
            rules = emptyList(),
        )
        assertEquals(0, x.rules.size)
    }

    @Test
    fun `缺省构造 RepoPr 取默认值`() {
        val x = RepoPr(number = 7, headRef = "s", state = "s")
        assertEquals(7, x.number)
        assertEquals("s", x.headRef)
        assertEquals("s", x.state)
        assertNull(x.url)
        assertNull(x.authorLogin)
    }

    @Test
    fun `全量构造 RepoPr 逐字段赋值`() {
        val x = RepoPr(
            number = 7,
            headRef = "s",
            state = "s",
            url = "s",
            authorLogin = "s",
        )
        assertEquals(7, x.number)
        assertEquals("s", x.headRef)
        assertEquals("s", x.state)
        assertEquals("s", x.url)
        assertEquals("s", x.authorLogin)
    }

    @Test
    fun `缺省构造 RepoCommit 取默认值`() {
        val x = RepoCommit(sha = "s", message = "s")
        assertEquals("s", x.sha)
        assertEquals("s", x.message)
        assertNull(x.author)
        assertNull(x.date)
        assertNull(x.url)
    }

    @Test
    fun `全量构造 RepoCommit 逐字段赋值`() {
        val x = RepoCommit(
            sha = "s",
            message = "s",
            author = "s",
            date = "s",
            url = "s",
        )
        assertEquals("s", x.sha)
        assertEquals("s", x.message)
        assertEquals("s", x.author)
        assertEquals("s", x.date)
        assertEquals("s", x.url)
    }
}
