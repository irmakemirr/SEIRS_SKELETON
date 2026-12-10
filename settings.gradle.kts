// SEIRS monorepo.
//
// Klasör yapısı (ürün / katman):
//   rbi/backend   -> Gradle projesi :rbi-backend   (Kotlin, Spring Boot 4, reactive MongoDB)
//   rbi/frontend  -> statik arayüz (nginx), Gradle dışı
//   rkb/backend   -> Gradle projesi :rkb-backend   (Kotlin, Spring Boot 4) — bazı servisler için RBI backend'e HTTP ile bağımlı
//   rkb/frontend  -> statik arayüz (nginx), Gradle dışı
//   common        -> Gradle projesi :common         (ortak Kotlin kütüphanesi; tüm backend'ler kullanır)
//   message-codec -> Gradle project :message-codec  (reference wire codec and message catalog)
//
// Proje adları klasörden bağımsız ve benzersiz tutulur (":rbi-backend", ":rkb-backend"):
// IntelliJ modül adları ve jar adları çakışmaz, görevler kısa yazılır (./gradlew :rkb-backend:bootRun).
// Yeni servis eklemek için aşağıdaki listeye "proje adı" to "klasör" satırı eklemek yeterli.
rootProject.name = "seirs"

val modules = mapOf(
    "rbi-backend" to "rbi/backend",
    "rkb-backend" to "rkb/backend",
    // Ortak kütüphane (boot jar değil, düz jar): backend'ler implementation(project(":common")) ile kullanır
    "common" to "common",
    "message-codec" to "message-codec",
)

modules.forEach { (name, dir) ->
    // Docker imajları build context'e yalnızca kendi modülünü kopyalar (örn. rbi/Dockerfile rkb/'yi görmez).
    // Gradle 9 olmayan klasörlü projeye izin vermediği için, klasörü bulunmayan modül atlanır.
    // Yerelde/CI'da tüm klasörler mevcut olduğundan her şey dahil edilir.
    if (file(dir).isDirectory) {
        include(name)
        project(":$name").projectDir = file(dir)
    }
}
