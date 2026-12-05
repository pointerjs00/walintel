plugins {
    alias(libs.plugins.kotlin.jvm)
    alias(libs.plugins.kotlin.serialization)
    application
}

// A versao do servidor acompanha a da app.
version = project.property("walintel.version") as String

kotlin {
    jvmToolchain(21)
}

application {
    applicationDefaultJvmArgs = listOf("-Dfile.encoding=UTF-8", "-Dstdout.encoding=UTF-8", "-Dstderr.encoding=UTF-8", "--enable-native-access=ALL-UNNAMED")
    applicationName = "walintel-server"
    mainClass.set("pt.walintel.server.MainKt")
}

// Poe a versao em walintel-version.properties (so esse ficheiro e filtrado).
tasks.processResources {
    inputs.property("serverVersion", project.version.toString())
    filesMatching("walintel-version.properties") {
        expand("serverVersion" to project.version.toString())
    }
}

dependencies {
    implementation(project(":core"))
    implementation(libs.okhttp)
    implementation(libs.kotlinx.coroutines.core)
    implementation(libs.kotlinx.serialization.json)
    implementation(libs.playwright)
    implementation(libs.jsoup)
    implementation(libs.sqlite.jdbc)
    implementation(libs.ktor.server.core)
    implementation(libs.ktor.server.cio)
    implementation(libs.ktor.server.content.negotiation)
    implementation(libs.ktor.server.auth)
    implementation(libs.ktor.server.status.pages)
    implementation(libs.ktor.serialization.kotlinx.json)
    runtimeOnly(libs.slf4j.simple)
    testImplementation(libs.junit)
    testImplementation(libs.kotlin.test)
    testImplementation(libs.mockwebserver)
    testImplementation(libs.kotlinx.coroutines.test)
    testImplementation(libs.ktor.server.test.host)
    testImplementation(libs.ktor.client.content.negotiation)
}

tasks.register<JavaExec>("probe") {
    group = "verification"
    description = "Mede que paginas publicas o Chromium consegue ler (uso: --args=\"fetch URL FICHEIRO\")"
    workingDir = rootProject.projectDir
    classpath = sourceSets["main"].runtimeClasspath
    mainClass.set("pt.walintel.server.tools.ProbeKt")
}
