# RBI kayıt arayüzü: statik HTML/JS, nginx ile sunulur. Build adımı yoktur.
# Build context: rbi/frontend/ klasörü (docker build -t seirs-rbi-frontend rbi/frontend)
#
# Ortam değişkenleri:
#   API_UPSTREAM  /api/ isteklerinin iletileceği RBI backend adresi (varsayılan http://rbi-backend:8080).
#                 Başlangıçta envsubst ile default.conf.template'e yazılır; adres istek anında çözülür,
#                 resolver olarak Docker'ın gömülü DNS'i (127.0.0.11) kullanılır.
#                 Docker dışı ortamda (ör. Kubernetes) şablondaki resolver satırı ortama göre değiştirilmelidir.
FROM nginx:1.27-alpine
ENV API_UPSTREAM=http://rbi-backend:8080
COPY default.conf.template /etc/nginx/templates/default.conf.template
COPY public /usr/share/nginx/html
EXPOSE 80
