# RBI backend imajı.
#
# Build context: REPO KÖKÜ olmalı (Gradle wrapper ve kök build dosyaları kökte):
#   docker build -f rbi/backend/Dockerfile -t seirs-rbi-backend .
# The build includes common, the reference message codec, and the RBI backend.
#
# Çalışma zamanı ortam değişkenleri:
#   SPRING_MONGODB_URI   (zorunlu) örn. mongodb://user:pass@mongo:27017/radar?authSource=radar
# Portlar:
#   8080/tcp  HTTP API (+ /actuator/health)
#   9000/tcp  radar mesaj girişi, her mesaj 4 byte big-endian uzunluk önekli
#   9001/udp  radar mesaj girişi, datagram başına bir mesaj
# Ek ayarlar (Spring property, env ile override edilebilir): radar.ingest.* -> RADAR_INGEST_TCP_PORT vb.
#
# DevOps önerisi: imaj RBI makinesine ayrı deploy edilir; RKB backend bu servise HTTP ile (8080) erişir.
# RKB makinesinden 8080'e ağ erişimi (firewall/security group) açılmalı; 9000/9001 sadece radar kaynaklarına açık olmalı.

# ---- build ----
FROM eclipse-temurin:25-jdk AS build
WORKDIR /workspace
COPY gradlew settings.gradle.kts build.gradle.kts ./
COPY gradle gradle
COPY common/build.gradle.kts common/
COPY common/src common/src
COPY message-codec/build.gradle.kts message-codec/
COPY message-codec/src/main message-codec/src/main
COPY rbi/backend/build.gradle.kts rbi/backend/
COPY rbi/backend/src rbi/backend/src
# /root/.gradle (Gradle dağıtımı + bağımlılıklar) "radar-gradle" adlı BuildKit cache mount'unda tutulur:
# Dockerfile/kaynak değişse bile tekrar indirilmez; tüm backend imajları aynı cache'i paylaşır (id değiştirilirse
# her şey yeniden indirilir — kurumsal TLS proxy arkasında imaj içinde indirme başarısız olabilir)
# (BuildKit gerekir; Docker 20.10+ varsayılan).
# Docker VM belleği kısıtlı olabileceği için Kotlin ayrı daemon açmadan, sınırlı tek JVM'de derlenir.
# Testler imaj içinde koşmaz (Docker gerektirir); CI'da ayrıca ./gradlew :rbi-backend:test çalıştırılmalı.
RUN --mount=type=cache,id=radar-gradle,sharing=locked,target=/root/.gradle \
    chmod +x gradlew && ./gradlew --no-daemon \
      "-Dorg.gradle.jvmargs=-Xmx1g -XX:MaxMetaspaceSize=384m" \
      -Pkotlin.compiler.execution.strategy=in-process \
      :rbi-backend:bootJar -x test

# ---- runtime ----
FROM eclipse-temurin:25-jre
RUN groupadd --system app && useradd --system --gid app app
WORKDIR /app
COPY --from=build /workspace/rbi/backend/build/libs/rbi-backend-*.jar app.jar
USER app
EXPOSE 8080 9000/tcp 9001/udp
ENTRYPOINT ["java", "-jar", "/app/app.jar"]
