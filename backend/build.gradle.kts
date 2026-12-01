plugins {
    kotlin("jvm") version "2.3.0" apply false
    kotlin("plugin.spring") version "2.3.0" apply false
    id("org.springframework.boot") version "4.0.0" apply false
    id("io.spring.dependency-management") version "1.1.7" apply false
    // YPJ-121:ktlint 格式化,任务 ktlintCheck(挂 check)/ktlintFormat;spec 0088
    id("org.jlleitschuh.gradle.ktlint") version "14.2.0" apply false
}

subprojects {
    apply(plugin = "org.jlleitschuh.gradle.ktlint")
    apply(plugin = "jacoco")

    // YPJ-332(spec 0206):报告态,不设阈值门禁(硬门禁归 YPJ-336)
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
