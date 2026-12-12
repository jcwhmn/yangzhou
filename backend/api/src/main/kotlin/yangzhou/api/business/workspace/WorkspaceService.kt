package yangzhou.api.business.workspace

import org.springframework.stereotype.Service
import org.springframework.transaction.annotation.Transactional
import yangzhou.api.security.PatCipher
import yangzhou.persistence.Workspace
import yangzhou.persistence.repository.WorkspaceRepository
import java.time.Instant

/** V1:单 workspace,首个成员 bootstrap 时创建(ADR-0001:单租户时隐形)。 */
@Service
class WorkspaceService(
    private val workspaces: WorkspaceRepository,
    private val patCipher: PatCipher,
) {
    @Transactional
    fun ensureDefault(): Workspace = workspaces.findAll().firstOrNull() ?: workspaces.save(Workspace())

    fun required(): Workspace = workspaces.findAll().firstOrNull() ?: error("workspace missing")

    /** YPJ-448(spec 0284 §3.3):PAT 读写单缝——明文只在内存,落库一律密文。读取点全走 plainToken()(无 workspace 视同未配置)。 */
    fun plainToken(): String? = workspaces.findAll().firstOrNull()?.githubToken?.let { patCipher.decrypt(it) }

    fun setPlainToken(plain: String?) {
        val ws = required()
        workspaces.save(
            if (plain == null) {
                ws.copy(githubToken = null, patKeyVersion = null, updatedAt = Instant.now())
            } else {
                ws.copy(githubToken = patCipher.encrypt(plain), patKeyVersion = patCipher.keyVersion, updatedAt = Instant.now())
            },
        )
    }
}
