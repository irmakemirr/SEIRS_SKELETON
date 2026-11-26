# RKB backend imajı.
#
# Build context: REPO KÖKÜ olmalı (Gradle wrapper ve kök build dosyaları kökte):
#   docker build -f rkb/backend/Dockerfile -t seirs-rkb-backend .
# Yalnızca rkb/backend kopyalanır; settings.gradle.kts klasörü olmayan modülleri (rbi/...) atlar.
# (İleride ortak bir sözleşme modülü eklenirse onun klasörü de buraya COPY edilmelidir.)
#
# Çalışma zamanı ortam değişkenleri:
#   RBI_BASE_URL  (zorunlu) RBI backend kök adresi, örn. http://rbi-backend:8080 (compose) / https://rbi.<ortam>
# Portlar:
#   8080/tcp  HTTP API (+ /actuator/health — RBI'ye bağlı değildir)
#
# DevOps önerisi: RKB, RBI'den farklı makineye deploy edilir. RBI_BASE_URL ortam bazında (secret/config)
# verilmeli; RKB makinesinden RBI 8080'e erişim açılmalı. Ürünler arası trafik için TLS / servis kimlik
# doğrulaması (mTLS ya da token) değerlendirilmeli.

# ---- build ----
FROM eclipse-temurin:25-jdk AS build
WORKDIR /workspace
COPY gradlew settings.gradle.kts build.gradle.kts ./
COPY gradle gradle
COPY rkb/backend/build.gradle.kts rkb/backend/
COPY rkb/backend/src rkb/backend/src
# Gradle önbelleği rbi/backend/Dockerfile ile aynı "radar-gradle" cache mount'unu paylaşır (id değiştirilmemeli).
# Testler imaj içinde koşmaz; CI'da ayrıca ./gradlew :rkb-backend:test çalıştırılmalı.
RUN --mount=type=cache,id=radar-gradle,sharing=locked,target=/root/.gradle \
    chmod +x gradlew && ./gradlew --no-daemon \
      "-Dorg.gradle.jvmargs=-Xmx1g -XX:MaxMetaspaceSize=384m" \
      -Pkotlin.compiler.execution.strategy=in-process \
      :rkb-backend:bootJar -x test

# ---- runtime ----
FROM eclipse-temurin:25-jre
RUN groupadd --system app && useradd --system --gid app app
WORKDIR /app
COPY --from=build /workspace/rkb/backend/build/libs/rkb-backend-*.jar app.jar
USER app
EXPOSE 8080
ENTRYPOINT ["java", "-jar", "/app/app.jar"]
