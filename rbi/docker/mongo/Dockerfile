# RBI için MongoDB imajı: resmi mongo imajı + uygulama kullanıcısını oluşturan init script'i.
# Script bind mount yerine imaja gömülür; Docker Desktop'ta host klasör paylaşımı (file sharing) gerekmez.
# Build context: rbi/docker/mongo (compose otomatik build eder).
#
# mongo-init.js yalnızca ilk açılışta (boş /data/db volume'unda) çalışır; ortam değişkenleri
# MONGO_INITDB_DATABASE, MONGO_APP_USERNAME, MONGO_APP_PASSWORD compose'tan gelir.
#
# DevOps önerisi: prod'da yönetilen Mongo / ayrı kurulum kullanılacaksa bu imaj sadece yerel/test içindir;
# uygulama kullanıcısı (radar DB'sinde readWrite) orada aynı yetkiyle oluşturulmalıdır.
FROM mongo:8.0
COPY mongo-init.js /docker-entrypoint-initdb.d/mongo-init.js
