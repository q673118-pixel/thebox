import java.util.zip.GZIPInputStream

plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
    id("org.jetbrains.kotlin.plugin.compose")
}
android {
    namespace = "dev.thebox"
    compileSdk = 36
    defaultConfig {
        applicationId = "dev.thebox"
        minSdk = 29
        targetSdk = 35
        versionCode = 3
        versionName = "0.3.0"
    }
    buildFeatures { compose = true }
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
    kotlinOptions { jvmTarget = "17" }
    buildTypes {
        debug { isMinifyEnabled = false }
        release {
            isMinifyEnabled = true
            isShrinkResources = true
            // CI-only signing so the optimized APK can be installed for device testing.
            signingConfig = signingConfigs.getByName("debug")
            proguardFiles(getDefaultProguardFile("proguard-android-optimize.txt"), "proguard-rules.pro")
        }
    }
}

val generatedArtegraResources = layout.buildDirectory.dir("generated/artegra-font/res")
val unpackArtegraFont by tasks.registering {
    val compressedFont = layout.projectDirectory.file("src/main/fontdata/artegra.ttf.gz")
    inputs.file(compressedFont)
    outputs.dir(generatedArtegraResources)
    doLast {
        val output = generatedArtegraResources.get()
            .file("font/artegra_soft_global_bold_rounded.ttf").asFile
        output.parentFile.mkdirs()
        GZIPInputStream(compressedFont.asFile.inputStream()).use { input ->
            output.outputStream().use { stream -> input.copyTo(stream) }
        }
    }
}

android.sourceSets.getByName("main").res.srcDir(generatedArtegraResources)
tasks.named("preBuild").configure { dependsOn(unpackArtegraFont) }

dependencies {
    implementation(project(":core"))
    implementation(platform("androidx.compose:compose-bom:2026.04.01"))
    implementation("androidx.activity:activity-compose:1.12.0")
    implementation("androidx.compose.ui:ui")
    implementation("androidx.compose.ui:ui-graphics")
    implementation("androidx.compose.ui:ui-tooling-preview")
    implementation("androidx.compose.material3:material3")
    implementation("androidx.compose.foundation:foundation")
    implementation("androidx.lifecycle:lifecycle-runtime-compose:2.9.4")
    debugImplementation("androidx.compose.ui:ui-tooling")
    testImplementation("junit:junit:4.13.2")
}
