plugins {
    alias(libs.plugins.kotlin.jvm)
    alias(libs.plugins.kotlin.serialization)
}

java {
    sourceCompatibility = JavaVersion.VERSION_17
    targetCompatibility = JavaVersion.VERSION_17
}

kotlin {
    compilerOptions {
        jvmTarget.set(org.jetbrains.kotlin.gradle.dsl.JvmTarget.JVM_17)
    }
}

dependencies {
    api(libs.kotlinx.serialization.json)
    testImplementation(libs.kotlin.test)
    testImplementation(libs.junit)
}

tasks.test {
    systemProperty("lifedroid.docsDir", rootProject.file("docs").absolutePath)
    val update = providers.gradleProperty("lifedroid.updateDocs").orElse("false")
    systemProperty("lifedroid.updateDocs", update.get())
    // Docs are inputs so that the test reruns when they are edited by hand.
    inputs.dir(rootProject.file("docs")).withPropertyName("docs").optional()
}
