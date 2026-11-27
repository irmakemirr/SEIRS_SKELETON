// Kök build: plugin sürümlerini tek yerde tanımlar ve tüm Kotlin modüllerinin (backend'ler + common)
// ortak ayarlarını (JDK, derleyici seçenekleri, test, jar) uygular. Kendisi bir şey derlemez.
// Modüller (rbi/backend, rkb/backend) plugin'leri sürüm vermeden uygular; sadece bağımlılıklarını yazar.
//
// Gereksinimler: JDK 25 (Gradle toolchain), Gradle wrapper ile gelen sürüm (gradle/wrapper/gradle-wrapper.properties).
//   Tümünü derle:  ./gradlew build                 (testler Testcontainers kullanır; Docker gerekir)
//   RBI jar:       ./gradlew :rbi-backend:bootJar  -> rbi/backend/build/libs/rbi-backend-<version>.jar
//   RKB jar:       ./gradlew :rkb-backend:bootJar  -> rkb/backend/build/libs/rkb-backend-<version>.jar
//   Test:          ./gradlew :rbi-backend:test  /  ./gradlew :rkb-backend:test  /  ./gradlew :common:test
//
// DevOps önerisi (CI): ürünler farklı makinelere ayrı deploy edildiği için pipeline'lar path filtresiyle
// ayrılabilir: rbi/** -> :rbi-backend:build + rbi imajları, rkb/** -> :rkb-backend:build + rkb imajları.
// common/** ve kök Gradle dosyaları (settings/build.gradle.kts, gradle/**) değiştiğinde ikisi de tetiklenmeli.
import org.jetbrains.kotlin.gradle.dsl.KotlinJvmProjectExtension

plugins {
    id("org.springframework.boot") version "4.1.2" apply false
    id("io.spring.dependency-management") version "1.1.7" apply false
    kotlin("jvm") version "2.3.21" apply false
    kotlin("plugin.spring") version "2.3.21" apply false
}

subprojects {
    group = "com.seirs"
    version = "0.0.1-SNAPSHOT"

    repositories {
        mavenCentral()
    }

    plugins.withId("org.jetbrains.kotlin.jvm") {
        extensions.configure<JavaPluginExtension> {
            toolchain {
                languageVersion = JavaLanguageVersion.of(25)
            }
        }
        extensions.configure<KotlinJvmProjectExtension> {
            compilerOptions {
                freeCompilerArgs.addAll("-Xjsr305=strict", "-Xannotation-default-target=param-property")
            }
        }
        tasks.withType<Test>().configureEach {
            useJUnitPlatform()
        }
    }

    plugins.withId("org.springframework.boot") {
        // Sadece çalıştırılabilir (boot) jar üretilir; Dockerfile'lar build/libs/<proje>-*.jar ile tek dosya bekler.
        // Boot plugin'i java'dan önce uygulandığı için jar görevi java plugin'i gelince yapılandırılır.
        plugins.withType<JavaPlugin> {
            tasks.named<Jar>("jar") {
                enabled = false
            }
        }
    }
}
