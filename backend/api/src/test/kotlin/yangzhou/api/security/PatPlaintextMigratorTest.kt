package yangzhou.api.security

import io.mockk.every
import io.mockk.mockk
import io.mockk.slot
import io.mockk.verify
import org.junit.jupiter.api.Nested
import yangzhou.persistence.Workspace
import yangzhou.persistence.repository.WorkspaceRepository
import java.util.UUID
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/** YPJ-448(spec 0284 §3.3):存量明文 PAT 启动迁移——幂等,只迁无 enc_v1: 前缀的行。 */
class PatPlaintextMigratorTest {
    private val workspaces = mockk<WorkspaceRepository>(relaxed = true)
    private val cipher = PatCipher("unit-test-key-material", mockk { every { activeProfiles } returns arrayOf("test") })
    private val migrator = PatPlaintextMigrator(workspaces, cipher)

    init {
        // 泛型 save 显式 firstArg(P0 坑):relaxed mock 对重载 save 会 ClassCastException
        every { workspaces.save(any<Workspace>()) } answers { firstArg<Workspace>() }
    }

    @Nested
    inner class migrate {
        @Test
        fun `should encrypt plaintext rows only, keep encrypted and null rows untouched`() {
            every { workspaces.findAll() } returns
                listOf(
                    Workspace(id = 1L, objectId = UUID(0, 1), githubToken = "ghp_legacy_plain"),
                    Workspace(id = 2L, objectId = UUID(0, 2), githubToken = cipher.encrypt("ghp_already")),
                    Workspace(id = 3L, objectId = UUID(0, 3), githubToken = null),
                )

            migrator.migrate()

            val saved = slot<Workspace>()
            verify(exactly = 1) { workspaces.save(capture(saved)) }
            assertTrue(saved.captured.githubToken!!.startsWith(PatCipher.PREFIX))
            assertEquals("ghp_legacy_plain", cipher.decrypt(saved.captured.githubToken!!))
            assertEquals(1, saved.captured.patKeyVersion)
        }

        @Test
        fun `should no-op when no workspace has plaintext token`() {
            every { workspaces.findAll() } returns listOf(Workspace(id = 1L, objectId = UUID(0, 1), githubToken = null))

            migrator.migrate()

            verify(exactly = 0) { workspaces.save(any()) }
        }
    }
}
