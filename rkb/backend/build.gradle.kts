// RKB backend servisi (Gradle projesi :rkb-backend, klasör rkb/backend). Şimdilik iskelet.
// - HTTP API (WebFlux, 8080)
// - Bazı servisler için RBI backend'e bağımlıdır. Bağımlılık derleme zamanında değil, çalışma zamanında
//   HTTP iledir (RBI ve RKB farklı makinelere deploy edilir): adres rkb.rbi.base-url (env RBI_BASE_URL).
//   İstemci: com.seirs.rkb.external.rbi.RbiClient
//
// Plugin sürümleri ve ortak ayarlar (JDK 25, Kotlin derleyici seçenekleri, JUnit, jar) kök build.gradle.kts'dedir.
//   Çalıştırılabilir jar:  ./gradlew :rkb-backend:bootJar   -> rkb/backend/build/libs/rkb-backend-<version>.jar
//   Testler:               ./gradlew :rkb-backend:test
//
// Ortak kod :common modülünden gelir (hata modeli vb.). RBI ile DTO/sözleşme paylaşımı büyürse ayrı bir
// rbi/api-contract modülü açılabilir; rbi-backend'in kendisine (boot jar) proje bağımlılığı verilmemelidir.
plugins {
    id("org.springframework.boot")
    id("io.spring.dependency-management")
    kotlin("jvm")
    kotlin("plugin.spring")
}

dependencies {
    implementation(project(":common"))

    implementation("org.springframework.boot:spring-boot-starter-webflux")
    // Spring Boot 4: WebClient.Builder auto-config (codec, observability) ayrı modüldedir; RBI istemcisi için
    implementation("org.springframework.boot:spring-boot-starter-webclient")
    implementation("org.springframework.boot:spring-boot-starter-validation")
    implementation("org.springframework.boot:spring-boot-starter-actuator")
    implementation("org.jetbrains.kotlin:kotlin-reflect")
    implementation("org.jetbrains.kotlinx:kotlinx-coroutines-reactor")
    implementation("tools.jackson.module:jackson-module-kotlin")

    testImplementation("org.springframework.boot:spring-boot-starter-test")
    testImplementation("org.springframework.boot:spring-boot-starter-webflux-test")
    testImplementation("org.jetbrains.kotlin:kotlin-test-junit5")
    testImplementation("org.jetbrains.kotlinx:kotlinx-coroutines-test")
    testRuntimeOnly("org.junit.platform:junit-platform-launcher")
}
