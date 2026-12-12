package yangzhou.cli

import tools.jackson.databind.ObjectMapper
import tools.jackson.module.kotlin.jacksonObjectMapper
import java.io.File
import java.nio.file.FileAlreadyExistsException
import java.nio.file.FileSystems
import java.nio.file.Files
import java.nio.file.Path
import java.nio.file.attribute.AclEntry
import java.nio.file.attribute.AclEntryPermission
import java.nio.file.attribute.AclEntryType
import java.nio.file.attribute.AclFileAttributeView
import java.nio.file.attribute.FileAttribute
import java.nio.file.attribute.PosixFilePermissions
import java.nio.file.attribute.UserPrincipal

/** 会话:server + token。 */
data class Session(
    val server: String,
    val token: String,
)

/**
 * 会话存储:每 server 一份(~/.yangzhou/sessions/<slug>.json),current 指针定当前 server;
 * login 只写自己 server 的文件,互相不覆盖,切回旧 server 免重登(use)。
 * 旧单文件 ~/.yangzhou/session.json 首次运行自动迁移(幂等,迁移后保留作备份)。
 */
class SessionStore(
    private val homeDir: File,
) {
    private val mapper: ObjectMapper = jacksonObjectMapper()
    private val sessionsDir: File = File(homeDir, ".yangzhou/sessions")
    private val currentFile: File = File(homeDir, ".yangzhou/current")
    private val legacyFile: File = File(homeDir, ".yangzhou/session.json")

    companion object {
        /** server URL → 文件名 slug(去 scheme 与尾斜杠,非法字符转 -):http://localhost:8081 → localhost-8081 */
        fun slug(server: String): String = server.substringAfter("://").trimEnd('/').replace(Regex("[^A-Za-z0-9._-]"), "-")

        fun default(): SessionStore = SessionStore(File(System.getProperty("user.home")))
    }

    /** 当前会话(经 current 指针);无 current 先试迁移旧单文件。 */
    fun loadCurrent(): Session? {
        migrateLegacy()
        val server = currentServer() ?: return null
        return load(server)
    }

    fun load(server: String): Session? = runCatching {
        val node = mapper.readTree(File(sessionsDir, "${slug(server)}.json"))
        Session(node["server"].asString(), node["token"].asString())
    }.getOrNull()

    fun save(session: Session) {
        sessionsDir.mkdirs()
        if (posixSupported()) {
            Files.setPosixFilePermissions(sessionsDir.toPath(), PosixFilePermissions.fromString("rwx------"))
        }
        val path = File(sessionsDir, "${slug(session.server)}.json").toPath()
        // 建档即带权限再写:无「明文落盘后补 chmod」的可读窗口(YPJ-453);重登覆盖旧文件时先收紧再覆写
        try {
            Files.createFile(path, *privateAttrs())
        } catch (e: FileAlreadyExistsException) {
            if (posixSupported()) {
                Files.setPosixFilePermissions(path, PosixFilePermissions.fromString("rw-------"))
            }
        }
        Files.writeString(path, mapper.writeValueAsString(session))
        restrictAclBestEffort(path)
        setCurrent(session.server)
    }

    /** 切换当前 server(不动任何 token);目标无已存会话时报错。 */
    fun use(server: String): Session {
        val normalized = server.trimEnd('/')
        val s = load(normalized) ?: error("该 server 无已存会话:$normalized(先 login 一次)")
        setCurrent(normalized)
        return s
    }

    fun currentServer(): String? = runCatching { currentFile.readText().trim() }.getOrNull()?.ifEmpty { null }

    fun listServers(): List<String> = sessionsDir.listFiles()?.map { it.name }?.sorted() ?: emptyList()

    private fun setCurrent(server: String) {
        currentFile.parentFile.mkdirs()
        currentFile.writeText(server)
    }

    private fun posixSupported(): Boolean = FileSystems.getDefault().supportedFileAttributeViews().contains("posix")

    /** 建档即带权限:POSIX rw-------;非 POSIX 传空(Windows 走 ACL 尽力而为)。 */
    private fun privateAttrs(): Array<FileAttribute<*>> = if (posixSupported()) {
        arrayOf(PosixFilePermissions.asFileAttribute(PosixFilePermissions.fromString("rw-------")))
    } else {
        emptyArray()
    }

    /** Windows 尽力而为:DACL 收紧到仅 owner+SYSTEM;失败静默,残余风险见 backend/cli/README.md 威胁模型。 */
    private fun restrictAclBestEffort(path: Path) {
        if (posixSupported()) return
        runCatching {
            val view = Files.getFileAttributeView(path, AclFileAttributeView::class.java) ?: return
            val acl = buildList {
                add(fullAllow(view.owner))
                runCatching {
                    add(fullAllow(FileSystems.getDefault().userPrincipalLookupService.lookupPrincipalByName("SYSTEM")))
                }
            }
            view.setAcl(acl)
        }
    }

    private fun fullAllow(principal: UserPrincipal): AclEntry = AclEntry.newBuilder()
        .setPrincipal(principal)
        .setType(AclEntryType.ALLOW)
        .setPermissions(AclEntryPermission.values().toSet())
        .build()

    /** 旧单文件一次性迁移(幂等:current 已存在即跳过;迁移后旧文件保留作备份)。 */
    private fun migrateLegacy() {
        if (currentFile.exists() || !legacyFile.exists()) return
        val s =
            runCatching {
                val node = mapper.readTree(legacyFile)
                Session(node["server"].asString(), node["token"].asString())
            }.getOrNull() ?: return
        save(s)
    }
}
