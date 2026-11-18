// SEIRS monorepo.
// Her servis kendi klasöründe bir Gradle modülüdür (src, build.gradle.kts, Dockerfile).
// Yeni servis eklemek için klasörünü oluşturup buraya include etmek yeterli.
rootProject.name = "seirs"

// RBI backend servisi (Kotlin, Spring Boot 4, reactive MongoDB)
include("rbi")