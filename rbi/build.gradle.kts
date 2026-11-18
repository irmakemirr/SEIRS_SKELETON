// RBI backend servisi.
// - HTTP API (WebFlux, 8080): radar kayıtlarını listeleme/detay
// - Mesaj girişi (Reactor Netty): TCP 9000 (4 byte uzunluk önekli çerçeve), UDP 9001 (datagram başına mesaj)
// - Veri: MongoDB (reactive driver), koleksiyon radar_records
//
// Plugin sürümleri kök build.gradle.kts'de tanımlıdır.
//   Çalıştırılabilir jar:  ./gradlew :rbi:bootJar   -> rbi/build/libs/rbi-<version>.jar
//   Testler:               ./gradlew :rbi:test      (Testcontainers MongoDB; Docker gerekir)
plugins {
    id("org.springframework.boot")
    id("io.spring.dependency-management")
    kotlin("jvm")
    kotlin("plugin.spring")
}

group = "com.seirs"
version = "0.0.1-SNAPSHOT"

java {
    toolchain {
        languageVersion = JavaLanguageVersion.of(25)
    }
}

repositories {
    mavenCentral()
}

dependencies {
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

kotlin {
    compilerOptions {
        freeCompilerArgs.addAll("-Xjsr305=strict", "-Xannotation-default-target=param-property")
    }
}

tasks.withType<Test> {
    useJUnitPlatform()
}

// Sadece çalıştırılabilir (boot) jar üretilir; Dockerfile build/libs/rbi-*.jar ile tek dosya bekler
tasks.named<Jar>("jar") {
    enabled = false
}
