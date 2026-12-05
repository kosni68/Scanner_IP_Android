import org.jetbrains.kotlin.gradle.dsl.JvmTarget

plugins {
    `java-library`
    alias(libs.plugins.kotlin.jvm)
}

// Bytecode Java 17 : lisible par l'application Android comme par un PC.
java {
    sourceCompatibility = JavaVersion.VERSION_17
    targetCompatibility = JavaVersion.VERSION_17
}

kotlin {
    compilerOptions {
        jvmTarget.set(JvmTarget.JVM_17)
    }
}

dependencies {
    api(libs.kotlinx.coroutines.core)
    // Lecture des réponses JSON des modules Shelly (JsonElement, sans plugin).
    implementation(libs.kotlinx.serialization.json)

    testImplementation(libs.kotlin.test.junit)
    testImplementation(libs.junit)
    testImplementation(libs.kotlinx.coroutines.test)
}

// Scan depuis un PC, pour essayer le moteur sur un vrai réseau :
// ./gradlew :core:scan --args="192.168.1.0/24"
tasks.register<JavaExec>("scan") {
    group = "application"
    description = "Scanne un réseau local depuis ce PC (ex. --args=\"192.168.1.0/24 --dns 192.168.1.254\")."
    classpath = sourceSets["main"].runtimeClasspath
    mainClass.set("io.github.kosni68.scannerip.core.CliKt")
    // Accents lisibles dans la console, quel que soit le système.
    jvmArgs("-Dstdout.encoding=UTF-8", "-Dstderr.encoding=UTF-8")
}
