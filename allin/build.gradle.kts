import java.io.File
plugins {
    id("com.android.library")
}

val allinSourceDir = layout.projectDirectory.dir("../third_party/All-in/app/src/main")
val allinUpstreamVersion = Regex("versionName\\s+['\"]([^'\"]+)['\"]")
    .find(layout.projectDirectory.file("../third_party/All-in/app/build.gradle").asFile.readText())
    ?.groupValues?.get(1) ?: "unknown"
// 上游 app/build.gradle 的 versionName 长期不随 tag 更新（v1.3.22-test 仍是 1.3.4-test-hotfix）。
// 面板显示的版本号优先读 embedded-version.txt（由 scripts/sync-allin.sh 按上游 tag 写入）。
val allinVersionName = layout.projectDirectory.file("embedded-version.txt").asFile
    .takeIf { it.isFile }?.readText()?.trim()?.takeIf { it.isNotEmpty() }
    ?: allinUpstreamVersion

// 上游 res 中 ic_launcher_foreground 只放在 drawable-xxxhdpi，library 的 verifyReleaseResources
// 会校验失败；这里在构建前同步一份到 build 目录并补齐 drawable/ 兜底，保证上游 res 原样不动。
val allinGeneratedRes = layout.buildDirectory.dir("generated/allin-res")

val syncAllinRes = tasks.register("syncAllinRes") {
    val srcDir = allinSourceDir.dir("res").asFile
    val dstDir = allinGeneratedRes.get().asFile
    inputs.dir(srcDir)
    outputs.dir(dstDir)
    doLast {
        dstDir.deleteRecursively()
        srcDir.copyRecursively(dstDir, overwrite = true)
        val fg = File(dstDir, "drawable-xxxhdpi/ic_launcher_foreground.png")
        if (fg.isFile) {
            val target = File(dstDir, "drawable/ic_launcher_foreground.png")
            target.parentFile?.mkdirs()
            fg.copyTo(target, overwrite = true)
        }
        // All-in is embedded, not a second launcher application. Remove its launcher
        // resources from the library resource set so they cannot override EtaX's icon.
        dstDir.walkTopDown()
            .filter { it.isFile && (it.name == "ic_launcher.png" || it.name == "ic_launcher_round.png" || it.name == "ic_launcher_foreground.png" || it.name == "ic_launcher.xml" || it.name == "ic_launcher_round.xml") }
            .forEach { it.delete() }
    }
}

tasks.named("preBuild") { dependsOn(syncAllinRes) }

android {
    namespace = "com.gaeul.allin"
    compileSdk {
        version = release(37) {
            minorApiLevel = 2
        }
    }

    buildFeatures {
        buildConfig = true
    }

    defaultConfig {
        minSdk = 34
        consumerProguardFiles("consumer-rules.pro")
        buildConfigField("String", "ALLIN_VERSION", "\"$allinVersionName\"")
    }

    compileOptions {
        isCoreLibraryDesugaringEnabled = true
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }

    buildTypes {
        release {
            // Library 模块不单独跑 R8，统一由 app 模块混淆并按 consumer-rules.pro 保留
            isMinifyEnabled = false
        }
    }

    sourceSets {
        named("main") {
            manifest.srcFile("src/main/AndroidManifest.xml")
            java.srcDirs(allinSourceDir.dir("java").asFile.absolutePath)
            res.setSrcDirs(listOf(allinGeneratedRes))
            assets.srcDirs(allinSourceDir.dir("assets").asFile.absolutePath)
        }
    }

    packaging {
        resources {
            excludes += "META-INF/*.kotlin_module"
            excludes += "META-INF/INDEX.LIST"
        }
    }

    lint {
        abortOnError = false
        checkReleaseBuilds = false
    }
}

dependencies {
    coreLibraryDesugaring(libs.desugar.jdk.libs.nio)
    implementation("org.nanohttpd:nanohttpd:2.3.1")
    // 与 EtaX 统一使用 okhttp 5.x（app 侧为 5.5.1，Gradle 会自动对齐版本）
    implementation("com.squareup.okhttp3:okhttp:4.12.0")
    implementation("com.github.luben:zstd-jni:1.5.7-28@aar")
}
