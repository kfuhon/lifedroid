plugins {
    alias(libs.plugins.android.application)
    alias(libs.plugins.kotlin.compose)
    alias(libs.plugins.kotlin.serialization)
}

android {
    namespace = "org.lifedroid"
    compileSdk {
        version = release(37) {
            minorApiLevel = 2
        }
    }

    defaultConfig {
        applicationId = "org.lifedroid"
        minSdk = 26
        targetSdk = 36
        // Release builds pass the version from the git tag (see .github/workflows/release.yml).
        versionName = providers.gradleProperty("lifedroid.versionName").orElse("0.1.0").get()
        versionCode = providers.gradleProperty("lifedroid.versionCode").orElse("1").get().toInt()

        // Dropbox app key used when the user has not configured their own. Not a secret
        // (PKCE authorization has no client secret). Set with -Plifedroid.dropboxAppKey=... or
        // in ~/.gradle/gradle.properties.
        val dropboxAppKey = providers.gradleProperty("lifedroid.dropboxAppKey").orElse("").get()
        buildConfigField("String", "DROPBOX_APP_KEY", "\"$dropboxAppKey\"")

        // Public web address of docs/PRIVACY.md, shown in the app. Google Play requires one.
        val privacyPolicyUrl = providers.gradleProperty("lifedroid.privacyPolicyUrl").orElse("").get()
        buildConfigField("String", "PRIVACY_POLICY_URL", "\"$privacyPolicyUrl\"")
    }

    // Release signing from Gradle properties or environment variables, never from the repository:
    // lifedroid.signing.storeFile / storePassword / keyAlias / keyPassword, or
    // LIFEDROID_SIGNING_STORE_FILE / _STORE_PASSWORD / _KEY_ALIAS / _KEY_PASSWORD.
    fun signing(name: String) = providers.gradleProperty("lifedroid.signing.$name")
        .orElse(providers.environmentVariable("LIFEDROID_SIGNING_" + name.replace(Regex("([A-Z])"), "_$1").uppercase()))
        .orNull
    val storeFile = signing("storeFile")
    if (storeFile != null) {
        signingConfigs.create("release") {
            this.storeFile = file(storeFile)
            storePassword = signing("storePassword")
            keyAlias = signing("keyAlias")
            keyPassword = signing("keyPassword")
        }
    }

    buildTypes {
        release {
            signingConfigs.findByName("release")?.let { signingConfig = it }
            isMinifyEnabled = true
            isShrinkResources = true
            proguardFiles(getDefaultProguardFile("proguard-android-optimize.txt"), "proguard-rules.pro")
        }
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }

    buildFeatures {
        compose = true
        buildConfig = true
    }
}

kotlin {
    compilerOptions {
        jvmTarget.set(org.jetbrains.kotlin.gradle.dsl.JvmTarget.JVM_17)
    }
}

dependencies {
    implementation(project(":core"))
    implementation(platform(libs.compose.bom))
    implementation(libs.compose.material3)
    implementation(libs.compose.ui)
    implementation(libs.compose.material.icons)
    implementation(libs.androidx.activity.compose)
    implementation(libs.androidx.core.ktx)
    implementation(libs.androidx.lifecycle.runtime.compose)
    implementation(libs.androidx.work.runtime)
    implementation(libs.kotlinx.coroutines.android)
    implementation(libs.okhttp)

    testImplementation(libs.junit)
    testImplementation(libs.kotlin.test)
    testImplementation(libs.kotlinx.coroutines.test)
    testImplementation(libs.okhttp.mockwebserver)
}
