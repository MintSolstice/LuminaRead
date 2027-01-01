import java.util.Properties

plugins {
    alias(libs.plugins.android.application)
    alias(libs.plugins.compose.compiler)
    alias(libs.plugins.kotlin.serialization)
    alias(libs.plugins.ksp)
    alias(libs.plugins.room)
}

val localProps = Properties().apply {
    val f = rootProject.file("local.properties")
    if (f.isFile) {
        f.inputStream().use { load(it) }
    }
}
val baiduAppKey: String = (localProps.getProperty("BAIDU_APP_KEY")
    ?: System.getenv("BAIDU_APP_KEY")
    ?: "").trim().replace("\"", "")

android {
    namespace = "com.luminaread.app"
    compileSdk = 37

    defaultConfig {
        applicationId = "com.luminaread.app"
        minSdk = 26
        targetSdk = 36
        versionCode = 85
        versionName = "3.10.1"

        buildConfigField("String", "BAIDU_APP_KEY", "\"$baiduAppKey\"")
        buildConfigField("String", "UPDATE_GITHUB_REPO", "\"MintSolstice/LuminaRead\"")

        testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"

        ndk {
            // 仅打包真机 ARM 架构，剔除 x86/x86_64 桌面模拟器 .so 无损瘦身
            abiFilters += listOf("arm64-v8a", "armeabi-v7a")
        }
    }

    androidResources {
        // 仅保留中英资源，去除冷门地区语言包瘦身 resources.arsc；.ogg 声景不二次压缩，支持 AssetManager.openFd 零拷贝流式硬解
        localeFilters += listOf("zh", "zh-rCN", "zh-rTW", "en")
        noCompress += listOf("ogg", "bin")
    }

    buildTypes {
        release {
            isMinifyEnabled = true
            isShrinkResources = true
            proguardFiles(
                getDefaultProguardFile("proguard-android-optimize.txt"),
                "proguard-rules.pro"
            )
        }
        // 25 秒级极速真机预览构建：关 R8 提速 10x、关 debuggable 保 120Hz 流畅、可同 keystore 签装保留数据
        create("preview") {
            initWith(getByName("release"))
            isMinifyEnabled = false
            isShrinkResources = false
            isDebuggable = false
            matchingFallbacks += listOf("release")
        }
        debug {
            isMinifyEnabled = false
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

    packaging {
        resources.excludes += setOf(
            "META-INF/AL2.0",
            "META-INF/LGPL2.1",
            "META-INF/DEPENDENCIES",
            "META-INF/INDEX.LIST",
            "META-INF/*.kotlin_module",
            "META-INF/*.version",
            "META-INF/CHANGES",
            "META-INF/README*",
            "META-INF/NOTICE*",
            "META-INF/LICENSE*",
            "META-INF/maven/**",
            "META-INF/proguard/**",
            "DebugProbesKt.bin",
            "kotlin/**/*.kotlin_builtins",
            "org/mozilla/javascript/resources/Messages_fr.properties"
        )
    }

    testOptions {
        unitTests {
            isReturnDefaultValues = true
            isIncludeAndroidResources = true
        }
    }
}

kotlin {
    jvmToolchain(21)
}

room {
    schemaDirectory("$projectDir/schemas")
}

ksp {
    arg("room.incremental", "true")
    arg("room.expandProjection", "true")
}

// 防护：工作区包含非 ASCII 中文路径，运行单元测试时将含非 ASCII 字符的 classpath 条目映射到临时 ASCII 目录
tasks.withType<Test>().configureEach {
    doFirst {
        val tempRoot = File(System.getProperty("java.io.tmpdir"), "luminaread-test-cp/$name")
        if (tempRoot.exists()) {
            tempRoot.deleteRecursively()
        }
        tempRoot.mkdirs()

        val mappedFiles = classpath.files.mapIndexed { idx, file ->
            val hasNonAscii = file.absolutePath.any { it.code >= 128 }
            if (!hasNonAscii || !file.exists()) {
                file
            } else {
                val target = File(tempRoot, "${idx}_${file.name}")
                if (file.isDirectory) {
                    file.copyRecursively(target, overwrite = true)
                } else {
                    file.copyTo(target, overwrite = true)
                }
                target
            }
        }
        classpath = files(mappedFiles)
    }
}

dependencies {
    implementation(libs.androidx.core.ktx)
    implementation(libs.androidx.activity.compose)
    implementation(libs.androidx.lifecycle.runtime.compose)
    implementation(libs.androidx.lifecycle.viewmodel.compose)
    implementation(libs.androidx.navigation.compose)
    implementation(libs.androidx.datastore.preferences)

    implementation(platform(libs.androidx.compose.bom))
    implementation(libs.androidx.compose.ui)
    implementation(libs.androidx.compose.ui.graphics)
    implementation(libs.androidx.compose.ui.tooling.preview)
    implementation(libs.androidx.compose.foundation)
    implementation(libs.androidx.compose.material3)
    implementation(libs.androidx.compose.material.icons.extended)
    implementation(libs.androidx.compose.adaptive)
    implementation(libs.androidx.compose.adaptive.layout)
    implementation(libs.androidx.compose.adaptive.navigation)
    debugImplementation(libs.androidx.compose.ui.tooling)

    implementation(libs.androidx.room.runtime)
    implementation(libs.androidx.room.ktx)
    ksp(libs.androidx.room.compiler)
    testImplementation(libs.androidx.room.testing)

    implementation(libs.coil.compose)
    implementation(libs.coil.network.okhttp)

    implementation(libs.okhttp)
    implementation(libs.kotlinx.coroutines.core)
    implementation(libs.kotlinx.coroutines.android)
    implementation(libs.kotlinx.serialization.json)

    implementation(libs.jsoup)
    implementation(libs.jsoupxpath)
    implementation(libs.json.path)
    implementation(libs.mozilla.rhino)
    implementation(libs.haze.core)
    implementation(libs.haze.materials)
    implementation(libs.backdrop)
    implementation(libs.capsule)
    implementation(libs.quick.chinese.transfer.core)
    implementation(libs.androidx.media)

    testImplementation(libs.junit)
    testImplementation(libs.kotlinx.coroutines.test)
    testImplementation(libs.robolectric)
}
