// Ortak kütüphane (Gradle projesi :common, klasör common/). RBI ve RKB backend'leri tarafından kullanılır.
// Çalıştırılabilir değildir: Spring Boot plugin'i uygulanmaz, düz jar üretir.
//
// Ne konur:   ürünlerden bağımsız, birden fazla backend'in ihtiyaç duyduğu kod
//             (API hata modeli/ProblemDetail, ortak web/HTTP istemci ayarları, ortak yardımcılar).
// Ne konmaz:  ürüne özgü iş mantığı ve domain modeli (rbi/ veya rkb/ altında kalır).
//             RBI'nin RKB'ye sunduğu API sözleşmesi (DTO'lar) büyürse rbi/api-contract gibi ayrı bir modül
//             daha uygun olur: RBI sözleşmesi değiştiğinde ilgisiz backend'ler yeniden build edilmez.
//
// Spring bileşenleri auto-configuration ile gelir (META-INF/spring/...AutoConfiguration.imports);
// kullanan uygulamanın component scan paketine bağlı değildir.
//
// Kullanım:  dependencies { implementation(project(":common")) }
// Test:      ./gradlew :common:test
import org.springframework.boot.gradle.plugin.SpringBootPlugin

plugins {
    `java-library`
    id("io.spring.dependency-management")
    kotlin("jvm")
    kotlin("plugin.spring")
}

// Sürümler Spring Boot BOM'undan gelir (kök build.gradle.kts'deki boot plugin sürümüyle aynı)
dependencyManagement {
    imports {
        mavenBom(SpringBootPlugin.BOM_COORDINATES)
    }
}

dependencies {
    // Public API'de görünen tipler (ProblemDetail, HttpStatus) -> api
    api("org.springframework:spring-web")
    api("tools.jackson.core:jackson-databind")
    implementation("org.springframework.boot:spring-boot-autoconfigure")
    implementation("org.jetbrains.kotlin:kotlin-reflect")
    implementation("org.slf4j:slf4j-api")

    testImplementation("org.springframework.boot:spring-boot-starter-test")
    testImplementation("org.jetbrains.kotlin:kotlin-test-junit5")
    testRuntimeOnly("org.junit.platform:junit-platform-launcher")
}
