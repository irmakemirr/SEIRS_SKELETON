# RKB arayüzü (iskelet): statik HTML/JS, nginx ile sunulur. Build adımı yoktur.
# Build context: rkb/frontend/ klasörü (docker build -t seirs-rkb-frontend rkb/frontend)
#
# Ortam değişkenleri:
#   API_UPSTREAM  /api/ isteklerinin iletileceği RKB backend adresi (varsayılan http://rkb-backend:8080).
#                 Frontend yalnızca kendi backend'ine konuşur; RBI'ye erişim RKB backend üzerinden yapılır.
#                 Resolver notu için rbi/frontend/Dockerfile'a bakın.
FROM nginx:1.27-alpine
ENV API_UPSTREAM=http://rkb-backend:8080
COPY default.conf.template /etc/nginx/templates/default.conf.template
COPY public /usr/share/nginx/html
EXPOSE 80
