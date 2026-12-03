# SEIRS container diyagramı

RBI ve RKB ayrı Docker Compose ağlarında çalışır. Asıl intranet projesindeki MRY, Docker dışında çalışan ve TCP 8081 dinleyen bir sunucudur.

```mermaid
flowchart TB
    User["Kullanıcı tarayıcısı"]

    subgraph RKB["RKB · Docker Compose ağı"]
        direction TB
        RKB_FE["rkb-frontend<br/>Nginx · 80"]
        RKB_BE["rkb-backend<br/>Spring Boot · 8080"]
        RKB_FE -->|"HTTP 8080 · /api/"| RKB_BE
    end

    subgraph RBI["RBI · Docker Compose ağı"]
        direction TB
        RBI_FE["rbi-frontend<br/>Nginx · 80"]
        RBI_BE["rbi-backend<br/>Spring Boot · 8080"]
        DB[("MongoDB · 27017")]
        VOL[("mongo-data")]

        RBI_FE -->|"HTTP 8080 · /api/"| RBI_BE
        RBI_BE -->|"TCP 27017"| DB
        DB ---|"/data/db"| VOL
    end

    MRY["MRY · Docker dışında<br/>TCP sunucusu · 8081"]

    User -->|"HTTP 3001"| RKB_FE
    User -->|"HTTP 3000"| RBI_FE
    RKB_BE -->|"HTTP · RBI_BASE_URL"| RBI_BE
    RBI_BE -.->|"Asıl proje · TCP 8081"| MRY
```

Referans projede `rbi-backend`, simülatör verisi için TCP **9000** ve UDP **9001** dinler. RKB, RBI API’sine Docker hostunda yayımlanan port üzerinden erişir. [RBI Compose](../rbi/docker-compose.yml) · [RKB Compose](../rkb/docker-compose.yml)

Kesik ok, asıl projede `rbi-backend`’in **MRY:8081** bağlantısını başlattığı varsayımını gösterir.
