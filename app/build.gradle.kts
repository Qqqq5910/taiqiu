import org.jetbrains.kotlin.gradle.dsl.JvmTarget
import java.io.BufferedReader
import java.io.InputStreamReader
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Properties

plugins {
    alias(libs.plugins.android.application)
    alias(libs.plugins.kotlin.serialization)
    alias(libs.plugins.compose.compiler)
}

android {
    namespace = "com.apk.claw.android"
    compileSdk {
        version = release(36) {
            minorApiLevel = 1
        }
    }

    defaultConfig {
        applicationId = "com.apk.claw.android"
        minSdk = 28
        targetSdk = 36
        versionCode = 1
        versionName = "0.0.1"
        buildConfigField("String", "VERSION_INFO", getVersionGit())
        buildConfigField("String", "DEFAULT_LLM_API_KEY", "\"${getParameter("llmApiKey", "")}\"")
        testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"
    }

    installation {
        installOptions.addAll(listOf("-r", "-g"))
    }

    buildTypes {
        getByName("debug") {
            isMinifyEnabled = false
            isShrinkResources = false
            proguardFiles(
                getDefaultProguardFile("proguard-android-optimize.txt"),
                "proguard-rules.pro"
            )
        }

        release {
            isMinifyEnabled = true
            isShrinkResources = true
            signingConfig = signingConfigs.getByName("debug")
            proguardFiles(
                getDefaultProguardFile("proguard-android-optimize.txt"),
                "proguard-rules.pro"
            )
        }
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }

    buildFeatures {
        buildConfig = true
        compose = true
    }

    packaging {
        resources {
            excludes += setOf(
                "META-INF/DEPENDENCIES",
                "META-INF/LICENSE",
                "META-INF/LICENSE.txt",
                "META-INF/NOTICE",
                "META-INF/NOTICE.txt",
            )
        }
    }
}

kotlin {
    compilerOptions {
        jvmTarget.set(JvmTarget.JVM_17)
    }
}

dependencies {
    implementation(platform(libs.androidx.compose.bom))

    implementation(libs.androidx.activity.compose)
    implementation(libs.androidx.compose.ui)
    implementation(libs.androidx.compose.foundation)
    implementation(libs.androidx.compose.ui.tooling.preview)
    implementation(libs.androidx.compose.material3)
    implementation(libs.androidx.navigation.compose)
    implementation(libs.lifecycle.runtime.compose)
    implementation(libs.lifecycle.viewmodel.compose)

    implementation(libs.androidx.core.ktx)
    implementation(libs.androidx.appcompat)
    implementation(libs.material)
    implementation(libs.constraintlayout)
    implementation(libs.gson)

    implementation(libs.oapi.sdk)
    implementation(libs.dingtalk)

    implementation("org.eclipse.paho:org.eclipse.paho.client.mqttv3:1.2.5")

    implementation(libs.langchain4j.core)
    implementation(libs.langchain4j.http.client)
    implementation(libs.langchain4j.openai) {
        exclude(group = "dev.langchain4j", module = "langchain4j-http-client-jdk")
    }
    implementation(libs.langchain4j.anthropic) {
        exclude(group = "dev.langchain4j", module = "langchain4j-http-client-jdk")
    }
    implementation(libs.okhttp)
    implementation(libs.okhttp.logging)
    implementation(libs.retrofit)
    implementation(libs.retrofit.gson)
    implementation(libs.kotlinx.serialization.json)
    implementation(libs.retrofit.kotlinx.serialization)
    implementation(libs.utilcode)
    implementation(libs.ok2curl)
    implementation(libs.lifecycle.runtime)
    implementation(libs.lifecycle.viewmodel)
    implementation(libs.mmkv)
    implementation(libs.adapter)
    implementation(libs.glide)
    implementation(libs.glide.transformations)
    implementation(libs.floatingx)
    implementation(libs.floatingx.compose)

    implementation(libs.zxing)
    implementation(libs.nanohttpd)
    implementation(libs.mlkit.text.chinese)

    testImplementation(libs.junit)
    testImplementation("org.jetbrains.kotlinx:kotlinx-coroutines-test:1.11.0")
    androidTestImplementation(platform(libs.androidx.compose.bom))
    androidTestImplementation(libs.androidx.junit)
    androidTestImplementation(libs.androidx.espresso.core)
    androidTestImplementation("androidx.compose.ui:ui-test-junit4")

    debugImplementation(libs.androidx.compose.ui.tooling)
    debugImplementation(libs.androidx.compose.ui.test.manifest)
}

androidComponents {
    onVariants { variant ->
        variant.outputs.forEach { output ->
            if (output is com.android.build.api.variant.impl.VariantOutputImpl) {
                val versionName = android.defaultConfig.versionName ?: "0.0.0"
                val fileName = "SwarmClaw_v${versionName}_${getDateTime()}.apk"
                println("output file name: $fileName")
                output.outputFileName.set(fileName)
            }
        }
    }
}

fun getVersionGit(): String {
    val process1 = Runtime.getRuntime().exec("git rev-parse --abbrev-ref HEAD")
    val reader1 = BufferedReader(InputStreamReader(process1.inputStream))
    val branch = reader1.readLine()?.trim()
    reader1.close()

    val process2 = Runtime.getRuntime().exec("git rev-parse HEAD")
    val reader2 = BufferedReader(InputStreamReader(process2.inputStream))
    val sha1 = reader2.readLine()?.trim()
    reader2.close()
    return "\"${branch}_${sha1}\""
}

fun getDateTime(): String {
    val df = SimpleDateFormat("yyyyMMdd_HHmmss")
    return df.format(Date())
}

fun getParameter(key: String, defaultValue: String): String {
    var value = defaultValue
    if (project.hasProperty(key)) {
        val property = project.properties[key] as String?
        if (!property.isNullOrEmpty()) {
            value = property
            println("get property[$key]from project:${maskParameterForLog(key, value)}")
            return value
        }
    }
    val localPropertiesFile = project.rootProject.file("local.properties")
    val localProperties = Properties()
    if (localPropertiesFile.exists()) {
        localProperties.load(localPropertiesFile.inputStream())
        if (localProperties.containsKey(key)) {
            val property = localProperties[key] as String?
            if (!property.isNullOrEmpty()) {
                value = property
                println("get property[$key]from local:${maskParameterForLog(key, value)}")
                return value
            }
        }
    }
    println("get property[$key] from default:${maskParameterForLog(key, value)}")
    return value
}

fun maskParameterForLog(key: String, value: String): String {
    val sensitive = key.contains("key", ignoreCase = true) ||
        key.contains("token", ignoreCase = true) ||
        key.contains("secret", ignoreCase = true) ||
        key.contains("password", ignoreCase = true)
    if (!sensitive || value.isEmpty()) return value
    return if (value.length <= 8) "****" else value.take(4) + "****" + value.takeLast(4)
}
