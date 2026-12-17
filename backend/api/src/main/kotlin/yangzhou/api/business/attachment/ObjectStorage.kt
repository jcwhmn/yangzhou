package yangzhou.api.business.attachment

import yangzhou.api.error.BadRequestException

/** YPJ-50:对象存储唯一 seam(VcsGateway 同款);presign 直传直取。YPJ-512(spec 0320)加字节读/写(仅缩略图生成用,原图字节仍不经后端)。 */
interface ObjectStorage {
    fun presignPut(
        key: String,
        contentType: String,
    ): String

    fun presignGet(key: String): String

    /** best-effort 删除;失败由调用方 WARN,不影响附件行删除。 */
    fun delete(key: String)

    /** spec 0320:读对象字节(缩略图生成的输入)。 */
    fun get(key: String): ByteArray

    /** spec 0320:写字节对象(缩略图输出)。 */
    fun put(
        key: String,
        bytes: ByteArray,
        contentType: String,
    )
}

/** enabled=false 时的占位驱动:任何调用即 400「未启用附件存储」。 */
class DisabledObjectStorage : ObjectStorage {
    override fun presignPut(
        key: String,
        contentType: String,
    ): String = throw BadRequestException("未启用附件存储")

    override fun presignGet(key: String): String = throw BadRequestException("未启用附件存储")

    override fun delete(key: String) = throw BadRequestException("未启用附件存储")

    override fun get(key: String): ByteArray = throw BadRequestException("未启用附件存储")

    override fun put(
        key: String,
        bytes: ByteArray,
        contentType: String,
    ) = throw BadRequestException("未启用附件存储")
}
