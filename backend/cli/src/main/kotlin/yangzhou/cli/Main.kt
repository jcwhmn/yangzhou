package yangzhou.cli

import tools.jackson.databind.JsonNode
import java.io.FileDescriptor
import java.io.FileOutputStream
import java.io.PrintStream
import java.net.URI

/** CLI 入口:yz <noun> <verb> [args] [--flags]。瘦壳——逻辑全在 API,这里只有编排与展示。 */

/** YPJ-274(spec 0167):关闭理由枚举与中文文案;与 ck_item_close_reason 一致(CLI 是瘦客户端,不依赖 api 模块)。 */
private val CLOSE_REASONS = setOf("done", "wontfix", "expired", "duplicate", "superseded")
private val CLOSE_REASON_LABELS = mapOf("done" to "完成", "wontfix" to "不做", "expired" to "过期", "duplicate" to "重复", "superseded" to "被取代")
fun main(args: Array<String>) {
    // Windows 控制台 GBK 兜底:强制 UTF-8 输出(中文判定行不乱码)
    System.setOut(PrintStream(FileOutputStream(FileDescriptor.out), true, "UTF-8"))
    System.setErr(PrintStream(FileOutputStream(FileDescriptor.err), true, "UTF-8"))

    if (args.isEmpty()) return usage()
    try {
        run(args.toList())
    } catch (e: Exception) {
        System.err.println("错误:${e.message ?: e::class.simpleName}")
        kotlin.system.exitProcess(1)
    }
}

private fun usage() {
    println(

        """
        yz — yangzhou 命令行
        用法:yz <命令> [参数] [选项]

          全局选项 --server <URL> / 环境变量 YZ_SERVER:本命令打哪个实例(优先于当前 server,不修改 ~/.yangzhou/current);当前值用 yz use 看/切

          login [-u 用户名] [-p 密码] [--server URL]      登录(默认 http://localhost:8080 = prod/PM 日常;dev 仅手工测试,用 --server http://localhost:8081;同端新登录会踢掉旧会话)
          use [<serverURL>]                            切换当前 server(会话分存,免重登;不带参数=列出已存会话)
          attrs create <属性> [--kind skill|label|category|custom] [--leveled] [--parent <分类>]  建词表属性
          members add <显示名>                         建虚拟成员(无凭据,不登录)
          members list [--json]                        成员目录(含我与虚拟)
          members rm <成员名>...                       删虚拟成员(可多名字/顿号分隔;登录账号不可删)
          members set <成员名> <属性> [1-4]            给成员自评能力(不带数字=未评级)
          teams add <组名> / teams list                建组/列组(纯分组,视图过滤)
          attrs list [--json]                        词表列表
          projects create <KEY> [名称]                 建项目(自动带三态 workflow)
          projects delete <KEY>... [--force]           删项目(多 KEY,可直接粘贴 login 列表;默认预览,--force 物理删)
          projects list [--json]                       项目列表
          items create <KEY> <标题> [--desc 文本|--desc-file 路径] [--estimate <5h|2d|1w|刻度key>] [--sprint 名称|UUID] [--req 属性[>=N]]... [--container] [--json]   建 item(非容器票必带预估;--desc-file 读文件全文避 cmd 截断;--container 声明父票免预估)
          items list <KEY> [--json]                    项目 item 列表
          items move <ITEM_ID> <状态名> [--reason done|wontfix|expired|duplicate|superseded] [--note 文本]   改状态(经 workflow 校验;转终态可带关闭理由,缺省 done)
          items boardorder <KEY-N> <目标序号>          看板列内排序到目标序号(1-based;目标位及其后整体后延)
  items boardorder-apply <KEY-N>...            整列重排:参数顺序即目标顺序,逐票定位到 1..n(YPJ-279)
          items schedule <KEY-N> <start> [--due <due>]  排期(yyyy-MM-dd 或 yyyy-MM-dd'T'HH:mm;date-only 由后端按工作日界缺省:start 00:00、due 当日日末 23:59:59(SRS v4 24h 全天窗))
          items comment <KEY-N|itemId> <文本...>        给 item 加评论
          items show <KEY-N|itemId> [--json]            单票详情
          items comments <KEY-N|itemId>                 列 item 评论
          items open <KEY-N> [--web URL]               浏览器打开 web 详情页(8080→3000/8081→3001 自动推导)
          attachments list <KEY-N|itemId> [--json]      列 item 附件(YPJ-466)
          attachments upload <KEY-N|itemId> <文件>...   上传附件(presign 直传,字节不经后端)
          attachments download <KEY-N|itemId> <ID|文件名> [--out 路径]   下载附件
          attachments rm <KEY-N|itemId> <ID|文件名>...  删附件(行 + 存储对象)
          items assign <KEY-N|itemId> <sprint名|UUID|backlog>   挂入/移出 sprint(backlog=移出)
          items label <KEY-N|itemId> <标签...>          打 label(可多个;如 mt:human 定手测分档)
          items branch <KEY-N> <分支名> [--base <基线>] [--items YPJ-B,YPJ-C] [--no-switch]   # 从票走补挂(主票建分支);--no-switch 只建远端不切当前目录
          sprints create <KEY> <名称> [--theme 主题] [--capacity 120h|5d]   建 sprint(planned 起步;主题/容量可留空到开跑)
          sprints move <KEY> <名|UUID> <planned|active|completed>   改 sprint 状态
          sprints list <KEY> [--json]                       列 sprint(id/名称/状态/起止)
          milestone list <KEY> [--json]                里程碑列表(id/名称/状态/目标日/剩超)
          release list <KEY> [--json]                  发布列表(id/名称/版本/阶段/状态/目标日/进度)
          caps set <属性> [1-4]                        自评能力(不带数字=未评级)
          caps rm <属性>                               移除能力
          caps list [--json]                           能力清单
          feasibility <KEY> [--item <ID>] [--json]     可行性/差距分析
          candidates <KEY-N|itemId> [--json]          候选建议(谁来做:排序+理由)
          assign <KEY-N|itemId> <成员名|--clear>      指派/取消(引擎建议,人拍板)
          log <KEY-N|itemId> [--json]                 按需拉取 item 分支的 GitHub 提交历史
          export <KEY> [--csv] [--file <路径>]          导出(JSON 全保真/CSV 扁平)
          export-md <KEY> [--file <路径>]              导出为人类可读 Markdown 单文件(YPJ-622)
          import <KEY> <文件>                           导入(JSON 按扩展名或 .csv;Linear CSV 可直接灌)

        会话目录:${ApiClient.sessionsDir().absolutePath}(每 server 一份;当前 server 记在 ~/.yangzhou/current)
        """.trimIndent(),

    )
}

/** YPJ-671(spec 0433):生效 server = 命令 --server > 环境 YZ_SERVER(空值视同未设);null = 跟随全局当前值。 */
internal fun serverOverride(
    flag: String?,
    env: String?,
): String? = listOfNotNull(flag, env).firstOrNull { it.isNotBlank() }?.trim()?.trimEnd('/')

private fun run(args: List<String>) {
    val flags = mutableMapOf<String, String>()
    val positional = mutableListOf<String>()
    val reqs = mutableListOf<String>()
    var i = 0
    while (i < args.size) {
        val a = args[i]

        if (a == "--help" || a == "-h") return usage() // 帮助请求不是错误,退出 0(YPJ-119)
        when {
            a == "--req" -> {
                reqs += args[i + 1]
                i += 2
            }
            a == "--json" -> {
                flags["json"] = ""
                i += 1
            } // 无值旗标,可放任意位置
            a.startsWith("-") -> {
                flags[a.trimStart('-')] = args.getOrNull(i + 1) ?: ""
                i += 2
            }
            else -> {
                positional += a
                i += 1
            }
        }
    }
    val noun = positional.getOrNull(0)
    val verb = positional.getOrNull(1)
    val rest = positional.drop(2)

    if (noun == "use") {
        val store = SessionStore.default()
        val target = positional.getOrNull(1) ?: return run {
            println("当前:${store.currentServer() ?: "(未登录)"}")
            println("已存会话:" + store.listServers().joinToString("、").ifEmpty { "(无)" })
        }
        val s = store.use(target)
        println("已切换:${s.server}(token 沿用已存会话,未重新登录)")
        return
    }

    val api = ApiClient.create(serverOverride(flags["server"], System.getenv("YZ_SERVER")))
    if (noun == "feasibility") {
        return feasibility(api, positional.getOrNull(1), flags)
    }
    if (noun == "members") {
        return when (verb) {
            "add" -> {
                val displayName = rest.getOrNull(0) ?: error("缺少显示名")
                val body = api.json("POST", "/api/members", mapOf("displayName" to displayName.trim()))
                println("已建虚拟成员:${body["displayName"].asString()}(无凭据,不登录)")
            }
            "rm" -> {
                // 与 projects delete 同规:粘贴名单(顿号/逗号)与空格分隔等价
                val names = rest.flatMap { it.split('、', ',') }.map { it.trim() }.filter { it.isNotEmpty() }
                    .ifEmpty { error("缺少成员名(可多个)") }
                var failed = 0
                for (name in names) {
                    try {
                        val id = memberIdByDisplayName(api, name) ?: error("成员不存在:$name")
                        api.json("DELETE", "/api/members/$id")
                        println("已删除:$name")
                    } catch (e: IllegalStateException) {
                        failed++
                        println("失败:$name → ${e.message}")
                    }
                }
                check(failed == 0) { "$failed/${names.size} 个成员失败" }
            }
            "list" -> {
                val body = api.json("GET", "/api/members")
                if (flags.containsKey("json")) return printRaw(body.toString())
                println("成员     性质     用户名")
                body.forEach {
                    println(
                        "%-8s %-8s %s".format(

                            it["displayName"].asString(),

                            if (it["virtual"].asBoolean()) "虚拟" else "登录",

                            it["username"]?.let { u -> if (u.isNull) "-" else u.asString() } ?: "-",

                        ),
                    )
                }
            }
            "set" -> {
                val name = rest.getOrNull(0) ?: error("缺少成员名")
                val attr = rest.getOrNull(1) ?: error("缺少属性名")
                val level = rest.getOrNull(2)?.let {
                    it.toIntOrNull()?.takeIf { l -> l in 1..4 } ?: error("等级只能是 1-4 或不填(未评级)")
                }
                val memberId = memberIdByDisplayName(api, name) ?: error("成员不存在:$name")
                val body = api.json("PUT", "/api/members/$memberId/capabilities", mapOf("attribute" to attr, "level" to level))
                val lvl = body["level"]
                println("已设置:$name · $attr = ${if (lvl.isNull) "未评级" else lvl.asInt()}")
            }

            else -> {
                usage()
                error("未知子命令:" + verb)
            }
        }
    }
    if (noun == "teams") {
        return when (verb) {
            "add" -> {
                val name = rest.getOrNull(0) ?: error("缺少组名")
                val body = api.json("POST", "/api/teams", mapOf("name" to name.trim()))
                println("已建组:${body["name"].asString()}")
            }
            "list" -> {
                val body = api.json("GET", "/api/teams")
                if (flags.containsKey("json")) return printRaw(body.toString())
                if (body.size() == 0) return println("(无分组)")
                body.forEach { team ->

                    println("${team["name"].asString()}:${team["members"].joinToString("、") { m -> m["displayName"].asString() }.ifEmpty { "(空)" }}")
                }
            }

            else -> {
                usage()
                error("未知子命令:" + verb)
            }
        }
    }
    if (noun == "candidates" || noun == "assign") {
        val ref = positional.getOrNull(1) ?: error("缺少 <KEY-N|itemId>(如 CHE-1)")
        val itemId = resolveItemId(api, ref)
        if (noun == "candidates") {
            val body = api.json("GET", "/api/items/$itemId/candidates")
            if (flags.containsKey("json")) return printRaw(body.toString())
            if (body.size() == 0) return println("(无候选——先建成员)")
            println("名次  成员     性质     信号     缺门  差距")
            body.forEach {
                println(

                    "%-5s %-8s %-8s %-8s %-5s %s".format(

                        "#${it["rank"].asInt()}",

                        it["displayName"].asString(),

                        if (it["virtual"].asBoolean()) "虚拟" else "我",

                        when (it["signal"].asString()) {
                            "GREEN" -> "[绿]"
                            "YELLOW" -> "[黄]"
                            else -> "[红]"
                        },

                        it["missingCount"].asInt(),

                        "${it["totalDelta"].asInt()}级",

                    ),

                )
                it["verdicts"].forEach { v ->
                    val attr = v["attribute"].asString()
                    val line = when (v["kind"].asString()) {
                        "satisfied" -> "      ✓ 满足($attr)"
                        "surplus" -> "      ✓ 有余($attr)"
                        "gap" -> "      △ 差 ${v["delta"].asInt()} 级($attr:需≥${v["required"].asInt()},有 ${v["actual"].asInt()})"
                        "unrated" -> "      △ 有但未评级($attr,需≥${v["required"].asInt()})——差距未知"
                        else -> "      ✗ 缺能力($attr)"
                    }
                    println(line)
                }
            }
            return
        }
        // assign
        val name = flags["clear"]?.takeIf { it.isNotEmpty() } ?: positional.getOrNull(2)
        val assigneeId: String? = if (name == null || name == "--") {
            null
        } else {
            val members = api.json("GET", "/api/members")
            var found: String? = null
            members.forEach { m -> if (m["displayName"].asString() == name) found = m["memberId"].asString() }
            found ?: error("成员不存在:$name(可用:${members.joinToString("/") { m -> m["displayName"].asString() }})")
        }
        val body = api.json("PUT", "/api/items/$itemId/assignee", mapOf("assigneeItemId" to assigneeId))
        val who = body["assignee"]
        println(if (who.isNull) "已取消指派:${body["number"].asString()}" else "已指派:${body["number"].asString()}" + " → " + who.asString())
        return
    }
    if (noun == "log") {
        val ref = positional.getOrNull(1) ?: error("缺少 <KEY-N|itemId>(如 CHE-1)")
        val itemId = resolveItemId(api, ref)
        val body = api.json("GET", "/api/items/$itemId/commits")
        if (flags.containsKey("json")) return printRaw(body.toString())
        if (body.size() == 0) return println("(无关联分支——先建分支或等轮询回捞)")
        body.forEach { block ->
            println("${block["repo"].asString()} · ${block["ref"].asString()}")
            val commits = block["commits"]
            if (commits.isEmpty) return@forEach println("  (无提交——分支可能已删)")
            commits.forEach { c ->
                val author = c["author"]
                val date = c["date"]
                println(

                    "  ${c["sha"].asString().take(7)} ${c["message"].asString()}" +
                        (if (!author.isNull) " · ${author.asString()}" else "") +
                        (if (!date.isNull) " · ${date.asString().take(10)}" else ""),

                )
            }
        }
        return
    }
    if (noun == "export") {
        val key = positional.getOrNull(1) ?: error("缺少项目 KEY")
        val csv = flags.containsKey("csv")
        val file = java.io.File(flags["file"] ?: "$key-items.${if (csv) "csv" else "json"}")
        return if (csv) yangzhou.cli.ExportImport.exportCsv(api, key, file) else yangzhou.cli.ExportImport.exportJson(api, key, file)
    }
    if (noun == "export-md") {
        val key = positional.getOrNull(1) ?: error("缺少项目 KEY")
        val file = java.io.File(flags["file"] ?: "$key.md")
        return yangzhou.cli.ExportImport.exportMd(api, key, file)
    }
    if (noun == "import") {
        val key = positional.getOrNull(1) ?: error("缺少项目 KEY")
        val path = positional.getOrNull(2) ?: flags["file"] ?: error("缺少文件路径")
        val file = java.io.File(path)
        return if (file.extension.equals("csv", ignoreCase = true)) {
            yangzhou.cli.ExportImport.importCsv(api, key, file)
        } else {
            yangzhou.cli.ExportImport.importJson(api, key, file)
        }
    }
    if (noun == "attachments") return attachments(api, verb, rest, flags)
    when ("$noun $verb") {
        "login null", "login " -> {
            val server = (flags["server"] ?: "http://localhost:8080").trimEnd('/')
            val user = flags["u"] ?: error("缺少 -u")
            val pass = flags["p"] ?: error("缺少 -p")
            val client = ApiClient.login(server, user, pass)
            println("已登录:$server")
            // YPJ-58 实例定位防护:回显项目 key;无 YPJ 打警告(test 实例误登当场可见)
            val keys = client.json("GET", "/api/projects").values().map { it["key"].asString() }
            println("实例项目:" + keys.joinToString("、"))
            if ("YPJ" !in keys) {
                println("⚠ 该实例没有 YPJ 项目;若要操作 PM 数据,重登:yz login --server http://localhost:8080 -u <用户名> -p <密码>")
            }
        }

        "attrs create" -> {
            val name = rest.getOrNull(0) ?: error("缺少属性名")
            val kind = flags["kind"] ?: "skill"
            val leveled = flags.containsKey("leveled") || flags["kind"] == null || flags["kind"] == "skill"
            // V10-S1:--category 建分类;--parent <分类名> 挂叶子
            val parentName = flags["parent"]
            var parentId: String? = null
            if (parentName != null) {
                val parent = api.json("GET", "/api/attributes")
                    .firstOrNull { it["name"].asString() == parentName && it["kind"].asString() == "category" }
                    ?: error("分类不存在:\$parentName")
                parentId = parent["attributeId"].asString()
            }
            val bodyMap = mutableMapOf("name" to name, "kind" to kind, "leveled" to leveled)
            if (parentId != null) bodyMap["parentId"] = parentId
            val body = api.json("POST", "/api/attributes", bodyMap)
            printJson(body, flags)
            println("属性 " + body["name"].asString() + "(" + body["kind"].asString() + (if (body["leveled"].asBoolean()) "/分级" else "") + ")已创建")
        }

        "attrs list" -> {
            val body = api.json("GET", "/api/attributes")
            if (flags.containsKey("json")) return printRaw(body.toString())
            if (body.size() == 0) return println("(无属性)")
            println("属性     类型    分级")
            body.forEach {
                println("%-8s %-7s %s".format(it["name"].asString(), it["kind"].asString(), if (it["leveled"].asBoolean()) "是" else "否"))
            }
        }

        "projects create" -> {
            val key = rest.getOrNull(0) ?: error("缺少 KEY")
            val body = api.json("POST", "/api/projects", mapOf<String, Any>("key" to key, "name" to (rest.getOrNull(1) ?: key)))
            printJson(body, flags)
            println("项目 ${body["key"].asString()} 已创建")
        }

        "projects list" -> {
            val body = api.json("GET", "/api/projects")
            if (flags.containsKey("json")) return printRaw(body.toString())
            if (body.size() == 0) return println("(无项目)")
            println("KEY     名称     状态数  归档")
            body.forEach {
                println("%-7s %-8s %-7s %s".format(it["key"].asString(), it["name"].asString(), it["statuses"].size(), if (it["archived"].asBoolean()) "是" else "否"))
            }
        }
        "projects delete" -> {
            // 粘贴 login 回显列表(顿号/逗号分隔)与空格分隔等价
            val keys = rest.flatMap { it.split('、', ',') }.map { it.trim() }.filter { it.isNotEmpty() }.ifEmpty { error("缺少项目 KEY(可多个)") }
            var failed = 0
            for (key in keys) {
                try {
                    if ("force" in flags) {
                        api.json("DELETE", "/api/projects/$key")
                        println("已删除:$key")
                    } else {
                        val p = api.json("GET", "/api/projects/$key/deletion-preview")
                        println(

                            "将物理删除项目 ${p["key"].asString()}(${p["name"].asString()}):" +
                                "item ${p["itemCount"].asInt()}、sprint ${p["groupCount"].asInt()}、里程碑 ${p["milestoneCount"].asInt()}、" +
                                "视图 ${p["viewCount"].asInt()}、状态 ${p["statusCount"].asInt()}、成员关系 ${p["memberCount"].asInt()}",
                        )
                    }
                } catch (e: IllegalStateException) {
                    failed++
                    println("失败:$key → ${e.message}")
                }
            }
            if ("force" !in flags) println("未执行;确认无误加 --force")
            if (failed > 0) error("$failed/${keys.size} 个项目失败")
        }

        "sprints list" -> {
            val key = rest.getOrNull(0) ?: error("缺少项目 KEY")
            val body = api.json("GET", "/api/projects/$key/groups?type=" + level1TypeKey(api, key))
            if (flags.containsKey("json")) return printRaw(body.toString())
            if (body.size() == 0) return println("(无 sprint)")
            println("sprintId                            名称             状态       起止                 主题 / 容量")
            body.forEach { s ->
                val sd = if (s["startDate"].isNull || s["startDate"].isMissingNode) "—" else s["startDate"].asString()
                val ed = if (s["endDate"].isNull || s["endDate"].isMissingNode) "—" else s["endDate"].asString()
                val theme = s["theme"]?.takeUnless { it.isNull || it.isMissingNode }?.asString() ?: "—"
                val capValue = s["capacityValue"]?.takeUnless { it.isNull || it.isMissingNode }?.asText()
                val capUnit = s["capacityUnit"]?.takeUnless { it.isNull || it.isMissingNode }?.asString()
                val cap = if (capValue == null || capUnit == null) "—" else "$capValue$capUnit"
                println("%-36s %-16s %-10s %s ~ %s  %s / %s".format(s["groupId"].asString(), s["name"].asString(), s["status"].asString(), sd, ed, theme, cap))
            }
        }

        "milestone list" -> {
            val key = rest.getOrNull(0) ?: error("缺少项目 KEY")
            val body = api.json("GET", "/api/projects/$key/milestones")
            if (flags.containsKey("json")) return printRaw(body.toString())
            if (body.size() == 0) return println("(无里程碑)")
            println("milestoneId                          名称             状态         目标日        剩/超")
            body.forEach { m ->
                val td = if (m["targetDate"].isNull || m["targetDate"].isMissingNode) "—" else m["targetDate"].asString()
                val days =
                    if (m["daysToTarget"].isNull || m["daysToTarget"].isMissingNode) {
                        "—"
                    } else {
                        val n = m["daysToTarget"].asInt()
                        when {
                            n > 0 -> "剩 $n 天"
                            n == 0 -> "今日"
                            else -> "超 ${-n} 天"
                        }
                    }
                println("%-36s %-16s %-12s %-12s %s".format(m["milestoneId"].asString(), m["name"].asString(), m["status"].asString(), td, days))
            }
        }

        "release list" -> {
            val key = rest.getOrNull(0) ?: error("缺少项目 KEY")
            val body = api.json("GET", "/api/projects/$key/releases")
            if (flags.containsKey("json")) return printRaw(body.toString())
            if (body.size() == 0) return println("(无发布)")
            println("releaseId                            名称           版本      阶段      状态         目标日        进度")
            body.forEach { r ->
                val td = if (r["targetDate"].isNull || r["targetDate"].isMissingNode) "—" else r["targetDate"].asString()
                val ver = r["version"]?.takeUnless { it.isNull }?.asString() ?: "—"
                val stage = r["stage"]?.takeUnless { it.isNull }?.asString() ?: "—"
                println(
                    "%-36s %-14s %-9s %-9s %-12s %-12s %s/%s".format(
                        r["releaseId"].asString(), r["name"].asString(), ver, stage, r["status"].asString(), td,
                        r["doneCount"].asInt(), r["totalCount"].asInt(),
                    ),
                )
            }
        }

        "items create" -> {
            val key = rest.getOrNull(0) ?: error("缺少项目 KEY")
            val title = rest.getOrNull(1) ?: error("缺少标题")
            // YPJ-543(spec 0328):建票完整性前置——非容器票预估必填;desc 二选一;多行截断警告
            val descFile = flags["desc-file"]
            require(descFile == null || flags["desc"] == null) { "--desc 与 --desc-file 二选一" }
            val descFromFile = descFile?.let { path ->
                java.io.File(path).takeIf { it.exists() }?.readText() ?: error("--desc-file 不存在:$path")
            }
            flags["desc"]?.takeIf { it.contains('\n') || it.contains('\r') }?.let {
                System.err.println("警告:--desc 含换行,经 cmd.exe 会截断;建议改用 --desc-file")
            }
            if (flags["estimate"] == null && !flags.containsKey("container")) {
                error("建票必带预估(workflow §票卡排期纪律);纯父票加 --container")
            }
            val estimate = flags["estimate"]?.let { resolveEstimate(api, key, it) } // YPJ-186
            val requirements = reqs.map { raw ->
                val m = Regex("^(.+?)(?:>=(\\d))?$").find(raw.trim()) ?: error("需求格式:属性 或 属性>=N,得到:$raw")
                val (attr, level) = m.destructured
                if (level.isEmpty()) {
                    mapOf<String, Any?>("attribute" to attr, "minLevel" to null)
                } else {
                    mapOf<String, Any?>("attribute" to attr, "minLevel" to level.toInt())
                }
            }
            val body = api.json(
                "POST",
                "/api/projects/$key/items",
                mapOf(
                    "title" to title,
                    "description" to (descFromFile ?: flags["desc"]),
                    "sprintId" to flags["sprint"]?.let { resolveSprintId(api, key, it) },
                    "estimateValue" to estimate?.first?.toString(),
                    "estimateUnit" to estimate?.second,
                    "container" to flags.containsKey("container"), // spec 0276(YPJ-421):声明父票,免必设预估
                    "requirements" to requirements,
                ),
            )
            printJson(body, flags)
            // YPJ-543(spec 0328):回读打印 预估/sprint/指派——静默覆盖可见
            val est = body["estimateValue"]?.takeUnless { it.isNull }?.asText() ?: "—"
            val unit = body["estimateUnit"]?.takeUnless { it.isNull }?.asText() ?: ""
            println("已创建 ${body["number"].asString()}:${body["title"].asString()}")
            println("回读:预估=$est${if (unit.isNotEmpty()) " $unit" else ""} · sprint=${body["sprintName"]?.takeUnless { it.isNull }?.asText() ?: "—"} · 指派=${body["assignee"]?.takeUnless { it.isNull }?.asText() ?: "未指派"}")
        }

        "items list" -> {
            val key = rest.getOrNull(0) ?: error("缺少项目 KEY")
            val body = api.json("GET", "/api/projects/$key/items")
            if (flags.containsKey("json")) return printRaw(body.toString())
            if (body.size() == 0) return println("(无 item)")
            println("编号    状态          标题                    需求")
            body.forEach { item ->
                val reqsText = item["requirements"].joinToString(",") {
                    val lvl = it["minLevel"]
                    if (lvl.isNull) it["attribute"].asString() else "${it["attribute"].asString()}≥${lvl.asInt()}"
                }
                println("%-7s %-13s %-23s %s".format(item["number"].asString(), item["status"].asString(), item["title"].asString(), reqsText))
            }
        }

        "items show" -> {
            val itemId = resolveItemId(api, rest.getOrNull(0) ?: error("缺少 item ID(支持 YPJ-58 或 UUID)"))
            val body = api.json("GET", "/api/items/$itemId")
            if (flags.containsKey("json")) return printRaw(body.toString())
            fun v(name: String): String = body[name]?.takeUnless { it.isNull }?.asString() ?: ""
            println("${body["number"].asString()}  ${body["title"].asString()}")
            println("状态:${body["status"].asString()} | 类型:${v("type")} | 指派:${v("assignee").ifEmpty { "未指派" }} | sprint:${v("sprintName").ifEmpty { "-" }}")
            println("priority:${v("priority").ifEmpty { "-" }} | 起止:${v("startDate").ifEmpty { "-" }} ~ ${v("dueDate").ifEmpty { "-" }} | feasSignal:${v("feasSignal").ifEmpty { "-" }} | overdue:${body["overdue"].asBoolean()} | blocked:${body["blocked"].asBoolean()}")
            val estV = body["estimateValue"]
            if (!estV.isNull) {
                println("预估:${estimateLabel(estV.asDouble(), body["estimateUnit"].asString())}")
            } else if (body["container"].asBoolean()) {
                println("预估:—(父票,不设预估)")
            }
            println("createdAt:${v("createdAt")} | externalRef:${v("externalRef").ifEmpty { "-" }} | parent:${v("parentNumber").ifEmpty { "-" }}")
            val reqs = body["requirements"].joinToString(", ") {
                val lvl = it["minLevel"]
                if (lvl.isNull) it["attribute"].asString() else "${it["attribute"].asString()}≥${lvl.asInt()}"
            }
            println("需求:${reqs.ifEmpty { "-" }}")
            val attrs = body["attributes"].joinToString(", ") { "${it["attribute"].asString()}=${it["value"].asString()}" }
            println("属性:${attrs.ifEmpty { "-" }}")
            val desc = v("description")
            // YPJ-612(spec 0373 §3.7):CLI 输出纯文本(剥离 Markdown 控制符);--json 保持原文
            if (desc.isNotEmpty()) println("--- 描述 ---\n" + yangzhou.markdown.MarkdownPlainText.render(desc))
        }

        "items comments" -> {
            val itemId = resolveItemId(api, rest.getOrNull(0) ?: error("缺少 item ID(支持 YPJ-58 或 UUID)"))
            val list = api.json("GET", "/api/items/$itemId/comments")
            if (list.size() == 0) return println("(无评论)")
            list.forEach { c ->
                val t = c["createdAt"].asString().replace("T", " ").take(16)
                println("[$t] ${c["author"].asString()}: " + yangzhou.markdown.MarkdownPlainText.render(c["body"].asString()))
            }
        }

        "items label" -> {
            // MIANYANG-75:给 YPJ 票打 label(如 mt:human 定手测分档);服务端 PUT /api/items/{id}/labels 全量覆写
            val itemId = resolveItemId(api, rest.getOrNull(0) ?: error("缺少 item ID(支持 YPJ-58 或 UUID)"))
            val tags = rest.drop(1).filter { it.isNotBlank() }
            if (tags.isEmpty()) error("缺少 label(可多个,空格分隔):yz items label YPJ-58 mt:human")
            api.json("PUT", "/api/items/$itemId/labels", mapOf("labels" to tags))
            println("已打 label:${tags.joinToString(", ")}")
        }

        "items open" -> {
            val itemId = resolveItemId(api, rest.getOrNull(0) ?: error("缺少 item ID(如 YPJ-58)"))
            val body = api.json("GET", "/api/items/$itemId")
            val key = body["number"].asString().substringBefore('-')
            val url = "${webBase(api.requireSession().server, flags)}/p/$key/i/$itemId"
            // headless/无桌面环境不打断:URL 本身就是 CLI 的一等输出,打印由人接手(spec 0176)
            val opened =
                runCatching {
                    if (!java.awt.Desktop.isDesktopSupported()) return@runCatching false
                    val d = java.awt.Desktop.getDesktop()
                    if (!d.isSupported(java.awt.Desktop.Action.BROWSE)) return@runCatching false
                    d.browse(URI(url))
                    true
                }.getOrDefault(false)
            println(if (opened) "已打开浏览器:$url" else "无法自动打开浏览器,请手动打开:$url")
        }

        "items comment" -> {
            val ref = rest.getOrNull(0) ?: error("缺少 item ID(支持 YPJ-58 或 UUID)")
            val text = rest.drop(1).joinToString(" ").trim()
            if (text.isEmpty()) error("缺少评论文本")
            val itemId = resolveItemId(api, ref)
            api.json("POST", "/api/items/$itemId/comments", mapOf("body" to text))
            val preview = if (text.length > 24) text.take(24) + "…" else text
            println("已评论 $ref:$preview")
        }

        "sprints create" -> {
            val key = rest.getOrNull(0) ?: error("缺少项目 KEY")
            val name = rest.drop(1).joinToString(" ").trim()
            if (name.isEmpty()) error("缺少 sprint 名称")
            // spec 0315(YPJ-464):主题与容量随建组携带(也可留空到开跑)
            val payload = mutableMapOf<String, Any?>("typeKey" to level1TypeKey(api, key), "name" to name)
            flags["theme"]?.let { payload["theme"] = it }
            flags["capacity"]?.let { raw ->
                val (value, unit) = parseCapacity(raw)
                payload["capacityValue"] = value
                payload["capacityUnit"] = unit
            }
            val body = api.json("POST", "/api/projects/$key/groups", payload)
            println("已建 sprint:${body["name"].asString()}(${body["status"].asString()})")
        }

        "sprints move" -> {
            val key = rest.getOrNull(0) ?: error("缺少项目 KEY")
            val ref = rest.getOrNull(1) ?: error("缺少 sprint 引用(名称或 UUID)")
            val status = rest.getOrNull(2) ?: error("缺少目标状态(planned/active/completed)")
            if (status !in setOf("planned", "active", "completed")) error("状态只能是 planned/active/completed")
            val groupId = resolveSprintId(api, key, ref)
            // spec 0097 S2 + 0108:状态变更走动作端点,函数按当前态+目标态选(completed→active=reopen)
            val current = api.json("GET", "/api/projects/$key/groups/$groupId")["status"].asString()
            val function = when (status) {
                "planned" -> "backward"
                "active" -> if (current == "completed") "reopen" else "start"
                "completed" -> "complete"
                else -> error("目标状态只能是 planned/active/completed")
            }
            val body = api.json("POST", "/api/projects/$key/groups/$groupId/actions/$function", mapOf<String, Any?>())
            println("已迁移 sprint ${body["name"].asString()} → ${body["status"].asString()}")
        }

        "items assign" -> {
            val itemId = resolveItemId(api, rest.getOrNull(0) ?: error("缺少 item ID(支持 YPJ-58 或 UUID)"))
            val ref = rest.getOrNull(1) ?: error("缺少 sprint 引用(sprint 名/UUID/backlog)")
            val item = api.json("GET", "/api/items/$itemId")
            val ikey = item["number"].asString().substringBefore("-")
            val sprintId: String? =
                if (ref.equals("backlog", ignoreCase = true)) {
                    null
                } else {
                    resolveSprintId(api, ikey, ref)
                }
            val body = api.json("PUT", "/api/items/$itemId/group-membership", mapOf("groupId" to sprintId, "groupType" to level1TypeKey(api, ikey)))
            val sprintName = body["sprintName"]?.takeUnless { it.isNull }?.asString()
            println(if (sprintName == null) "已移出 sprint:${body["number"].asString()}" else "已指派:${body["number"].asString()} → $sprintName")
        }

        "items schedule" -> {
            // YPJ-208(spec 0138):排期——start 必填,due 可选;date-only 由后端按工作日界默认填充
            val itemId = resolveItemId(api, rest.getOrNull(0) ?: error("缺少 item ID(支持 YPJ-58 或 UUID)"))
            val start = rest.getOrNull(1) ?: error("缺少开始时间(yyyy-MM-dd 或 yyyy-MM-dd'T'HH:mm)")
            val body = api.json(
                "PATCH", "/api/items/$itemId",
                buildMap {
                    put("startDate", start)
                    flags["due"]?.let { put("dueDate", it) }
                },
            )
            println("已排期:${body["number"].asString()} ${body["startDate"].asString()} ~ ${body["dueDate"].asString()}")
        }

        "items boardorder" -> {
            // YPJ-273(spec 0170):列内排序到目标序号,拔出插入语义;复用 move 端点(spec 0166 §3.1),不新增 REST
            val itemId = resolveItemId(api, rest.getOrNull(0) ?: error("缺少 item ID(支持 YPJ-58 或 UUID)"))
            val target = rest.getOrNull(1)?.toIntOrNull()
                ?: error("缺少/非法目标序号(1-based 整数)")
            require(target >= 1) { "目标序号须 ≥ 1" }
            val item = api.json("GET", "/api/items/$itemId")
            val snap = boardorderPlace(api, itemId, target)
            if (flags.containsKey("json")) return printRaw(snap.toString())
            println("已排序:${item["number"].asString()} → 第 $target 位(列 ${snap["ordered"].size()} 项)")
        }

        "items boardorder-apply" -> {
            // YPJ-279(spec 0169):整列重排——参数顺序即目标顺序,单次调 apply 端点(宽容:重复后序覆盖/无效忽略/跨列合法)
            val refs = rest.filterNotNull().ifEmpty { error("缺少目标顺序的 item 列表(按目标顺序罗列 KEY-N,空格分隔)") }
            val ids = refs.map { resolveItemId(api, it) }
            val key = api.json("GET", "/api/items/${ids.first()}")["number"].asString().substringBefore("-")
            val body = api.json("POST", "/api/projects/$key/board-order/apply", mapOf("itemIds" to ids))
            if (flags.containsKey("json")) return printRaw(body.toString())
            fun arr(p: String): List<String> = buildList { body["report"][p].forEach { add(it.asString()) } }
            val applied = arr("applied")
            val ignored = arr("ignored")
            val deduped = arr("deduped")
            applied.forEachIndexed { i, n -> println("${i + 1}. $n") }
            if (ignored.isNotEmpty()) println("忽略(无效/未上板):${ignored.joinToString(", ")}")
            if (deduped.isNotEmpty()) println("重复(后序覆盖):${deduped.joinToString(", ")}")
            println("最终顺序:${applied.joinToString(" → ")}")
        }

        "items move" -> {
            val itemId = resolveItemId(api, rest.getOrNull(0) ?: error("缺少 item ID(支持 YPJ-58 或 UUID)"))
            val statusName = rest.getOrNull(1) ?: error("缺少目标状态名")
            // YPJ-274(spec 0167):关闭理由随转终态;spec 0425(YPJ-663):--note 也允许搭配 done(后端同步落 closeNote)
            val reason = flags["reason"]
            val note = flags["note"]
            require(reason == null || reason in CLOSE_REASONS) { "--reason 须为 ${CLOSE_REASONS.joinToString("/")}" }
            require(note == null || reason != null) { "--note 需搭配 --reason" }
            // 状态名 → statusId:从 item 所属项目取状态表
            val item = api.json("GET", "/api/items/$itemId")
            val project = api.json("GET", "/api/projects/${item["number"].asString().substringBefore("-")}")
            val statusId =
                project["statuses"]
                    .firstOrNull { it["name"].asString().equals(statusName, ignoreCase = true) }
                    ?.get("statusId")?.asString()
                    ?: error("项目无此状态:$statusName(可用:${project["statuses"].joinToString("/") { s -> s["name"].asString() }})")
            // YPJ-542(spec 0322):move QA 双前置守卫(清单可解析 + 远端 sha==本地 HEAD);拒绝则不调 PATCH
            if (statusName.equals("QA", ignoreCase = true)) {
                val problems = qaGuardProblems(api, item)
                if (problems.isNotEmpty()) {
                    if (flags.containsKey("force")) {
                        println("--force 跳过守卫:${problems.joinToString("; ")}")
                    } else {
                        System.err.println("move QA 被守卫拦截:")
                        problems.forEach { System.err.println("  - $it") }
                        kotlin.system.exitProcess(2)
                    }
                }
            }
            val body =
                api.json(
                    "PATCH", "/api/items/$itemId",
                    buildMap {
                        put("statusItemId", statusId)
                        reason?.let { put("closeReason", it) }
                        note?.let { put("closeNote", it) }
                    },
                )
            val reasonText = body["closeReason"]?.takeUnless { it.isNull }?.asString()?.let { CLOSE_REASON_LABELS[it] ?: it }
            println("已迁移:${body["number"].asString()} → ${body["status"].asString()}${reasonText?.let { "($it)" } ?: ""}")
            // 源状态要求理由而未给:不拦(已记 done),提示用 --reason 指定(ItemDto 无 statusItemId,按状态名匹配)
            val sourceRequires = project["statuses"].firstOrNull { it["name"].asString() == item["status"].asString() }?.get("requireCloseReason")?.asString()
            if (reason == null && sourceRequires == "true") System.err.println("提示:源状态要求关闭理由,已记「完成」;用 --reason 指定")
        }

        "items branch" -> {
            val itemId = resolveItemId(api, rest.getOrNull(0) ?: error("缺少 item ID(支持 YPJ-58 或 UUID)"))
            val name = rest.getOrNull(1) ?: error("缺少分支名,如 cwjiang/YPJ-27-yz-wrapper")
            val args = parseBranchArgs(flags)
            val base = args.base
            val alsoItems = args.alsoItems

            // YPJ-541(spec 0321):已在同名分支 → 幂等直接返回(先于远端创建,免撞重名错误)
            val curBranch = ProcessBuilder("git", "branch", "--show-current").redirectErrorStream(true).start().inputStream.bufferedReader().readText().trim()
            if (curBranch == name) {
                println("已在 $name,跳过(幂等)")
                return Unit
            }

            val item = api.json("GET", "/api/items/$itemId")
            val projectKey = item["number"].asString().substringBefore("-")
            val repos = api.json("GET", "/api/projects/$projectKey/repos")
            val repoId = repos[0]?.get("repoId")?.asString()
                ?: error("项目未挂载仓库(先在 web 或 API 挂 repo)")
            val body = api.json("POST", "/api/items/$itemId/branches", mapOf("repoId" to repoId, "baseBranch" to base, "name" to name))
            val created = body["created"]?.takeUnless { it.isNull }?.asBoolean() ?: true
            val label = if (created) "分支已建" else "分支已存在(幂等)"
            println("$label:${body["branch"].asString()}(${body["repo"].asString()})")
            if (args.noSwitch) {
                println("跳过本地切换(--no-switch):${body["branch"].asString()}")
            } else {
                checkoutLocalBranch(body["branch"].asString())
            }
            for (extra in alsoItems) {
                val extraId = resolveItemId(api, extra)
                try {
                    api.json("POST", "/api/items/$extraId/git-refs", mapOf("repo" to body["repo"].asString(), "ref" to body["branch"].asString()))
                    println("已补挂:$extra")
                } catch (e: Exception) {
                    println("补挂失败:$extra(${e.message})")
                }
            }
        }

        "caps set" -> {
            val attr = rest.getOrNull(0) ?: error("缺少属性名")
            val level = rest.getOrNull(1)?.let {
                it.toIntOrNull()?.takeIf { l -> l in 1..4 } ?: error("等级只能是 1-4 或不填(未评级)")
            }
            val body = api.json("PUT", "/api/capabilities", mapOf("attribute" to attr, "level" to level))
            val lvl = body["level"]
            println("已设置:$attr = ${if (lvl.isNull) "未评级" else lvl.asInt()}")
        }

        "caps rm" -> {
            val attr = rest.getOrNull(0) ?: error("缺少属性名")
            api.json("DELETE", "/api/capabilities/$attr")
            println("已移除:$attr")
        }

        "caps list" -> {
            val body = api.json("GET", "/api/capabilities")
            if (flags.containsKey("json")) return printRaw(body.toString())
            if (body.size() == 0) return println("(无能力)")
            println("属性     等级")
            body.forEach {
                val lvl = it["level"]
                println("%-8s %s".format(it["attribute"].asString(), if (lvl.isNull) "未评级" else lvl.asInt()))
            }
        }

        else -> {
            usage()
            error("未知命令:" + noun + " " + verb)
        }
    }
}

/** 成员名 → memberId(显示名精确匹配)。 */
private fun memberIdByDisplayName(api: ApiClient, name: String): String? {
    var found: String? = null
    api.json("GET", "/api/members").forEach { m ->
        if (m["displayName"].asString() == name) found = m["memberId"].asString()
    }
    return found
}

/** YPJ-186(spec 0128):--estimate 解析——5h/2d/1w(数字+单位后缀,大小写不敏感)或项目刻度 key/label。 */
/** spec 0315(YPJ-464):容量解析——仅 hour/day(`120h` / `5d` 或 `120hour`/`5day`)。 */
private fun parseCapacity(raw: String): Pair<Double, String> {
    val m = Regex("^([0-9]+(?:\\.[0-9]+)?)(h|d|hour|day)$", RegexOption.IGNORE_CASE).find(raw.trim())
        ?: error("容量格式应为 120h / 5d,得到:$raw")
    val unit = if (m.groupValues[2].lowercase().startsWith("h")) "hour" else "day"
    return m.groupValues[1].toDouble() to unit
}

private fun resolveEstimate(api: ApiClient, key: String, raw: String): Pair<Double, String> {
    val m = Regex("^([0-9]+(?:\\.[0-9]+)?)([hdw])$", RegexOption.IGNORE_CASE).find(raw.trim())
    if (m != null) {
        val unit = when (m.groupValues[2].lowercase()) {
            "h" -> "hour"
            "d" -> "day"
            else -> "week"
        }
        return m.groupValues[1].toDouble() to unit
    }
    api.json("GET", "/api/projects/$key")["estimateScales"]?.forEach { s ->
        if (s["key"].asString() == raw || s["label"].asString() == raw) {
            return s["value"].asDouble() to s["unit"].asString()
        }
    }
    error("无法解析预估:$raw(支持 5h/2d/1w 或项目刻度 key/label)")
}

/** YPJ-186(spec 0128):预估显示文本(数值去尾零+中文单位)。 */
private fun estimateLabel(value: Double, unit: String): String = "${if (value == value.toLong().toDouble()) value.toLong() else value}${mapOf("hour" to "小时", "day" to "天", "week" to "周")[unit] ?: unit}"

/** --sprint 引用:UUID 直过;否则按项目 sprint 名称精确匹配(0/多匹配报错列候选)。 */
private fun resolveSprintId(api: ApiClient, key: String, ref: String): String {
    if (Regex("^[0-9a-fA-F]{8}-[0-9a-fA-F]{4}-[0-9a-fA-F]{4}-[0-9a-fA-F]{4}-[0-9a-fA-F]{12}$").matches(ref)) return ref
    val sprints = api.json("GET", "/api/projects/$key/groups?type=" + level1TypeKey(api, key))
    val names = sprints.joinToString("/") { it["name"].asString() }
    val hits = sprints.filter { it["name"].asString() == ref }
    if (hits.size == 1) return hits[0]["groupId"].asString()
    if (hits.isEmpty()) error("项目 $key 无名为「$ref」的 sprint(可用:$names)")
    error("sprint 名「$ref」不唯一,请用 UUID:${hits.joinToString("/") { it["groupId"].asString() }}")
}

/** 项目 level-1 类型 key(spec 0100 切片B 唯一口径);无 level-1 报错引导配置。 */
private fun level1TypeKey(api: ApiClient, key: String): String {
    val types = api.json("GET", "/api/projects/$key/group-types")
    val hit = types.firstOrNull { !it["level"].isNull && !it["level"].isMissingNode && it["level"].asInt() == 1 }
    return hit?.get("typeKey")?.asString() ?: error("项目 $key 未配置 level-1 组类型(Web 类型管理加 level)")
}

/** YPJ-668(spec 0430):items branch 选项来自全局 flags（`--x` 被 run() 先剥走，rest 里永远看不到）。--no-switch 只建远端 + 写 gitRefs，不动当前目录。 */
internal data class BranchArgs(
    val base: String = "main",
    val alsoItems: List<String> = emptyList(),
    val noSwitch: Boolean = false,
)

internal fun parseBranchArgs(flags: Map<String, String>): BranchArgs = BranchArgs(
    base = flags["base"]?.takeIf { it.isNotEmpty() } ?: "main",
    alsoItems = flags["items"]?.split(',', '、')?.map { it.trim() }?.filter { it.isNotEmpty() } ?: emptyList(),
    noSwitch = flags.containsKey("no-switch"),
)

/** YPJ-541(spec 0321):items branch 建完远端后,当前克隆自动 fetch+switch 跟踪。失败/脏区只降级为提示,不影响命令主责(远端分支已建)。 */
private fun checkoutLocalBranch(branch: String) {
    fun git(vararg args: String): Pair<Int, String> {
        val p = ProcessBuilder("git", *args).redirectErrorStream(true).start()
        val out = p.inputStream.bufferedReader().readText()
        p.waitFor()
        return p.exitValue() to out.trim()
    }
    val (cur, curOut) = git("branch", "--show-current")
    if (cur == 0 && curOut == branch) {
        println("已在 $branch,跳过切换")
        return
    }
    val dirty = git("status", "--porcelain")
    if (dirty.first == 0 && dirty.second.isNotEmpty()) {
        println("已建分支 $branch,工作区脏未切换;请手动:git fetch origin $branch && git switch $branch")
        return
    }
    val fetch = git("fetch", "origin", branch)
    if (fetch.first != 0) {
        println("警告:git fetch 失败(当前目录可能不在仓库),请手动:git fetch origin $branch && git switch $branch")
        return
    }
    val sw = git("switch", "--track", "origin/$branch")
    if (sw.first == 0) {
        println("已切到 $branch")
    } else {
        println("警告:git switch 失败:${sw.second.takeLines(2)};请手动:git switch $branch")
    }
}

private fun String.takeLines(n: Int) = lineSequence().take(n).joinToString("; ")

/** KEY-N(如 CHE-1)→ itemId;直接给 UUID 也认。 */
/**
 * YPJ-542(spec 0322):move QA 前置守卫,返回问题清单(空 = 放行)。
 * 规则与 Runner checklist.mjs 等价(真相源在 Runner;改规则两边同票同步)。
 */
private fun qaGuardProblems(api: ApiClient, item: tools.jackson.databind.JsonNode): List<String> {
    val problems = mutableListOf<String>()
    val desc = item["description"]?.takeUnless { it.isNull }?.asString() ?: ""
    val lines = desc.lines()
    val sectionStart = lines.indexOfFirst { it.trim().equals("## 验证清单", ignoreCase = true) }
    if (sectionStart < 0) {
        // 段落不存在 = 纯文档票:放行(G1),提醒不拦截
        System.err.println("提示:无 ## 验证清单 段,按纯文档票放行")
        return problems
    }
    val section = lines.drop(sectionStart + 1).takeWhile { !it.trim().startsWith("## ") }
    val unknown = mutableListOf<String>()
    for (line in section) {
        val t = line.trim().removePrefix("- [ ]").trim()
        if (t.isEmpty()) continue
        // e2e 行只认整行 all 或裸路径;任何括号/空格都会被 Runner 当过滤正则 → 0 执行(A113),一律 unknown
        val ok =
            t == "e2e:all" ||
                t.startsWith("api.http:") ||
                t.startsWith("manual test:") ||
                Regex("^e2e:web/e2e/[A-Za-z0-9._/-]+\\.spec\\.ts$").matches(t)
        if (!ok) unknown.add(t)
    }
    if (unknown.isNotEmpty()) problems.add("清单含不可解析行:${unknown.joinToString("; ")}")
    // G3:远端分支 sha == 本地 HEAD
    val branch = item["gitRefs"]?.firstOrNull { it["kind"].asString() == "branch" }?.get("ref")?.asString()
    if (branch == null) {
        problems.add("票无 branch gitRef(须用 yz items branch 建分支)")
    } else {
        fun git(vararg args: String): String {
            val p = ProcessBuilder("git", *args).redirectErrorStream(true).start()
            val out = p.inputStream.bufferedReader().readText().trim()
            p.waitFor()
            return out
        }
        val head = git("rev-parse", "HEAD")
        val remote = git("ls-remote", "origin", branch).substringBefore("\t")
        if (remote.isEmpty() || !head.startsWith(remote)) {
            problems.add("远端 origin/$branch != 本地 HEAD($remote != $head);先 commit + push")
        }
    }
    return problems
}

/** 票号/UUID → itemId(attachments 等命令共用,故 internal)。 */
internal fun resolveItemId(api: ApiClient, ref: String): String {
    // YPJ-543(spec 0328):纯 UUID(8-4-4-4-12)直接透传,别当 KEY-N 解析
    if (Regex("^[0-9a-fA-F]{8}-[0-9a-fA-F]{4}-[0-9a-fA-F]{4}-[0-9a-fA-F]{4}-[0-9a-fA-F]{12}$").matches(ref)) return ref
    if (ref.contains('-') && !ref.contains(' ')) {
        val key = ref.substringBefore('-')
        runCatching {
            val items = api.json("GET", "/api/projects/$key/items")
            items.forEach { if (it["number"].asString() == ref) return it["itemId"].asString() }
        }
    }
    error("找不到 item:$ref")
}

/** items open 的 web 基址(spec 0176):--web 优先;否则按 profile 端口约定推导(8080→3000、8081→3001);推导不出 fail-fast 引导 --web。internal 供 WebUrlTest 直测(同 boardorderMoves 惯例)。 */
internal fun webBase(
    server: String,
    flags: Map<String, String>,
): String {
    flags["web"]?.let { return it.trimEnd('/') }
    val uri = runCatching { URI(server) }.getOrNull() ?: error("API 地址无法解析:$server(用 --web <URL> 指定 web 地址)")
    val webPort =
        mapOf(8080 to 3000, 8081 to 3001)[uri.port]
            ?: error("无法从 API 地址推导 web 地址($server);用 --web <URL> 显式指定")
    return "http://${uri.host ?: "localhost"}:$webPort"
}

private fun feasibility(api: ApiClient, key: String?, flags: Map<String, String>) {
    if (key == null) error("缺少项目 KEY")
    val itemId = flags["item"]
    if (itemId != null) {
        val body = api.json("GET", "/api/items/$itemId/feasibility")
        if (flags.containsKey("json")) return printRaw(body.toString())
        return printItemFeasibility(body)
    }
    val body = api.json("GET", "/api/projects/$key/feasibility")
    if (flags.containsKey("json")) return printRaw(body.toString())
    val signalZh = mapOf("GREEN" to "✔ 全满足", "YELLOW" to "△ 有差距", "RED" to "✗ 有缺门")
    println("项目 $key → ${signalZh[body["signal"].asString()]}(缺门${body["missingCount"].asInt()} · 总差距${body["totalDelta"].asInt()}级)")
    body["items"].forEach { printItemFeasibility(it) }
}

private fun printItemFeasibility(item: tools.jackson.databind.JsonNode) {
    val signal = when (item["signal"].asString()) {
        "GREEN" -> "[绿]"
        "YELLOW" -> "[黄]"
        else -> "[红]"
    }
    println("%-8s %-24s %s".format(item["number"].asString(), item["title"].asString(), signal))
    item["verdicts"].forEach { v ->
        val attr = v["attribute"].asString()
        val line = when (v["kind"].asString()) {
            "satisfied" -> "    ✓ 满足($attr)"
            "surplus" -> "    ✓ 有余($attr)"
            "gap" -> "    △ 差 ${v["delta"].asInt()} 级($attr:需≥${v["required"].asInt()},有 ${v["actual"].asInt()})"
            "unrated" -> "    △ 有但未评级($attr,需≥${v["required"].asInt()})——差距未知"
            else -> "    ✗ 缺能力($attr)"
        }
        println(line)
    }
}

private fun printJson(body: tools.jackson.databind.JsonNode, flags: Map<String, String>) {
    if (flags.containsKey("json")) println(body.toString())
}

private fun printRaw(json: String) = println(json)

/** YPJ-273:从 current 位到 target 位的相邻交换序列(1-based;探测撤回后的净步进;不可含末次"取快照"调用——move 每次都真交换) */
internal fun boardorderMoves(current: Int, target: Int): List<String> = buildList {
    repeat(current - target) { add("up") }
    repeat(target - current) { add("down") }
}

/** YPJ-279(spec 0169):把 item 定位到看板目标序号(1-based);返回最终 ordered 快照。逻辑平移自 YPJ-273(spec 0170)的 boardorder 分支 */
private fun boardorderPlace(api: ApiClient, itemId: String, target: Int): JsonNode {
    val item = api.json("GET", "/api/items/$itemId")
    val key = item["number"].asString().substringBefore("-")
    fun move(dir: String) = api.json("POST", "/api/projects/$key/board-order/move", mapOf("itemId" to itemId, "dir" to dir))

    // 探测位次:up 在列首是无操作;否则交换已发生,用 down 精确撤回(swap 对称)
    val probe = move("up")
    val ordered = mutableListOf<String>()
    probe["ordered"].forEach { ordered.add(it["itemId"].asString()) }
    val columnSize = ordered.size
    val idx = ordered.indexOf(itemId)
    require(idx >= 0) {
        "${item["number"].asString()} 不在看板列(未挂 active sprint 或未上看板);请先 items assign / 上看板再排序"
    } // A49 后续:不在列的票会静默"成功"(idx=-1 被当第 1 位),必须拦截
    val current = if (idx == 0) 1 else idx + 2
    // 撤回响应即原位快照;current==target 时零步进,直接用
    var snap = if (idx != 0) move("down") else probe
    if (target > columnSize) error("目标序号 $target 超出列长 $columnSize")
    // 步进到目标位:最后一次响应即最终 ordered(不可再补 move——每次调用都真交换,曾致 target≥2 多走一位)
    for (dir in boardorderMoves(current, target)) snap = move(dir)
    return snap
}
