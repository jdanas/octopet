import java.io.File
import java.util.Properties

plugins {
    alias(libs.plugins.android.application)
    alias(libs.plugins.kotlin.compose)
}

data class UploadSigning(
    val storeFile: File,
    val storePassword: String,
    val keyAlias: String,
    val keyPassword: String,
)

fun resolveUploadSigning(): UploadSigning? {
    val envPath = providers.environmentVariable("UPLOAD_KEYSTORE_FILE").orNull?.trim().orEmpty()
    val envPassword = providers.environmentVariable("UPLOAD_KEYSTORE_PASSWORD").orNull.orEmpty()
    val hasEnvPath = envPath.isNotEmpty()
    val hasEnvPassword = envPassword.isNotEmpty()
    if (hasEnvPath != hasEnvPassword) {
        throw GradleException("Set both UPLOAD_KEYSTORE_FILE and UPLOAD_KEYSTORE_PASSWORD, or neither.")
    }
    if (hasEnvPath) {
        val file = rootProject.file(envPath)
        if (!file.isFile) {
            throw GradleException("UPLOAD_KEYSTORE_FILE does not exist: ${file.path}")
        }
        return UploadSigning(
            storeFile = file,
            storePassword = envPassword,
            keyAlias = "upload",
            keyPassword = envPassword,
        )
    }

    // Fallback for local signed builds: android/keystore.properties (ignored by git).
    val propsFile = rootProject.file("keystore.properties")
    if (!propsFile.isFile) return null

    val props = Properties().apply { propsFile.inputStream().use(::load) }
    fun requiredProp(name: String, trim: Boolean = true): String {
        val raw = props.getProperty(name).orEmpty()
        val value = if (trim) raw.trim() else raw
        if (value.isEmpty()) {
            throw GradleException("keystore.properties is missing required property: $name")
        }
        return value
    }

    val storeFile = rootProject.file(requiredProp("storeFile"))
    if (!storeFile.isFile) {
        throw GradleException("keystore.properties storeFile does not exist: ${storeFile.path}")
    }
    return UploadSigning(
        storeFile = storeFile,
        storePassword = requiredProp("storePassword", trim = false),
        keyAlias = requiredProp("keyAlias"),
        keyPassword = requiredProp("keyPassword", trim = false),
    )
}

val uploadSigning = resolveUploadSigning()
val appVersionCode = providers.gradleProperty("appVersionCode").orNull?.trim()?.toIntOrNull()
    ?.takeIf { it > 0 }
    ?: throw GradleException("appVersionCode in android/gradle.properties must be a positive integer.")

android {
    namespace = "com.octopet.app"
    compileSdk {
        version = release(37) { minorApiLevel = 1 }
    }

    defaultConfig {
        applicationId = "com.kadelabs.octopet"
        minSdk = libs.versions.minSdk.get().toInt()
        targetSdk = libs.versions.targetSdk.get().toInt()
        versionCode = appVersionCode
        versionName = "1.0"
    }

    signingConfigs {
        if (uploadSigning != null) create("upload") {
            storeFile = uploadSigning.storeFile
            storePassword = uploadSigning.storePassword
            keyAlias = uploadSigning.keyAlias
            keyPassword = uploadSigning.keyPassword
        }
    }

    buildTypes {
        release {
            isMinifyEnabled = true
            isShrinkResources = true
            proguardFiles(getDefaultProguardFile("proguard-android-optimize.txt"), "proguard-rules.pro")
            // The debug key makes a release build installable for testing. Google Play refuses it.
            signingConfig = signingConfigs.findByName("upload") ?: signingConfigs.getByName("debug")
        }
    }
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
    buildFeatures {
        compose = true
    }
}

dependencies {
    implementation(project(":shared"))
    implementation(libs.androidx.activity.compose)
}
