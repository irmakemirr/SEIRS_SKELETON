// Kök build: sadece plugin sürümlerini tek yerde tanımlar, kendisi bir şey derlemez.
// Modüller (örn. rbi/build.gradle.kts) bu plugin'leri sürüm vermeden uygular.
//
// Gereksinimler: JDK 25 (Gradle toolchain), Gradle wrapper ile gelen sürüm (gradle/wrapper/gradle-wrapper.properties).
//   Derleme:  ./gradlew :rbi:bootJar      -> rbi/build/libs/rbi-<version>.jar
//   Test:     ./gradlew :rbi:test         (Testcontainers ile MongoDB; Docker gerekir)
plugins {
    id("org.springframework.boot") version "4.1.2" apply false
    id("io.spring.dependency-management") version "1.1.7" apply false
    kotlin("jvm") version "2.3.21" apply false
    kotlin("plugin.spring") version "2.3.21" apply false
}
