package yangzhou.cli

import tools.jackson.databind.JsonNode
import tools.jackson.databind.ObjectMapper
import tools.jackson.module.kotlin.jacksonObjectMapper
import java.io.File
import java.net.URI
import java.net.http.HttpClient
import java.net.http.HttpRequest
import java.net.http.HttpResponse

/** YPJ-370(spec 0240 §8):401 文案(单测直测);被顶掉与普通失效分开说法,两句都带重登指引。 */
internal fun unauthorizedMessage(
    server: String,
    code: String?,
): String = if (code == "SESSION_REPLACED") {
    "会话已在别处登录,本地会话已作废;请重新 yz login --server $server"
} else {
    "会话已失效或不存在;请重新 yz login --server $server"
}

/** 会话存取(每 server 一份);Session 数据类在同包 SessionStore.kt。 */
class ApiClient private constructor(
    private val http: HttpClient,
    private val mapper: ObjectMapper,
    private var session: Session?,
    /** YPJ-671(spec 0433):本命令显式指定的 server(null = 跟随全局当前值);只用于取会话与报错文案,不写 current。 */
    private val server: String? = null,
) {
    companion object {
        private val mapper = jacksonObjectMapper()
        private val store = SessionStore.default()

        /** 会话目录(help 显示用):每 server 一份。 */
        fun sessionsDir(): File = File(File(System.getProperty("user.home")), ".yangzhou/sessions")

        fun loadSession(): Session? = store.loadCurrent()

        /** YPJ-671(spec 0433):server 非空时只取该 server 的已存会话(纯读,不调 setCurrent)。 */
        fun create(
            server: String? = null,
            sessionStore: SessionStore = store,
        ): ApiClient = if (server == null) {
            ApiClient(HttpClient.newHttpClient(), mapper, sessionStore.loadCurrent())
        } else {
            ApiClient(HttpClient.newHttpClient(), mapper, sessionStore.load(server), server)
        }

        /** bootstrap(全新服务器)或 login(已有账号),成功后保存会话。 */
        fun login(
            server: String,
            username: String,
            password: String,
        ): ApiClient {
            val http = HttpClient.newHttpClient()
            val normalized = server.trimEnd('/')

            fun post(path: String): HttpResponse<String> = http.send(
                HttpRequest
                    .newBuilder(URI("$normalized$path"))
                    .header("Content-Type", "application/json")
                    .POST(
                        HttpRequest.BodyPublishers.ofString(
                            // spec 0177 §4.1:yz CLI 恒传 clientType=cli → token ct=cli,TTL 30d(§2.3 D 表)
                            mapper.writeValueAsString(
                                mapOf(
                                    "username" to username,
                                    "password" to password,
                                    "clientType" to "cli",
                                ),
                            ),
                        ),
                    ).build(),
                HttpResponse.BodyHandlers.ofString(),
            )

            val response =
                try {
                    // 存量服务器 bootstrap 带 8 位下限:400(非 409)也要回退 login,否则短密码被卡死(YPJ-68)
                    post("/api/auth/bootstrap").let { r ->
                        if (r.statusCode() == 409 ||
                            r.statusCode() == 400
                        ) {
                            post("/api/auth/login")
                        } else {
                            r
                        }
                    }
                } catch (e: java.io.IOException) {
                    throw IllegalStateException("无法连接 API 服务器:$normalized(确认服务器已启动、端口正确)", e)
                }
            if (response.statusCode() !in 200..299) {
                error("登录失败(${response.statusCode()}):${response.body().take(200)}")
            }
            val token = mapper.readTree(response.body())["token"].asString()
            val session = Session(normalized, token)
            store.save(session)
            return ApiClient(http, mapper, session)
        }
    }

    fun requireSession(): Session = session ?: run {
        val target = server
        error(
            if (target == null) {
                "未登录,先运行:yz login --server <URL> -u <用户名> -p <密码>"
            } else {
                "未登录:$target 无已存会话,先运行:yz login --server $target -u <用户名> -p <密码>"
            },
        )
    }

    private fun request(
        method: String,
        path: String,
        body: Any? = null,
    ): HttpResponse<String> {
        val s = requireSession()
        val builder =
            HttpRequest
                .newBuilder(URI("${s.server}$path"))
                .header("Authorization", "Bearer ${s.token}")
                .header("Content-Type", "application/json")
        when {
            body != null -> builder.method(method, HttpRequest.BodyPublishers.ofString(mapper.writeValueAsString(body)))
            method == "GET" -> builder.GET()
            else -> builder.method(method, HttpRequest.BodyPublishers.noBody())
        }
        return try {
            http.send(builder.build(), HttpResponse.BodyHandlers.ofString())
        } catch (e: java.io.IOException) {
            throw IllegalStateException("无法连接 API 服务器:${s.server}(确认服务器已启动、端口正确)", e)
        }
    }

    /** 返回解析后的 JSON;非 2xx 抛用户可读错误。 */
    fun json(
        method: String,
        path: String,
        body: Any? = null,
    ): JsonNode {
        val response = request(method, path, body)
        if (response.statusCode() !in 200..299) {
            if (response.statusCode() == 401) {
                // YPJ-370(spec 0240 §8):被踢与普通失效可区分,文案给重登指引;不静默重登(会反过来踢掉对方)
                val code = runCatching { mapper.readTree(response.body())["code"].asString() }.getOrNull()
                error("[$method $path] 401:${unauthorizedMessage(requireSession().server, code)}")
            }
            val msg = runCatching { mapper.readTree(response.body())["message"].asString() }.getOrElse { response.body().take(200) }
            error("[$method $path] ${response.statusCode()}:$msg(server=${requireSession().server})")
        }
        return mapper.readTree(response.body())
    }

    fun rawJson(
        method: String,
        path: String,
        body: Any? = null,
    ): String = request(method, path, body).body()

    /** YPJ-466(spec 0397):presigned 直传——对象存储 URL 自带签名,不带 Authorization(带了 rustfs 反而签不过)。 */
    fun putBytes(
        url: String,
        bytes: ByteArray,
        contentType: String,
    ) {
        val response =
            http.send(
                HttpRequest
                    .newBuilder(URI(url))
                    .header("Content-Type", contentType)
                    .PUT(HttpRequest.BodyPublishers.ofByteArray(bytes))
                    .build(),
                HttpResponse.BodyHandlers.ofString(),
            )
        if (response.statusCode() !in 200..299) {
            error("上传存储失败(${response.statusCode()}):${response.body().take(200)}")
        }
    }

    /** YPJ-466(spec 0397):presigned 直取(下载/缩略图同用)。 */
    fun getBytes(url: String): ByteArray {
        val response =
            http.send(
                HttpRequest.newBuilder(URI(url)).GET().build(),
                HttpResponse.BodyHandlers.ofByteArray(),
            )
        if (response.statusCode() !in 200..299) error("下载存储失败(${response.statusCode()}):$url")
        return response.body()
    }
}
