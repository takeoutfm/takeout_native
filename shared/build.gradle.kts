plugins {
    alias(libs.plugins.kotlin.multiplatform)
    alias(libs.plugins.android.library)
    alias(libs.plugins.kotlin.serialization)
    alias(libs.plugins.sqldelight)
}

// The Takeout core shared by every app: API models and the rules that must behave the same on
// all platforms. Android, macOS and iOS for the SwiftUI apps in apple/ (PLAN.md phase 10), and
// Linux for the Qt app in linux/ (phase 12). commonMain must not import Android or java.* APIs;
// Apple pieces go in appleMain, Linux ones in linuxMain, both native ones in nativeMain.
kotlin {
    jvmToolchain(17)

    // bridgeMain: the JSON call table (CoreCalls) and its core, for the apps that reach the
    // core through it rather than in-process: Linux (C) and the Samsung TV (a worker).
    @OptIn(org.jetbrains.kotlin.gradle.ExperimentalKotlinGradlePluginApi::class)
    applyDefaultHierarchyTemplate {
        common {
            group("bridge") {
                withJs()
                group("linux") // linuxMain, also under native
            }
        }
    }

    androidTarget()

    // The Mac and iOS apps' framework ("Shared"), linked on a Mac (apple/README.md). Its klibs
    // also compile on Linux (kotlin.native.enableKlibsCrossCompilation), which checks appleMain
    // here.
    listOf(macosArm64(), iosArm64(), iosSimulatorArm64()).forEach {
        it.binaries.framework {
            baseName = "Shared"
            isStatic = true
        }
    }

    // The Linux app's core: libtakeout.so, called from C++ through linuxMain's C functions.
    // SQLite is the system's: Kotlin/Native's sysroot (glibc 2.19) doesn't search the system
    // library path, and the system library's own glibc symbols are newer than the sysroot's
    // (they're there at run time), so the linker doesn't check them.
    linuxX64 {
        binaries.sharedLib("takeout") {
            linkerOpts("--version-script=${projectDir}/src/linuxMain/takeout.map")
            // The exported names (takeout.map) are an input: a change re-links.
            linkTaskProvider.configure { inputs.file("${projectDir}/src/linuxMain/takeout.map") }
        }
        binaries.all {
            linkerOpts("-L/usr/lib/x86_64-linux-gnu", "-lsqlite3", "--allow-shlib-undefined")
        }
    }

    // The Samsung TV app's core (docs/design/tizen.md): Kotlin/JS run in a Web Worker, bundled
    // by webpack into takeout-core.js (jsBrowserProductionWebpack). Built for ES2015; the TV's
    // Chromium 69 still needs the bundle downleveled (Kotlin emits `??`). Tests run on Node,
    // with sql.js from npm.
    js(IR) {
        browser {
            webpackTask { mainOutputFileName = "takeout-core.js" }
            testTask { enabled = false }
        }
        nodejs {
            testTask { useMocha { timeout = "20s" } }
        }
        binaries.executable()
        compilerOptions { target.set("es2015") }
    }

    sourceSets {
        commonMain.dependencies {
            implementation(libs.kotlinx.coroutines.core)
            api(libs.kotlinx.datetime)
            implementation(libs.ktor.client.core)
            implementation(libs.kotlinx.serialization)
            api(libs.sqldelight.coroutines)
        }
        androidMain.dependencies {
            implementation(libs.ktor.client.okhttp)
            implementation(libs.androidx.security.crypto)
            implementation(libs.sqldelight.android.driver)
        }
        nativeMain.dependencies {
            implementation(libs.sqldelight.native.driver)
        }
        appleMain.dependencies {
            implementation(libs.ktor.client.darwin)
        }
        jsMain.dependencies {
            implementation(libs.ktor.client.js)
            implementation(npm("sql.js", "1.12.0"))
            // kotlinx-datetime on JS has no time-zone rules of its own (the TV's zone, schedules).
            implementation(npm("@js-joda/timezone", "2.21.1"))
        }
        commonTest.dependencies {
            implementation(libs.kotlin.test)
            implementation(libs.kotlinx.coroutines.test)
            implementation(libs.ktor.client.mock)
        }
        getByName("androidUnitTest").dependencies {
            implementation(libs.sqldelight.sqlite.driver)
        }
    }
}

android {
    namespace = "com.takeoutfm.shared"
    compileSdk = 35
    defaultConfig {
        minSdk = 28
    }
}

// The on-device database: offline progress and listen queues, Recently Played.
sqldelight {
    databases {
        create("TakeoutDb") {
            packageName.set("com.takeoutfm.shared.db")
        }
    }
}

// Node.js and Yarn come from the repositories in settings.gradle.kts (project repositories are
// off), so Kotlin/JS mustn't add its own.
rootProject.plugins.withType<org.jetbrains.kotlin.gradle.targets.js.nodejs.NodeJsRootPlugin> {
    rootProject.the<org.jetbrains.kotlin.gradle.targets.js.nodejs.NodeJsRootExtension>().downloadBaseUrl = null
}
plugins.withType<org.jetbrains.kotlin.gradle.targets.js.nodejs.NodeJsPlugin> {
    the<org.jetbrains.kotlin.gradle.targets.js.nodejs.NodeJsEnvSpec>().downloadBaseUrl.set(null as String?)
}
rootProject.plugins.withType<org.jetbrains.kotlin.gradle.targets.js.yarn.YarnPlugin> {
    rootProject.the<org.jetbrains.kotlin.gradle.targets.js.yarn.YarnRootExtension>().downloadBaseUrl = null
}
