package yangzhou.api.config

/**
 * Slash 内置命令关键字/别名保留集(spec 0392,YPJ-647):自定义模板不得占用。
 * 须与前端 CommandRegistry(planning §6.2/§6.3)同源同步——注册表随 YPJ-628 落地,
 * 届时清单若有增删必须回改此处;比较为小写不敏感,存这里前先归一化小写。
 */
object SlashReservedAliases {
    val ALIASES: Set<String> =
        setOf(
            "heading", "h1", "h2", "h3",
            "bullet", "ul", "ol", "numbered", "list",
            "task", "todo", "tasklist", "task-list", "checklist",
            "link", "quote", "blockquote", "divider", "hr", "code", "codeblock",
            "item", "issue", "ref",
        )
}
