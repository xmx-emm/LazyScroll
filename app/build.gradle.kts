import java.util.Properties

plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
}

// 发布签名凭据不入库：keystore.properties / release.keystore 均被 gitignore，
// 缺失时 assembleRelease 产出未签名 APK（CI 场景），本机存在时自动签名。
val keystorePropsFile = rootProject.file("keystore.properties")
val keystoreProps = Properties().apply {
    if (keystorePropsFile.exists()) keystorePropsFile.inputStream().use(::load)
}
// Keep module configuration independent of Kotlin DSL type-safe accessors: an offline
// AGP 9.0/Kotlin 2.2 cache may resolve plugin IDs while omitting the public API metadata.
// The Groovy bridge still uses the same Android/Kotlin extension properties and values.
val defaultProguardFile =
    (extensions.getByName("android") as groovy.lang.GroovyObject).invokeMethod(
        "getDefaultProguardFile",
        arrayOf("proguard-android-optimize.txt"),
    )

extensions.configure<Any>("android") {
    withGroovyBuilder {
        setProperty("namespace", "com.shortvideocontrol")
        setProperty("compileSdk", 34)
        "defaultConfig" {
            setProperty("applicationId", "com.shortvideocontrol")
            setProperty("minSdk", 24)
            setProperty("targetSdk", 34)
            setProperty("versionCode", 6)
            setProperty("versionName", "2.0.2")
            // 发布清单：GitHub 取最新正式 Release 的 latest.json 附件，Gitee 由同步工作流写入 updates 分支（见 RELEASING.md）
            "buildConfigField"("String", "UPDATE_GITHUB_MANIFEST", "\"https://github.com/xmx-emm/LazyScroll/releases/latest/download/latest.json\"")
            "buildConfigField"("String", "UPDATE_GITEE_MANIFEST", "\"https://gitee.com/mengxin_code/LazyScroll/raw/updates/latest.json\"")
        }
        if (keystorePropsFile.exists()) {
            "signingConfigs" {
                "create"("release") {
                    setProperty("storeFile", rootProject.file(keystoreProps.getProperty("storeFile")))
                    setProperty("storePassword", keystoreProps.getProperty("storePassword"))
                    setProperty("keyAlias", keystoreProps.getProperty("keyAlias"))
                    setProperty("keyPassword", keystoreProps.getProperty("keyPassword"))
                }
            }
        }
        val releaseSigningConfig = if (keystorePropsFile.exists()) {
            val signingConfigs = getProperty("signingConfigs") as groovy.lang.GroovyObject
            signingConfigs.invokeMethod("findByName", arrayOf("release"))
        } else {
            null
        }
        "buildTypes" {
            "release" {
                setProperty("minifyEnabled", true)
                setProperty("shrinkResources", true)
                "proguardFiles"(
                    defaultProguardFile,
                    "proguard-rules.pro",
                )
                setProperty("signingConfig", releaseSigningConfig)
            }
        }
        "compileOptions" {
            setProperty("sourceCompatibility", JavaVersion.VERSION_11)
            setProperty("targetCompatibility", JavaVersion.VERSION_11)
        }
        "buildFeatures" {
            setProperty("viewBinding", true)
            setProperty("buildConfig", true)
        }
    }
}
val kotlinExtension = extensions.getByName("kotlin") as groovy.lang.GroovyObject
val kotlinCompilerOptions = kotlinExtension.getProperty("compilerOptions") as groovy.lang.GroovyObject
@Suppress("UNCHECKED_CAST")
val kotlinJvmTarget = kotlinCompilerOptions.getProperty("jvmTarget") as org.gradle.api.provider.Property<Any>
val jvmTarget11 = Class.forName("org.jetbrains.kotlin.gradle.dsl.JvmTarget")
    .getField("JVM_11")
    .get(null)
kotlinJvmTarget.set(jvmTarget11)
dependencies {
    add("implementation", "androidx.core:core-ktx:1.12.0")
    add("implementation", "androidx.appcompat:appcompat:1.6.1")
    add("implementation", "com.google.android.material:material:1.11.0")
    add("implementation", "androidx.constraintlayout:constraintlayout:2.1.4")
    add("implementation", "androidx.recyclerview:recyclerview:1.3.2")
    add("testImplementation", "junit:junit:4.13.2")
    // JVM 单测使用真实 org.json（android.jar 中为桩实现）
    add("testImplementation", "org.json:json:20240303")
}
