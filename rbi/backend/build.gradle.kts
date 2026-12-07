// RBI backend servisi (Gradle projesi :rbi-backend, klasör rbi/backend).
// - HTTP API (WebFlux, 8080): radar kayıtlarını listeleme/detay
// - Mesaj girişi (Reactor Netty): TCP 9000 (4 byte uzunluk önekli çerçeve), UDP 9001 (datagram başına mesaj)
// - Veri: MongoDB (reactive driver), koleksiyon radar_records
//
// Plugin sürümleri ve ortak ayarlar (JDK 25, Kotlin derleyici seçenekleri, JUnit, jar) kök build.gradle.kts'dedir.
//   Çalıştırılabilir jar:  ./gradlew :rbi-backend:bootJar   -> rbi/backend/build/libs/rbi-backend-<version>.jar
//   Testler:               ./gradlew :rbi-backend:test      (Testcontainers MongoDB; Docker gerekir)
plugins {
    id("org.springframework.boot")
    id("io.spring.dependency-management")
    kotlin("jvm")
    kotlin("plugin.spring")
}

kotlin.sourceSets.named("main") {
    kotlin.srcDir("../message-parser/src/main/kotlin")
}

dependencies {
    implementation(project(":common"))

    implementation("org.springframework.boot:spring-boot-starter-webflux")
    implementation("org.springframework.boot:spring-boot-starter-data-mongodb-reactive")
    implementation("org.springframework.boot:spring-boot-starter-validation")
    implementation("org.springframework.boot:spring-boot-starter-actuator")
    implementation("org.jetbrains.kotlin:kotlin-reflect")
    implementation("org.jetbrains.kotlinx:kotlinx-coroutines-reactor")
    implementation("tools.jackson.module:jackson-module-kotlin")

    testImplementation("org.springframework.boot:spring-boot-starter-test")
    testImplementation("org.springframework.boot:spring-boot-starter-webflux-test")
    testImplementation("org.springframework.boot:spring-boot-testcontainers")
    testImplementation("org.testcontainers:testcontainers-junit-jupiter")
    testImplementation("org.testcontainers:testcontainers-mongodb")
    testImplementation("org.jetbrains.kotlin:kotlin-test-junit5")
    testImplementation("org.jetbrains.kotlinx:kotlinx-coroutines-test")
    testRuntimeOnly("org.junit.platform:junit-platform-launcher")
}
