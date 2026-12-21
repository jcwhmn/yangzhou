plugins {
    kotlin("jvm")
}

// YPJ-612(spec 0373):内容策略/校验/纯文本的共用模块 —— api(通知摘要/校验)与 cli(输出/导入)共同依赖。
// 纯 Kotlin,零 Spring:commonmark 解析 + 策略 JSON。

kotlin {
    jvmToolchain(25)
}

dependencies {
    // BSD-2-Clause;ext 同版本(spec 0373 §3.2)
    implementation("org.commonmark:commonmark:0.33.0")
    implementation("org.commonmark:commonmark-ext-gfm-tables:0.33.0")
    implementation("org.commonmark:commonmark-ext-gfm-strikethrough:0.33.0")
    implementation("org.commonmark:commonmark-ext-task-list-items:0.33.0")
    // Jackson 只做 JSON 反序列化,由宿主模块在运行期提供版本(api 走 Boot BOM 3.1.8 / cli 锁 3.2.4 —— 不在这里钉版本,免得把 api 的 Jackson 抬到 cli 版本)
    compileOnly("tools.jackson.core:jackson-databind:3.3.1")
    compileOnly("tools.jackson.module:jackson-module-kotlin:3.3.1")
    testImplementation(kotlin("test"))
    testImplementation("tools.jackson.core:jackson-databind:3.3.1")
    testImplementation("tools.jackson.module:jackson-module-kotlin:3.3.1")
}

tasks.withType<Test> {
    useJUnitPlatform()
}

// 策略单一真相源 = 仓库根 content-policy.json(spec 0373 §3.1);不手工复制第二份
tasks.processResources {
    from(rootProject.projectDir.parentFile.resolve("content-policy.json"))
}
