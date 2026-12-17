import com.android.build.api.instrumentation.AsmClassVisitorFactory
import com.android.build.api.instrumentation.ClassContext
import com.android.build.api.instrumentation.ClassData
import com.android.build.api.instrumentation.FramesComputationMode
import com.android.build.api.instrumentation.InstrumentationParameters
import com.android.build.api.instrumentation.InstrumentationScope
import org.objectweb.asm.ClassVisitor
import org.objectweb.asm.MethodVisitor
import org.objectweb.asm.Opcodes
import java.util.Properties

// 版本元数据只有一处实现：根 build.gradle.kts。这里只做取值，**不要再自己算**。
// 曾经本文件自带一份 `getGitSha()` + `appVersionCode.orElse("1")`，
// 与 CI 的 `-Papp.versionCode=${GITHUB_RUN_NUMBER}`、`scripts/release.ps1` 的
// `major*10000+minor*100+patch` 三份并存 —— 同一个 tag 会得到不同的 versionCode。
val appVersionName: String = rootProject.extra["cpAppVersionName"] as String
val appVersionCode: Int = rootProject.extra["cpAppVersionCode"] as Int
val appReleaseChannel: String = rootProject.extra["cpAppReleaseChannel"] as String
val gitSha: String = rootProject.extra["cpGitSha"] as String

plugins {
    alias(libs.plugins.android.application)
    alias(libs.plugins.kotlin.compose)
}

val localProps: Properties = Properties().apply {
    val localFile = rootProject.file("local.properties")
    if (localFile.exists()) {
        localFile.inputStream().use { load(it) }
    }
}
val sentryDsn: String = System.getenv("SENTRY_DSN")
    ?: providers.gradleProperty("sentry.dsn").orNull
    ?: localProps.getProperty("sentry.dsn")
    ?: ""

val requireFlick = providers.gradleProperty("flick.required").map(String::toBoolean).orElse(false)
val flickJniDir = providers.environmentVariable("FLICK_ANDROID_JNI_DIR")
    .map { rootProject.file(it) }
    .orElse(layout.projectDirectory.dir("src/main/jniLibs").asFile)
val flickPublicKey = providers.gradleProperty("flick.vipPublicKey")
    .orElse(providers.environmentVariable("FLICK_VIP_PUBLIC_KEY"))
    .orElse("")

android {
    namespace = "cp.player.app"
    // material-kolor 5.x 的 android 产物要求 compileSdk ≥ 37（AAR metadata 强制），
    // targetSdk 保持 35（运行时行为不变）。
    //
    // minSdk = 24（Android 7.0）。⚠️ 三处 minSdk 必须一致（app-android / app / core），
    // 否则 AAR 合并时 AGP 会报 "cannot be smaller than version X declared in library"。
    // 降到 24 的代价是 `java.time` 不再是系统 API ⇒ 必须开核心库脱糖（见 compileOptions
    // 与 dependencies 里的 coreLibraryDesugaring），否则 API 24/25 上运行时
    // NoClassDefFoundError: java/time/Instant。
    // 与 app / core / provider-sdk-kmp 对齐：androidx 1.13 系列的 AAR 元数据要求 compileSdk ≥ 37.1。
    compileSdk {
        version = release(37) {
            minorApiLevel = 1
        }
    }
    defaultConfig {
        applicationId = "cp.player"
        minSdk = 24
        targetSdk = 35
        versionCode = appVersionCode
        versionName = appVersionName
        buildConfigField("String", "GIT_SHA", "\"$gitSha\"")
        buildConfigField("String", "RELEASE_CHANNEL", "\"$appReleaseChannel\"")
        buildConfigField("String", "SENTRY_DSN", "\"$sentryDsn\"")
        ndk {
            abiFilters.clear()
            abiFilters += listOf("arm64-v8a")
        }
    }
    signingConfigs {
        create("release") {
            // 三个条件缺一就保持未签名（assembleRelease 照样产出 *-unsigned.apk，
            // 本地验证过）：KEYSTORE_FILE 指向存在且非空的文件，且密码齐全。
            // 否则一旦把空文件/缺密码配进去，失败的是签名步骤，报错和真正的
            // 编译问题混在一起极难定位（见 release.yml Decode Keystore 的守卫）。
            val keystorePath = System.getenv("KEYSTORE_FILE")
            val storePassword = System.getenv("KEYSTORE_PASSWORD")
            val keyAlias = System.getenv("KEY_ALIAS")
            val keyPassword = System.getenv("KEY_PASSWORD")
            if (!keystorePath.isNullOrBlank() && !storePassword.isNullOrBlank()
                && !keyAlias.isNullOrBlank() && !keyPassword.isNullOrBlank()
                && file(keystorePath).let { it.exists() && it.length() > 0 }
            ) {
                storeFile = file(keystorePath)
                this.storePassword = storePassword
                this.keyAlias = keyAlias
                this.keyPassword = keyPassword
            }
        }
    }

    buildTypes {
        getByName("release") {
            // R8（2026-10-04 开启，此前 isMinifyEnabled = false）：
            // 收益 = DEX 里删掉未用类/方法 + 资源收缩，包体与运行时类元数据
            // （Metaspace 的安卓对应物）都显著变小。规则见 proguard-rules.pro，
            // 那里逐条注释了为什么 keep（JNI 符号绑定 / getMethod 反射 /
            // kotlinx.serialization / Voyager 的 Java 序列化返回栈）。
            //
            // ⚠️ Compose 资源（字体）打进 **assets**，resource shrinker 不碰 assets，
            // shrinkResources 对它们是安全的。
            isMinifyEnabled = true
            isShrinkResources = true
            proguardFiles(
                getDefaultProguardFile("proguard-android-optimize.txt"),
                "proguard-rules.pro",
            )
            // 绑定签名配置
            val releaseSigning = signingConfigs.getByName("release")
            if (releaseSigning.storeFile != null) {
                signingConfig = releaseSigning
            }
        }

        create("fastrelease") {
            initWith(getByName("release"))
            matchingFallbacks += listOf("release")
            signingConfig = signingConfigs.getByName("debug")
        }
    }
    buildFeatures { buildConfig = true }
    sourceSets.getByName("main").jniLibs.directories.apply {
        clear()
        add(flickJniDir.get().absolutePath)
    }
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_21
        targetCompatibility = JavaVersion.VERSION_21
        // ⚠️ minSdk 24 的必需品，不是优化项：`java.time` 从 API 26 才有，
        // 而 `:core` 的 jvmMain（androidMain 依赖它）与 `:app` 都在运行时直接用它。
        // 关掉它编译照样过、桌面端照样跑，**只有 API 24/25 真机运行时**才炸
        // （NoClassDefFoundError: java/time/Instant）—— 所以别顺手删。
        isCoreLibraryDesugaringEnabled = true
    }
    packaging {
        resources {
            excludes += "/META-INF/{AL2.0,LGPL2.1}"
        }
        jniLibs {
            keepDebugSymbols += "**/librust_lib_flick_player.so"
            // Android 端仅支持 arm64-v8a (ARMv8 64位架构)，严格过滤并排除其余老旧架构动态库
            excludes += listOf(
                "lib/armeabi-v7a/**",
                "lib/armeabi/**",
                "lib/x86/**",
                "lib/x86_64/**",
                "lib/mips/**",
                "lib/mips64/**",
                "lib/riscv64/**",
            )
        }
    }
}

// ⚠️ configuration cache 要求任务动作里**不能捕获任何脚本对象**（同 core/build.gradle.kts
// 的 generateFlickLicenseKey）：顶层 `val` 会编译成脚本类的字段，`doLast` / `onlyIf`
// 闭包一引用它，捕获的就是整个 script 实例 ⇒ v1.14.0 Release 构建报
// "cannot serialize Gradle script object references"。所以值只声明成 inputs，动作从
// inputs 读，零捕获；"不校验" 也改成动作内提前返回，不用 onlyIf（它同样要捕获）。
val verifyFlickInputs = tasks.register("verifyFlickInputs") {
    inputs.property("required", requireFlick)
    inputs.property("jniDir", flickJniDir.map { it.absolutePath })
    inputs.property("vipPublicKey", flickPublicKey)
    doLast {
        if (inputs.properties["required"] != true) return@doLast
        val so = File(inputs.properties.getValue("jniDir") as String)
            .resolve("arm64-v8a/librust_lib_flick_player.so")
        check(so.isFile && so.length() > 0) { "FLICK ARM64 library missing: $so" }
        val key = (inputs.properties.getValue("vipPublicKey") as String).trim()
        check(key.isNotEmpty()) { "FLICK_VIP_PUBLIC_KEY is required for a FLICK distribution" }
        val runtime = so.readBytes().toString(Charsets.ISO_8859_1)
        check("Java_cp_player_engine_RustEngine_nativeSetVipLicenseV2" in runtime && key in runtime) {
            "Rebuild the FLICK library with native VIP support and the same FLICK_VIP_PUBLIC_KEY"
        }
    }
}
tasks.named("preBuild") { dependsOn(verifyFlickInputs) }

androidComponents {
    onVariants(selector().all()) { variant ->
        // accompanist lyrics-ui 2.0.0-rc.2 directly invokes API-29 Trace methods on API 28.
        // Rewrite only that library's diagnostics class; the helper safely no-ops below API 29.
        variant.instrumentation.transformClassesWith(
            LyricsTraceCompatClassVisitorFactory::class.java,
            InstrumentationScope.ALL,
        ) {}
        variant.instrumentation.setAsmFramesComputationMode(FramesComputationMode.COPY_FRAMES)
    }
}

dependencies {
    implementation(project(":app"))
    implementation(libs.androidx.activity.compose)
    implementation(libs.androidx.profileinstaller)
    implementation(libs.kotlinx.coroutines.android)
    implementation(libs.androidx.media3.session)
    implementation(libs.androidx.media3.exoplayer)
    implementation(libs.androidx.glance)
    implementation(libs.androidx.glance.appwidget)
    implementation(libs.androidx.glance.material3)
    implementation(libs.sentry.android.core)
    implementation(libs.sentry.android.ndk)
    // 核心库脱糖的运行时实现（java.time 等被改写成这些类的调用）。
    // 与 compileOptions.isCoreLibraryDesugaringEnabled 是一对，缺任何一个都不生效：
    // 只开开关不引依赖 → AGP 报 "coreLibraryDesugaring configuration contains no dependencies"。
    coreLibraryDesugaring(libs.desugar.jdk.libs)
}

/** Rewrites the unsafe Trace calls in one known lyrics-ui diagnostics class only. */
abstract class LyricsTraceCompatClassVisitorFactory :
    AsmClassVisitorFactory<InstrumentationParameters.None> {

    override fun isInstrumentable(classData: ClassData): Boolean = classData.className == TARGET_CLASS

    override fun createClassVisitor(
        classContext: ClassContext,
        nextClassVisitor: ClassVisitor,
    ): ClassVisitor {
        if (classContext.currentClassData.className != TARGET_CLASS) return nextClassVisitor

        return object : ClassVisitor(Opcodes.ASM9, nextClassVisitor) {
            override fun visitMethod(
                access: Int,
                name: String,
                descriptor: String,
                signature: String?,
                exceptions: Array<out String>?,
            ): MethodVisitor? {
                val downstream = super.visitMethod(access, name, descriptor, signature, exceptions)
                    ?: return null
                return object : MethodVisitor(Opcodes.ASM9, downstream) {
                    override fun visitMethodInsn(
                        opcode: Int,
                        owner: String,
                        name: String,
                        descriptor: String,
                        isInterface: Boolean,
                    ) {
                        if (owner != TRACE_OWNER) {
                            super.visitMethodInsn(opcode, owner, name, descriptor, isInterface)
                            return
                        }
                        check(opcode == Opcodes.INVOKESTATIC) {
                            "Unexpected non-static android.os.Trace call in $TARGET_CLASS: $name$descriptor"
                        }
                        val compatName = TRACE_METHODS["$name$descriptor"]
                            ?: error("Add API-safe lyrics Trace mapping for $name$descriptor")
                        super.visitMethodInsn(
                            Opcodes.INVOKESTATIC,
                            COMPAT_OWNER,
                            compatName,
                            descriptor,
                            false,
                        )
                    }
                }
            }
        }
    }

    private companion object {
        const val TARGET_CLASS =
            "com.mocharealm.accompanist.lyrics.ui.internal.diagnostics.LyricsTrace_androidKt"
        const val TRACE_OWNER = "android/os/Trace"
        const val COMPAT_OWNER = "cp/player/core/lyricpush/LyricsTraceCompat"

        val TRACE_METHODS = mapOf(
            "isEnabled()Z" to "isEnabled",
            "beginSection(Ljava/lang/String;)V" to "beginSection",
            "endSection()V" to "endSection",
            "setCounter(Ljava/lang/String;J)V" to "setCounter",
        )
    }
}
