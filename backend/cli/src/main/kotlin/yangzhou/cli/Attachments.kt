package yangzhou.cli

import tools.jackson.databind.JsonNode
import java.io.File

/** YPJ-466(spec 0397):附件命令编排——presign 直传/直取,字节不经后端(与 web 同路径)。 */

/** 扩展名 → MIME(spec 0397 §3.2)。可传名单的真值只在后端 `props.allowedExtensions`,这里只为 presign PUT 签名兜一个类型。 */
private val ATTACHMENT_MIME =
    mapOf(
        "png" to "image/png",
        "jpg" to "image/jpeg",
        "jpeg" to "image/jpeg",
        "gif" to "image/gif",
        "webp" to "image/webp",
        "pdf" to "application/pdf",
        "txt" to "text/plain",
        "md" to "text/markdown",
        "csv" to "text/csv",
        "json" to "application/json",
        "zip" to "application/zip",
        "mp4" to "video/mp4",
        "xlsx" to "application/vnd.openxmlformats-officedocument.spreadsheetml.sheet",
        "docx" to "application/vnd.openxmlformats-officedocument.wordprocessingml.document",
        "pptx" to "application/vnd.openxmlformats-officedocument.presentationml.presentation",
    )

internal fun mimeOf(filename: String): String = ATTACHMENT_MIME[filename.substringAfterLast('.', "").lowercase()] ?: "application/octet-stream"

internal fun humanSize(bytes: Long): String = when {
    bytes >= 1024 * 1024 -> "%.1f MB".format(bytes / 1024.0 / 1024.0)
    bytes >= 1024 -> "${bytes / 1024} KB"
    else -> "$bytes B"
}

/** `<objectId|文件名>` 解析(spec 0397 §3.1):UUID 优先;文件名多命中不猜。 */
internal fun pickAttachment(
    list: JsonNode,
    ref: String,
): JsonNode {
    list.firstOrNull { it["attachmentId"].asString() == ref }?.let { return it }
    val hits = list.filter { it["filename"].asString() == ref }
    return when {
        hits.size == 1 -> hits[0]
        hits.size > 1 -> error("文件名不唯一(同名 ${hits.size} 条),请用 objectId:$ref")
        else -> error("附件不存在:$ref")
    }
}

internal fun attachments(
    api: ApiClient,
    verb: String?,
    rest: List<String>,
    flags: Map<String, String>,
) {
    val ref = rest.getOrNull(0) ?: error("缺少 <KEY-N|itemId>(如 YPJ-466)")
    val base = "/api/items/${resolveItemId(api, ref)}/attachments"
    when (verb) {
        "list" -> {
            val body = api.json("GET", base)
            if (flags.containsKey("json")) return println(body.toString())
            if (body.size() == 0) return println("(无附件)")
            println("ID        文件名                 大小       类型")
            body.forEach { a ->
                println(
                    "%-9s %-20s %-10s %s".format(
                        a["attachmentId"].asString().take(8),
                        a["filename"].asString(),
                        humanSize(a["sizeBytes"].asLong()),
                        a["contentType"].asString(),
                    ),
                )
            }
        }

        "upload" -> {
            val paths = rest.drop(1).ifEmpty { error("缺少文件路径") }
            val nodes = paths.map { uploadOne(api, base, File(it)) }
            if (flags.containsKey("json")) return println(nodes.joinToString(",", "[", "]") { it.toString() })
            nodes.forEach { println("已上传:${it["filename"].asString()}(${it["attachmentId"].asString()})") }
        }

        "download" -> {
            val target = rest.drop(1).ifEmpty { error("缺少 <objectId|文件名>") }
            if (target.size > 1) error("一次只下一个:" + target.drop(1).joinToString(" "))
            println(downloadOne(api, base, target[0], flags["out"]))
        }

        "rm" -> {
            val refs = rest.drop(1).ifEmpty { error("缺少 <objectId|文件名>") }
            val list = api.json("GET", base) // 一次取,循环内复用(文件名解析要对同一快照)
            var failed = 0
            for (r in refs) {
                try {
                    val a = pickAttachment(list, r)
                    api.json("DELETE", "$base/${a["attachmentId"].asString()}")
                    println("已删除:${a["filename"].asString()}")
                } catch (e: IllegalStateException) {
                    failed++
                    println("失败:$r → ${e.message}")
                }
            }
            check(failed == 0) { "$failed/${refs.size} 个附件失败" }
        }

        else -> error("未知子命令:$verb(可选 list/upload/download/rm)")
    }
}

private fun uploadOne(
    api: ApiClient,
    base: String,
    file: File,
): JsonNode {
    check(file.isFile) { "文件不存在或不是普通文件:${file.path}" }
    val bytes = file.readBytes()
    check(bytes.isNotEmpty()) { "文件不能为空:${file.name}" } // 对齐 spec 0327 前端前置语义
    val contentType = mimeOf(file.name)
    val registered =
        api.json(
            "POST",
            base,
            mapOf("filename" to file.name, "contentType" to contentType, "sizeBytes" to bytes.size.toLong()),
        )
    try {
        api.putBytes(registered["uploadUrl"].asString(), bytes, contentType)
    } catch (e: IllegalStateException) {
        error("${e.message}；元数据已登记,清理:yz attachments rm <ref> ${registered["attachmentId"].asString()}")
    }
    return registered
}

private fun downloadOne(
    api: ApiClient,
    base: String,
    ref: String,
    out: String?,
): String {
    val a = pickAttachment(api.json("GET", base), ref)
    val filename = a["filename"].asString()
    val url = api.json("GET", "$base/${a["attachmentId"].asString()}/download-url")["downloadUrl"].asString()
    val bytes = api.getBytes(url)
    val target =
        when {
            out == null -> File(filename)
            File(out).isDirectory -> File(out, filename)
            else -> File(out)
        }
    target.parentFile?.mkdirs()
    target.writeBytes(bytes)
    return "已下载:$filename(${humanSize(bytes.size.toLong())})→ ${target.absolutePath}"
}
