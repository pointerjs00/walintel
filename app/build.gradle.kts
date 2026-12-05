import com.android.build.api.artifact.SingleArtifact
import com.android.build.api.variant.BuiltArtifactsLoader
import java.security.MessageDigest
import java.util.Properties

plugins {
    alias(libs.plugins.android.application)
    alias(libs.plugins.kotlin.compose)
    alias(libs.plugins.kotlin.serialization)
    alias(libs.plugins.ksp)
    alias(libs.plugins.hilt)
    alias(libs.plugins.roborazzi)
}

// Release signing: keystore.properties at the project root (ignored by git; keep a backup of it
// and of the keystore outside the repository). Without it, the release builds unsigned and
// packageRelease fails with a clear message, so CI and fresh clones still configure.
val keystorePropertiesFile = rootProject.file("keystore.properties")
val keystoreProperties = Properties().apply {
    if (keystorePropertiesFile.isFile) keystorePropertiesFile.inputStream().use { load(it) }
}
val hasReleaseKeystore = keystorePropertiesFile.isFile

android {
    namespace = "pt.walintel"
    compileSdk {
        version = release(37) { minorApiLevel = 1 }
    }

    defaultConfig {
        applicationId = "pt.walintel"
        minSdk = 28
        targetSdk = 37
        versionCode = (project.property("walintel.versionCode") as String).toInt()
        versionName = project.property("walintel.version") as String
    }

    signingConfigs {
        if (hasReleaseKeystore) {
            create("release") {
                storeFile = rootProject.file(keystoreProperties.getProperty("storeFile"))
                storePassword = keystoreProperties.getProperty("storePassword")
                keyAlias = keystoreProperties.getProperty("keyAlias")
                keyPassword = keystoreProperties.getProperty("keyPassword")
            }
        }
    }

    buildTypes {
        release {
            isMinifyEnabled = true
            isShrinkResources = true
            proguardFiles(
                getDefaultProguardFile("proguard-android-optimize.txt"),
                "proguard-rules.pro",
            )
            if (hasReleaseKeystore) signingConfig = signingConfigs.getByName("release")
        }
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_21
        targetCompatibility = JavaVersion.VERSION_21
    }

    buildFeatures {
        compose = true
        buildConfig = true
    }

    testOptions {
        unitTests.isIncludeAndroidResources = true
    }

    // MigrationTestHelper reads the exported Room schemas from the context's assets. Robolectric
    // unit tests only see the variant's merged assets (test_config.properties points at
    // mergeDebugAssets); assets of the "test" source set are never merged. So the schemas go into
    // the debug assets: the debug APK carries the schema JSONs (no data), the release APK does not.
    sourceSets["debug"].assets.srcDir("$projectDir/schemas")
}

kotlin {
    jvmToolchain(21)
}

ksp {
    arg("room.schemaLocation", "$projectDir/schemas")
}

// Room's KSP run writes the schema JSONs that mergeDebugAssets copies (see sourceSets above):
// merge only after it, so a new version's schema is there on the first (clean) build.
tasks.matching { it.name == "mergeDebugAssets" }.configureEach {
    dependsOn("kspDebugKotlin")
}

/** Copies the signed release APK to dist/WalIntel-<versionName>.apk and prints its size and SHA-256. */
abstract class PackageReleaseTask : DefaultTask() {
    @get:InputFiles
    abstract val apkFolder: DirectoryProperty

    @get:Internal
    abstract val builtArtifactsLoader: Property<BuiltArtifactsLoader>

    @get:Input
    abstract val signed: Property<Boolean>

    @get:Input
    abstract val versionName: Property<String>

    @get:OutputDirectory
    abstract val distDir: DirectoryProperty

    @TaskAction
    fun run() {
        if (!signed.get()) {
            throw GradleException(
                "Falta o keystore.properties na raiz do projeto (storeFile, storePassword, " +
                    "keyAlias, keyPassword): o APK de release não ficou assinado.",
            )
        }
        val artifacts = builtArtifactsLoader.get().load(apkFolder.get())
            ?: throw GradleException("Não encontrei o APK de release em ${apkFolder.get()}.")
        val apk = File(artifacts.elements.single().outputFile)
        val target = distDir.get().file("WalIntel-${versionName.get()}.apk").asFile
        apk.copyTo(target, overwrite = true)
        val sha256 = MessageDigest.getInstance("SHA-256")
            .digest(target.readBytes())
            .joinToString("") { "%02x".format(it) }
        logger.lifecycle("APK: ${target.absolutePath}")
        logger.lifecycle("Tamanho: ${target.length()} bytes (%.1f MB)".format(target.length() / 1_048_576.0))
        logger.lifecycle("SHA-256: $sha256")
    }
}

// AGP already owns a task called packageRelease (it packages the release APK), so
// `./gradlew :app:packageRelease` runs AGP's packaging and is finalized by copyReleaseToDist,
// which depends on assembleRelease and does the copy to dist/.
androidComponents {
    onVariants(selector().withBuildType("release")) { variant ->
        val copyReleaseToDist = tasks.register<PackageReleaseTask>("copyReleaseToDist") {
            group = "distribution"
            description = "Copies the signed release APK to dist/WalIntel-<versionName>.apk."
            dependsOn("assembleRelease")
            // Cheap, and the size and SHA-256 are printed on every run.
            outputs.upToDateWhen { false }
            apkFolder.set(variant.artifacts.get(SingleArtifact.APK))
            builtArtifactsLoader.set(variant.artifacts.getBuiltArtifactsLoader())
            signed.set(hasReleaseKeystore)
            versionName.set(variant.outputs.single().versionName.orElse(""))
            distDir.set(rootProject.layout.projectDirectory.dir("dist"))
        }
        tasks.matching { it.name == "packageRelease" }.configureEach {
            finalizedBy(copyReleaseToDist)
        }
    }
}

dependencies {
    implementation(project(":core"))
    testImplementation(testFixtures(project(":core")))

    implementation(platform(libs.compose.bom))
    implementation(libs.compose.ui)
    implementation(libs.compose.foundation)
    implementation(libs.compose.material3)
    implementation(libs.compose.ui.tooling.preview)
    debugImplementation(libs.compose.ui.tooling)

    implementation(libs.activity.compose)
    implementation(libs.lifecycle.runtime.compose)
    implementation(libs.lifecycle.viewmodel.compose)
    implementation(libs.navigation3.runtime)
    implementation(libs.navigation3.ui)
    implementation(libs.lifecycle.viewmodel.navigation3)

    implementation(libs.hilt.android)
    ksp(libs.hilt.compiler)
    implementation(libs.hilt.lifecycle.viewmodel.compose)
    implementation(libs.hilt.work)
    ksp(libs.androidx.hilt.compiler)
    implementation(libs.work.runtime.ktx)

    implementation(libs.room.runtime)
    implementation(libs.room.ktx)
    ksp(libs.room.compiler)

    implementation(libs.datastore.preferences)
    implementation(libs.core.splashscreen)
    implementation(libs.biometric)
    implementation(libs.biometric.compose)
    implementation(libs.lifecycle.process)
    implementation(libs.okhttp)
    implementation(libs.coil.compose)
    implementation(libs.coil.network.okhttp)
    implementation(libs.kotlinx.serialization.json)
    implementation(libs.kotlinx.coroutines.android)
    implementation(libs.reorderable)

    testImplementation(libs.junit)
    testImplementation(libs.kotlin.test)
    testImplementation(libs.robolectric)
    testImplementation(platform(libs.compose.bom))
    testImplementation(libs.compose.ui.test.junit4)
    debugImplementation(libs.compose.ui.test.manifest)
    testImplementation(libs.roborazzi)
    testImplementation(libs.roborazzi.compose)
    testImplementation(libs.roborazzi.junit.rule)
    testImplementation(libs.turbine)
    testImplementation(libs.kotlinx.coroutines.test)
    testImplementation(libs.mockwebserver)
    testImplementation(libs.room.testing)
    testImplementation(libs.work.testing)
    testImplementation(libs.androidx.test.core)
    testImplementation(libs.hilt.android.testing)
    kspTest(libs.hilt.compiler)
}
