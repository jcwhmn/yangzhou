package yangzhou.api.security

import org.springframework.asm.ClassReader
import org.springframework.asm.ClassVisitor
import org.springframework.asm.MethodVisitor
import org.springframework.asm.Opcodes
import org.springframework.asm.Type
import org.springframework.beans.factory.config.BeanDefinition
import org.springframework.context.annotation.ClassPathScanningCandidateComponentProvider
import org.springframework.core.annotation.AnnotatedElementUtils
import org.springframework.web.bind.annotation.RequestMapping
import yangzhou.api.business.github.GithubConfigController
import yangzhou.api.business.invite.InviteService
import yangzhou.api.guard.LoginOnly
import java.lang.reflect.Method
import kotlin.test.Test
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/**
 * YPJ-452(spec 0284 §3.8):端点守卫架构测试,防回归的最后防线。
 *
 * 守卫分散在 controller/service 两层(445/446 逐端点补齐),新切片容易漏;本测试:
 * 1. classpath 扫描全部 @RestController/@Controller 类的 @*Mapping 方法(handler 全集;不起 Spring
 *    context,免 Docker 即随 gradle check 跑——与 RequestMappingHandlerMapping 的注册面等价,
 *    仓内无条件注册形态);
 * 2. 白名单直接复用 [SecurityConfig.permitAllPaths](单一真相源;单测 = test profile 语义);
 * 3. 其余端点用 spring-core 内嵌 ASM 从字节码递归追 guard 调用链(controller 到 service,深度 ≤4):
 *    仓内惯例守卫在 controller 方法内(如 GithubConfigController#tokenStatus)或 service 方法开头
 *    (442/445「service 缝」,如 InviteService#create);
 * 4. 失败输出未守卫端点清单(票面验收)。
 *
 * 已知限制:guard 藏在 lambda/闭包内不追踪(invokeDynamic 不落普通调用表)——仓内惯例守卫在
 * 方法开头,若未来出现该形态,请先提回方法开头。
 */
class EndpointGuardArchTest {
    private val guardOwners =
        setOf("yangzhou/api/guard/ProjectGuard", "yangzhou/api/guard/AdminGuard")

    private companion object {
        const val MAX_DEPTH = 4
    }

    private fun controllers(): List<Class<*>> {
        val scanner =
            ClassPathScanningCandidateComponentProvider(false).apply {
                addIncludeFilter { _, _ -> true }
            }
        return scanner
            .findCandidateComponents("yangzhou.api")
            .map { it: BeanDefinition -> Class.forName(it.beanClassName!!, false, this::class.java.classLoader) }
            .filter { it.isAnnotationPresent(RequestMapping::class.java) || it.declaredMethods.any(::isHandler) }
    }

    private fun isHandler(m: Method): Boolean = AnnotatedElementUtils.hasAnnotation(m, RequestMapping::class.java)

    /** 类级 @RequestMapping("/api") + 方法级路径拼全路径。 */
    private fun fullPaths(
        cls: Class<*>,
        m: Method,
    ): List<String> {
        val base =
            AnnotatedElementUtils.findMergedAnnotation(cls, RequestMapping::class.java)?.let { rm ->
                (if (rm.path.isNotEmpty()) rm.path else rm.value).singleOrNull()
            } ?: ""
        val merged = AnnotatedElementUtils.findMergedAnnotation(m, RequestMapping::class.java) ?: return emptyList()
        val segs = if (merged.path.isNotEmpty()) merged.path else merged.value
        return segs.map { seg ->
            if (base.isEmpty()) seg else (base.trimEnd('/') + "/" + seg.trimStart('/')).trimEnd('/')
        }
    }

    /** 白名单匹配:字面量相等,或以双星通配结尾时的前缀匹配(白清单里只有这两形态)。 */
    private fun matchWhitelist(
        pattern: String,
        path: String,
    ): Boolean = pattern == path || (pattern.endsWith("/**") && path.startsWith(pattern.removeSuffix("**")))

    @Test
    fun `所有非白名单端点必须可追溯到守卫`() {
        val whitelist = SecurityConfig.permitAllPaths(docsPublic = true)
        val unguarded = mutableListOf<String>()
        for (cls in controllers()) {
            for (m in cls.declaredMethods.filter(::isHandler)) {
                val paths = fullPaths(cls, m)
                if (paths.any { p -> whitelist.any { w -> matchWhitelist(w, p) } }) continue
                if (!hasGuard(cls, m) && !m.isAnnotationPresent(LoginOnly::class.java)) unguarded += "${cls.simpleName}#${m.name} $paths"
            }
        }
        assertTrue(unguarded.isEmpty(), "未守卫端点清单:\n" + unguarded.joinToString("\n"))
    }

    // ---------- ASM 递归守卫追踪 ----------

    private fun classBytes(cls: Class<*>): ByteArray? = cls.classLoader.getResourceAsStream(cls.name.replace('.', '/') + ".class")?.readBytes()

    /** 方法体的一跳调用 (owner 内部名, name, desc)。 */
    private fun callsOf(
        cls: Class<*>,
        name: String,
        desc: String,
    ): List<Triple<String, String, String>> {
        val bytes = classBytes(cls) ?: return emptyList()
        val calls = mutableListOf<Triple<String, String, String>>()
        ClassReader(bytes).accept(
            object : ClassVisitor(Opcodes.ASM9) {
                override fun visitMethod(
                    acc: Int,
                    vn: String,
                    vd: String,
                    sig: String?,
                    ex: Array<out String>?,
                ): MethodVisitor? {
                    if (vn != name || vd != desc) return null
                    return object : MethodVisitor(Opcodes.ASM9) {
                        override fun visitMethodInsn(
                            op: Int,
                            owner: String,
                            mn: String,
                            md: String,
                            itf: Boolean,
                        ) {
                            calls += Triple(owner, mn, md)
                        }
                    }
                }
            },
            0,
        )
        return calls
    }

    /** 守卫三形态(仓内惯例):角色/项目守卫、登录身份、工作区上下文(均要求已认证)。 */
    private fun isGuardCall(
        owner: String,
        name: String,
    ): Boolean = (owner in guardOwners && name.startsWith("require")) ||
        (owner.endsWith("/MemberService") && name == "current") ||
        (owner.endsWith("/WorkspaceService") && name == "required")

    private fun hasGuard(
        cls: Class<*>,
        m: Method,
    ): Boolean = search(cls, m.name, Type.getMethodDescriptor(m), 0, mutableSetOf())

    private fun search(
        cls: Class<*>,
        name: String,
        desc: String,
        depth: Int,
        visited: MutableSet<String>,
    ): Boolean {
        val key = "${cls.name}:$name:$desc"
        if (!visited.add(key)) return false
        if (depth > MAX_DEPTH) return false
        for ((owner, mn, md) in callsOf(cls, name, desc)) {
            if (isGuardCall(owner, mn)) return true
            if (owner.startsWith("yangzhou/api/")) {
                val target =
                    runCatching { Class.forName(owner.replace('/', '.'), false, cls.classLoader) }.getOrNull()
                        ?: continue
                if (search(target, mn, md, depth + 1, visited)) return true
            }
        }
        return false
    }

    // ---------- 判定器灵敏度自测:等价于「故意去掉 guard 时测试红」的能力自检 ----------

    /** 无守卫假 handler(不注册进 Spring,仅字节码目标)。 */
    @RequestMapping("/api/__arch_probe")
    class ProbeController {
        fun probe(): String = "no guard"
    }

    @Test
    fun `判定器灵敏度——直调 guard 判 true(controller 直调形态)`() {
        val cls = GithubConfigController::class.java
        assertTrue(hasGuard(cls, cls.methods.first { it.name == "tokenStatus" }))
    }

    @Test
    fun `判定器灵敏度——service 缝形态判 true(service 方法开头 guard)`() {
        val cls = InviteService::class.java
        assertTrue(hasGuard(cls, cls.methods.first { it.name == "create" }))
    }

    @Test
    fun `判定器灵敏度——无守卫方法判 false(去掉 guard 时架构测试即红的能力来源)`() {
        val cls = ProbeController::class.java
        assertFalse(hasGuard(cls, cls.methods.first { it.name == "probe" }))
    }
}
