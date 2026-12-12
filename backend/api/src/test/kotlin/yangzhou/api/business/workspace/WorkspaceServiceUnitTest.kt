package yangzhou.api.business.workspace

import io.mockk.clearMocks
import io.mockk.every
import io.mockk.mockk
import io.mockk.slot
import org.junit.jupiter.api.BeforeEach
import yangzhou.api.security.PatCipher
import yangzhou.persistence.Workspace
import yangzhou.persistence.repository.WorkspaceRepository
import java.util.UUID
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** YPJ-87 单测补齐:WorkspaceService(单租户隐形,ADR-0001);YPJ-448 加 PAT 读写单缝。 */
class WorkspaceServiceUnitTest {
    private val workspaces = mockk<WorkspaceRepository>(relaxed = true)
    private val patCipher = PatCipher("unit-key", mockk { every { activeProfiles } returns arrayOf("test") })
    private val service = WorkspaceService(workspaces, patCipher)

    @BeforeEach
    fun setup() = clearMocks(workspaces)

    @Test
    fun ensureDefaultReturnsExisting() {
        val ws = Workspace(id = 1L)
        every { workspaces.findAll() } returns listOf(ws)
        assertEquals(1L, service.ensureDefault().id)
    }

    @Test
    fun ensureDefaultCreatesWhenEmpty() {
        every { workspaces.findAll() } returns emptyList()
        every { workspaces.save(any()) } answers { firstArg<Workspace>().copy(id = 9L, objectId = UUID(0, 9)) }
        assertEquals(9L, service.ensureDefault().id)
    }

    @Test
    fun requiredFailsWhenMissing() {
        every { workspaces.findAll() } returns emptyList()
        assertFailsWith<IllegalStateException> { service.required() }
    }

    @Test
    fun plainTokenNullWhenNoWorkspaceOrNoToken() {
        every { workspaces.findAll() } returns emptyList()
        assertNull(service.plainToken())
        every { workspaces.findAll() } returns listOf(Workspace(id = 1L))
        assertNull(service.plainToken())
    }

    @Test
    fun plainTokenRoundtripsEncryptedValue() {
        val encrypted = patCipher.encrypt("ghp_plain")
        every { workspaces.findAll() } returns listOf(Workspace(id = 1L, githubToken = encrypted, patKeyVersion = 1))
        assertEquals("ghp_plain", service.plainToken())
    }

    @Test
    fun plainTokenRejectsLegacyPlaintextRow() {
        every { workspaces.findAll() } returns listOf(Workspace(id = 1L, githubToken = "ghp_legacy_without_prefix"))
        val e = assertFailsWith<IllegalStateException> { service.plainToken() }
        assertTrue(e.message!!.contains("存储格式未知"))
    }

    @Test
    fun setPlainTokenStoresEncryptedWithVersion() {
        val ws = Workspace(id = 1L, objectId = UUID(0, 1))
        every { workspaces.findAll() } returns listOf(ws)
        val saved = slot<Workspace>()
        every { workspaces.save(capture(saved)) } answers { firstArg() }

        service.setPlainToken("ghp_new_token")

        assertTrue(saved.captured.githubToken!!.startsWith(PatCipher.PREFIX))
        assertEquals("ghp_new_token", patCipher.decrypt(saved.captured.githubToken!!))
        assertEquals(1, saved.captured.patKeyVersion)
    }

    @Test
    fun setPlainTokenNullClearsTokenAndVersion() {
        val ws = Workspace(id = 1L, objectId = UUID(0, 1), githubToken = patCipher.encrypt("x"), patKeyVersion = 1)
        every { workspaces.findAll() } returns listOf(ws)
        val saved = slot<Workspace>()
        every { workspaces.save(capture(saved)) } answers { firstArg() }

        service.setPlainToken(null)

        assertNull(saved.captured.githubToken)
        assertNull(saved.captured.patKeyVersion)
    }
}
