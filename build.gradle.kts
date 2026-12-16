plugins {
    kotlin("jvm") version "2.4.21"
    id("org.jetbrains.kotlin.plugin.serialization") version "2.4.21"
    application
}

group = "br.com.m1000.observacoes"
version = "1.0.0"

repositories {
    mavenCentral()
}

dependencies {
    // Ktor 3.6.2 (server Netty + Content Negotiation + Status Pages)
    implementation("io.ktor:ktor-server-core:3.6.2")
    implementation("io.ktor:ktor-server-netty:3.6.2")
    implementation("io.ktor:ktor-server-content-negotiation:3.6.2")
    implementation("io.ktor:ktor-serialization-kotlinx-json:3.6.2")
    implementation("io.ktor:ktor-server-status-pages:3.6.2")

    // Serializacao JSON (persistencia em arquivo + DTOs)
    implementation("org.jetbrains.kotlinx:kotlinx-serialization-json:1.11.0")

    // Testes: JUnit 5 + Ktor testApplication
    testImplementation("io.ktor:ktor-server-test-host:3.6.2")
    testImplementation("org.junit.jupiter:junit-jupiter:5.14.5")
    testRuntimeOnly("org.junit.platform:junit-platform-launcher:1.14.5")
}

application {
    mainClass.set("br.com.m1000.observacoes.MainKt")
}

// Bytecode alvo JVM 17, executado no JDK local (26 na maquina do autor).
// Nao usar jvmToolchain(17): ele exigiria um JDK 17 instalado/provisionado.
// Ver "Nota sobre versoes" no README.md.
java {
    sourceCompatibility = JavaVersion.VERSION_17
    targetCompatibility = JavaVersion.VERSION_17
}

kotlin {
    compilerOptions {
        jvmTarget.set(org.jetbrains.kotlin.gradle.dsl.JvmTarget.JVM_17)
    }
}

tasks.test {
    useJUnitPlatform()
    testLogging {
        events("passed", "skipped", "failed")
        showStandardStreams = false
    }
}
