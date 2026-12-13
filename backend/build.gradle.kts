plugins {
    kotlin("jvm") version "2.3.0" apply false
    kotlin("plugin.spring") version "2.3.0" apply false
    id("org.springframework.boot") version "4.0.10" apply false
    id("io.spring.dependency-management") version "1.1.7" apply false
    // YPJ-121:ktlint 格式化,任务 ktlintCheck(挂 check)/ktlintFormat;spec 0088
    id("org.jlleitschuh.gradle.ktlint") version "14.2.0" apply false
}

subprojects {
    apply(plugin = "org.jlleitschuh.gradle.ktlint")
    apply(plugin = "jacoco")

    // YPJ-332(spec 0206):接入 jacoco;阈值门禁见下方 YPJ-336 段
    extensions.configure<org.gradle.testing.jacoco.plugins.JacocoPluginExtension> {
        toolVersion = "0.8.14" // Kotlin 2.3 行号映射需要 0.8.13+(0.8.12 及更早丢分支)
    }
    // 只挂 test(finalizedBy 而非 dependsOn:test 失败也出报告,便于诊断);api 的 integrationTest 不计入
    tasks.withType<Test>().configureEach {
        if (name == "test") finalizedBy("jacocoTestReport")
    }
    tasks.withType<org.gradle.testing.jacoco.tasks.JacocoReport>().configureEach {
        reports {
            xml.required.set(true)
            html.required.set(true)
        }
    }

    // YPJ-336(spec 0210):覆盖率硬门禁 = 业务逻辑类 LINE ≥95%(口径 spec 0205 §②,数字见 spec 0210 ①)。
    // YPJ-383(spec 0246):追加 BRANCH 两层硬门禁(domain matching ≥95% / api 白名单 ≥85%),推翻 0210 §目标4「分支只报告」;实测 2026-12-05:domain 34/34=100%,api 3083/3588=85.93%(余量 33 分支),先绿后门当日达标。
    // 调整入口:① LINE 阈值改下面 minimum;② BRANCH 阈值改 branchMinimum;③ 范围改 coverageGateClasses。
    // 实测口径(全量 test 后,filtered jacocoReport):api 4571/4633 = 98.66%(164 个 class 节点);
    // domain 52/52 = 100%。比基线 4557 行多 76 行,因为 Ant 模式额外纳入 `XxxServiceKt` 文件级合成类等,
    // 全为已覆盖行,不影响阈值判定。
    // 不在范围(有因):cli 为进程式冒烟、jacoco agent 进不去(用户 2026-12-02 拍板排除);
    // persistence 无测试源集;Controller 归集成;*Storage/*Filter/*Config 与 Adapter/Gateway/Scheduler
    // 不在后缀口径内。报告工件仍全模块;门禁用聚合口径(BUNDLE,不做逐类下限:内部 DTO 类天然 0–90%)。
    // 范围用 classDirectories 过滤而非 rule includes —— 实测 BUNDLE 元素下 includes 会把聚合计数器清空(规则静默跳过)。
    val coverageGateClasses =
        mapOf(
            // 引擎包;根部 DemoKt(沙箱演示)与实体类不在范围
            "domain" to listOf("**/matching/*.class"),
            "api" to
                listOf(
                    "**/business/**/*Service*.class",
                    "**/business/**/*Calculator*.class",
                    "**/business/**/*Engine*.class",
                    "**/business/**/*Parser*.class",
                    "**/business/**/*Mapper*.class",
                    "**/business/**/*Rules*.class",
                    "**/business/**/*Policy*.class",
                    "**/business/**/*Math*.class",
                ),
        )[name]
    if (coverageGateClasses != null) {
        // BRANCH 门禁阈值(YPJ-383 spec 0246):两层差异化——引擎(绿黄红聚合领域规则)从严 ≥95%,
        // api 白名单容量化 ≥85%(②契约/③防御/④噪声恒缺约 15%,盘点 docs/planning/2026-12-05-YPJ-343-分支缺口盘点.md §3/§5)。
        val branchMinimum = mapOf("domain" to "0.95", "api" to "0.85")[name]
        // afterEvaluate:模块自身的 java/kotlin 插件已落地,sourceSets 与 check 才可用
        afterEvaluate {
            val mainClassesDirs = extensions.getByType<SourceSetContainer>()["main"].output.classesDirs
            val gateDirs = files(mainClassesDirs.files.map { dir -> fileTree(dir) { include(coverageGateClasses) } })
            tasks.withType<org.gradle.testing.jacoco.tasks.JacocoCoverageVerification>().configureEach {
                dependsOn("test") // 校验读 test 的 exec 数据;只跑 --tests 子集时覆盖率不足会红(门禁只对全量有意义)
                classDirectories.setFrom(gateDirs)
                violationRules {
                    rule {
                        element = "BUNDLE"
                        limit {
                            counter = "LINE"
                            value = "COVEREDRATIO"
                            minimum = "0.95".toBigDecimal()
                        }
                    }
                    // YPJ-383(spec 0246):BRANCH 硬门禁,与 LINE 规则并列(BUNDLE 聚合,理由同上)
                    rule {
                        element = "BUNDLE"
                        limit {
                            counter = "BRANCH"
                            value = "COVEREDRATIO"
                            minimum = branchMinimum!!.toBigDecimal()
                        }
                    }
                }
            }
            // 挂 check:本地 gradle build 与 CI gradle check 同源,不达标即红
            tasks.named("check") { dependsOn("jacocoTestCoverageVerification") }
        }
    }
}

allprojects {
    group = "yangzhou"
    version = "0.1.0-SNAPSHOT"

    repositories {
        mavenCentral()
    }

    tasks.withType<org.jetbrains.kotlin.gradle.tasks.KotlinCompile>().configureEach {
        // Spring Security 7 用 JSpecify 注解,Kotlin 2.3 默认 strict 会把 encode() 判成 String?;
        // 恢复 warn 语义(与 chess/Kotlin 2.1 实证行为一致)。
        compilerOptions.freeCompilerArgs.add("-Xjspecify-annotations=warn")
        // 接口 default 方法编译为真 JVM default(Spring Data 仓库接口 default 方法可被代理执行;YPJ-54)。
        compilerOptions.freeCompilerArgs.add("-Xjvm-default=all")
    }
}
