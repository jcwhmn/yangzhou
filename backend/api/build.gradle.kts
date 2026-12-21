import java.time.OffsetDateTime
import java.time.temporal.ChronoUnit
import java.util.Properties

plugins {
    kotlin("jvm")
    kotlin("plugin.spring")
    id("org.springframework.boot")
    id("io.spring.dependency-management")
}

sourceSets {
    create("integrationTest") {
        compileClasspath += sourceSets.main.get().output + sourceSets["test"].output
        runtimeClasspath += sourceSets.main.get().output + sourceSets["test"].output
    }
}

// YPJ-101(spec 0079):构建期把 git 最近 tag 注入 version.txt,无 git/shallow clone 落 dev
val resolveVersion =
    providers
        .exec {
            // 只认 v* 日期 tag(yz-v* 是 CLI 发版 tag,不算应用版本);无则 dev
            commandLine("git", "describe", "--tags", "--abbrev=0", "--match", "v*").isIgnoreExitValue = true
        }.standardOutput.asText
        .map { it.trim().ifEmpty { "dev" } }
        .orElse("dev")

// configuration cache 要求不可捕获脚本引用:配置期固化成 String(每构建一次,成本可忽略)
val appVersion = resolveVersion.get()

tasks.processResources {
    val v = appVersion // 局部化,避免 filesMatching lambda 捕获脚本实例(configuration cache 禁止)
    filesMatching("version.txt") {
        expand("version" to v)
    }
}

// YPJ-601(spec 0359):构建产物自证 commit——jar 内 git-info.properties 与镜像 label 同源于此。
// 无 git / shallow 一律 unknown,构建不失败(同 resolveVersion 风格);values 配置期固化,configuration cache 安全。
val gitCommit =
    providers
        .exec {
            commandLine("git", "rev-parse", "HEAD").isIgnoreExitValue = true
        }.standardOutput.asText
        .map { it.trim().ifEmpty { "unknown" } }
        .orElse("unknown")
val gitCommitSubject =
    providers
        .exec {
            commandLine("git", "log", "-1", "--format=%s").isIgnoreExitValue = true
        }.standardOutput.asText
        .map { it.trim().replace('\n', ' ').take(72).ifEmpty { "unknown" } }
        .orElse("unknown")
val gitDirty =
    providers
        .exec {
            commandLine("git", "status", "--porcelain", "--untracked-files=no").isIgnoreExitValue = true
        }.standardOutput.asText
        .map { if (it.isBlank()) "false" else "true" }
        .orElse("unknown")

val gitInfoDir = layout.buildDirectory.dir("generated/git-info")
val generateGitInfo =
    tasks.register("generateGitInfo") {
        val commit = gitCommit.get()
        val subject = gitCommitSubject.get()
        val dirty = gitDirty.get()
        val outDir = gitInfoDir
        outputs.dir(outDir)
        // builtAt = 构建时刻:必须每次重写,up-to-date 跳过会让它停在第一次构建
        outputs.upToDateWhen { false }
        doLast {
            val props = Properties()
            props.setProperty("commit", commit)
            props.setProperty("commitSubject", subject)
            props.setProperty("builtAt", OffsetDateTime.now().truncatedTo(ChronoUnit.SECONDS).toString())
            props.setProperty("dirty", dirty)
            val f = outDir.get().file("git-info.properties").asFile
            f.parentFile.mkdirs()
            // Properties.store 把非 ASCII 转义成 \\uXXXX:中文 commit subject 才能原样读回
            f.outputStream().use { props.store(it, null) }
        }
    }

sourceSets.main.get().resources.srcDir(gitInfoDir)
tasks.named("processResources") { dependsOn(generateGitInfo) }
val integrationTestImplementation by configurations.getting {
    extendsFrom(configurations.testImplementation.get())
}
val integrationTestRuntimeOnly by configurations.getting {
    extendsFrom(configurations.testRuntimeOnly.get(), configurations.runtimeOnly.get())
}

dependencies {
    implementation(project(":domain"))
    implementation(project(":markdown")) // YPJ-612(spec 0373):内容策略/校验/纯文本
    implementation(project(":persistence"))
    implementation("org.springframework.boot:spring-boot-starter-web")
    implementation("org.springframework.boot:spring-boot-starter-cache") // YPJ-574(spec 0340)
    implementation("com.github.ben-manes.caffeine:caffeine") // 版本走 Boot BOM
    implementation("org.springframework.boot:spring-boot-starter-security")
    implementation("org.springframework.boot:spring-boot-starter-validation")
    // YPJ-430(spec 0346):指标端点,独立管理端口 9090/9091/9092,不经 JWT
    implementation("org.springframework.boot:spring-boot-starter-actuator")
    runtimeOnly("io.micrometer:micrometer-registry-prometheus")
    implementation("tools.jackson.module:jackson-module-kotlin")
    implementation("org.jetbrains.kotlin:kotlin-reflect")
    implementation("org.springframework.boot:spring-boot-flyway")
    runtimeOnly("org.postgresql:postgresql")

    implementation("org.springdoc:springdoc-openapi-starter-webmvc-scalar:3.3.0")
    implementation("org.apache.poi:poi-ooxml:6.0.1")
    implementation("software.amazon.awssdk:s3:2.61.3") {
        exclude(group = "software.amazon.awssdk", module = "apache-client")
        exclude(group = "software.amazon.awssdk", module = "apache5-client")
        exclude(group = "org.apache.httpcomponents.client5", module = "httpclient5")
    }
    implementation("software.amazon.awssdk:url-connection-client:2.61.3")

    implementation("io.jsonwebtoken:jjwt-api:0.13.0")
    runtimeOnly("io.jsonwebtoken:jjwt-impl:0.13.0")
    runtimeOnly("io.jsonwebtoken:jjwt-jackson:0.13.0")

    testImplementation("org.springframework.boot:spring-boot-starter-test")
    testImplementation(kotlin("test"))
    testImplementation("org.testcontainers:postgresql:1.21.4")
    testImplementation("io.mockk:mockk:1.14.13") // YPJ-43:service 单测(mockk 计划 P0)
}

tasks.withType<Test> {
    useJUnitPlatform()
}

tasks.test {
    // YPJ-70: 单测类级并行(无 DB/共享态,安全);fork 数 = 半数核夹 2..4,更多只费 JVM 启动
    maxParallelForks = maxOf(2, minOf(4, Runtime.getRuntime().availableProcessors() / 2))
    // YPJ-100: src/test 已物理二分为纯单元,不再需要 tag 过滤(spec 0078)
    useJUnitPlatform()
    testLogging {
        events("failed")
        exceptionFormat = org.gradle.api.tasks.testing.logging.TestExceptionFormat.FULL
        showStandardStreams = true
    }
}

// fake storage(AttachmentApiTest 等)住在单测侧,integrationTest classpath 复用 test output;
// 目录挂靠不自动产生任务依赖,必须显式先编 test 类,否则 test 产物缺失时集成编译炸(A24,2026-11-19)
tasks.named("compileIntegrationTestKotlin") {
    dependsOn(tasks.named("compileTestKotlin"))
}

val integrationTest by tasks.registering(Test::class) {
    group = "verification"
    description = "Integration tests (Spring Boot + Testcontainers, needs Docker; spec 0014/0078)"
    testClassesDirs = sourceSets["integrationTest"].output.classesDirs
    classpath = sourceSets["integrationTest"].runtimeClasspath
    dependsOn(tasks.named("testClasses"))
    useJUnitPlatform()
    shouldRunAfter(tasks.test)
    // YPJ-430(spec 0346):管理端口用随机口——application-test.yml 的 9092 是给 docker test 实例的,
    // 集成测试若同绑 9092 会与在线的 yz-test-api-1 撞;systemProperty 优先级高于 yml
    systemProperty("management.server.port", "0")
    // 集成串行:共享 Testcontainers 容器 + 清表节奏,不并行
    systemProperty("junit.jupiter.execution.parallel.enabled", "false")
    testLogging {
        events("failed")
        exceptionFormat = org.gradle.api.tasks.testing.logging.TestExceptionFormat.FULL
        showStandardStreams = true
    }
}
