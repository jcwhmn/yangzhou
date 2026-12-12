package yangzhou.api.security

import org.slf4j.LoggerFactory
import org.springframework.boot.context.event.ApplicationReadyEvent
import org.springframework.context.event.EventListener
import org.springframework.stereotype.Component
import yangzhou.persistence.repository.WorkspaceRepository

/**
 * YPJ-448(spec 0284 §3.3):存量明文 PAT 一次性迁移——启动时幂等执行,只迁无 enc_v1: 前缀的行;
 * 迁移前旧值不会被覆盖为其他明文(spec:迁移完成前旧值不得被覆盖)。语义决策:取「启动迁移」而非一次性脚本。
 */
@Component
class PatPlaintextMigrator(
    private val workspaces: WorkspaceRepository,
    private val patCipher: PatCipher,
) {
    private val log = LoggerFactory.getLogger(PatPlaintextMigrator::class.java)

    @EventListener(ApplicationReadyEvent::class)
    fun migrate() {
        workspaces.findAll().forEach { ws ->
            val token = ws.githubToken
            if (token != null && !token.startsWith(PatCipher.PREFIX)) {
                workspaces.save(
                    ws.copy(githubToken = patCipher.encrypt(token), patKeyVersion = patCipher.keyVersion),
                )
                log.info("workspace PAT 明文已就地加密落库(enc_v1,版本 {})", patCipher.keyVersion)
            }
        }
    }
}
