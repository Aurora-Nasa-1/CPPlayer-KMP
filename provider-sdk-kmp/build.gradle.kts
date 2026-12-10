import org.jetbrains.kotlin.gradle.dsl.JvmTarget

plugins {
    `maven-publish`
    alias(libs.plugins.kotlin.multiplatform)
    alias(libs.plugins.android.kotlin.multiplatform.library)
}

group = "cp.player"
version = "1.0.0"

publishing {
    repositories {
        maven {
            name = "ProviderPreview"
            url = rootProject.layout.projectDirectory.dir("artifacts/provider-sdk/maven").asFile.toURI()
        }
        // GA coordinates: set the three properties to publish a real, resolvable
        // artifact instead of the file-based preview repository.
        val sdkRepositoryUrl = providers.gradleProperty("providerSdkRepositoryUrl").orNull
        if (sdkRepositoryUrl != null) {
            maven {
                name = "ProviderRelease"
                url = uri(sdkRepositoryUrl)
                credentials {
                    username = providers.gradleProperty("providerSdkRepositoryUser").orNull
                    password = providers.gradleProperty("providerSdkRepositoryPassword").orNull
                }
            }
        }
    }
}

kotlin {
    android {
        namespace = "cp.player.sdk"
        // 与 app / app-android / core 对齐：androidx 1.13 系列的 AAR 元数据要求 compileSdk ≥ 37.1。
        compileSdk {
            version = release(37) {
                minorApiLevel = 1
            }
        }
        minSdk = 24
    }
    jvm("desktop") {
        compilerOptions { jvmTarget.set(JvmTarget.JVM_21) }
    }
    @OptIn(org.jetbrains.kotlin.gradle.ExperimentalWasmDsl::class)
    wasmJs {
        browser()
    }
    sourceSets {
        val jvmMain = create("jvmMain")
        jvmMain.dependsOn(commonMain.get())
        androidMain.get().dependsOn(jvmMain)
        getByName("desktopMain").dependsOn(jvmMain)
        getByName("wasmJsMain").dependsOn(commonMain.get())
        commonMain.dependencies { api(libs.kotlinx.coroutines.core) }
        commonTest.dependencies { implementation(kotlin("test")) }
    }
}
