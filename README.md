# Social Platform — Mikroservis Mimarisi

Gerçek zamanlı mesajlaşma ve sosyal ağ özellikleri sunan, event-driven mikroservis mimarisiyle kurulmuş bir sosyal medya platformu. Spring Boot 4, Java 25, Kafka, Redis, MongoDB, PostgreSQL ve MinIO kullanılarak geliştirildi.

## İçindekiler

- [Mimari Genel Bakış](#mimari-genel-bakış)
- [Servisler](#servisler)
- [Teknoloji Yığını](#teknoloji-yığını)
- [Gereksinimler](#gereksinimler)
- [Kurulum](#kurulum)
- [Çalıştırma Sırası](#çalıştırma-sırası)
- [Servis Portları](#servis-portları)
- [API Kullanımı](#api-kullanımı)
- [Event-Driven İletişim](#event-driven-iletişim)
- [İzleme Araçları](#i̇zleme-araçları)
- [Bilinen Sınırlamalar](#bilinen-sınırlamalar)

## Mimari Genel Bakış

```
                          ┌─────────────────┐
                          │   API Gateway    │  ← tüm istekler buradan girer
                          │   (port 8080)    │
                          └────────┬─────────┘
                                   │
                          ┌────────┴─────────┐
                          │  Eureka Server    │  ← servis keşfi
                          │   (port 8761)     │
                          └────────┬─────────┘
                                   │
        ┌──────────┬──────────────┼──────────────┬──────────────┐
        │          │              │              │              │
   User Service  Messaging   Feed Service   Notification    Media Service
   (port 8081)   (port 8082) (port 8083)    (port 8084)     (port 8085)
        │             │            │              │              │
   PostgreSQL      MongoDB    PostgreSQL       MongoDB        PostgreSQL
   (auth/JWT)      +WebSocket   +Redis        +WebSocket      +MinIO
        │             │            │              │              │
        └─────────────┴────────────┴──────────────┴──────────────┘
                                   │
                              Apache Kafka
                        (servisler arası event iletişimi)
```

Mimari, senkron (REST, Gateway üzerinden) ve asenkron (Kafka event'leri) iletişimi bir arada kullanır. Örneğin bir kullanıcı bir gönderiyi beğendiğinde, Feed Service bunu doğrudan Notification Service'e çağırmaz — bunun yerine bir `post.liked` event'i yayınlar, Notification Service bu event'i bağımsız olarak dinleyip bildirim üretir. Bu sayede servisler birbirinden gevşek bağlıdır (loosely coupled).

## Servisler

| Servis | Sorumluluk | Veritabanı | Öne Çıkan Özellikler |
|---|---|---|---|
| **Eureka Server** | Servis keşif merkezi | — | Tüm servislerin birbirini bulmasını sağlar |
| **API Gateway** | Tek giriş noktası, JWT doğrulama, yönlendirme | — | Spring Cloud Gateway (reaktif), global JWT filtresi |
| **User Service** | Kayıt, giriş, JWT üretimi, refresh token | PostgreSQL | Access/refresh token rotation, BCrypt, transactional outbox |
| **Feed Service** | Gönderi, beğeni, yorum | PostgreSQL + Redis | Redis cache, optimistic locking, Kafka event üretimi |
| **Messaging Service** | Gerçek zamanlı birebir/grup mesajlaşma | MongoDB | WebSocket/STOMP, JWT tabanlı handshake doğrulama |
| **Notification Service** | Bildirim üretimi ve anlık iletimi | MongoDB | Kafka consumer (4 farklı event tipini dinler), WebSocket push |
| **Media Service** | Dosya yükleme, thumbnail üretimi | PostgreSQL + MinIO | Async işleme (`@Async`), S3 uyumlu depolama |

## Teknoloji Yığını

- **Dil / Framework:** Java 25, Spring Boot 4.0.7, Spring Cloud 2025.1.0
- **Mesajlaşma Altyapısı:** Apache Kafka (event-driven iletişim)
- **Veritabanları:** PostgreSQL (User, Feed, Media), MongoDB (Messaging, Notification), Redis (Feed cache)
- **Depolama:** MinIO (S3 uyumlu nesne depolama)
- **Gerçek Zamanlı İletişim:** WebSocket + STOMP (Messaging, Notification)
- **Servis Keşfi:** Netflix Eureka
- **API Gateway:** Spring Cloud Gateway (WebFlux tabanlı, reaktif)
- **Kimlik Doğrulama:** JWT (jjwt kütüphanesi), BCrypt
- **Veritabanı Migrasyonu:** Flyway
- **Container:** Docker & Docker Compose (altyapı servisleri için)

## Gereksinimler

- JDK 25
- Maven 3.9+
- Docker Desktop (altyapı servisleri için: Postgres, Kafka, MongoDB, Redis, MinIO)
- ~7 GB boş disk alanı (Docker image'ları için)

## Kurulum

1. Bu repoyu klonla:
   ```bash
   git clone <repo-url>
   cd social-platform
   ```

2. Altyapı servislerini ayağa kaldır:
   ```bash
   cd infra
   docker compose up -d
   ```
   Bu komut şunları başlatır: PostgreSQL (×3, farklı portlarda), MongoDB, Redis, Kafka + Zookeeper, Kafka UI, MinIO, pgAdmin, Mongo Express.

3. Her mikroservisin `application.yml` dosyasındaki `security.jwt.secret` değerinin **tüm servislerde birebir aynı** olduğundan emin ol — JWT'yi bir servis imzalar, diğerleri doğrular, secret uyuşmazsa tüm istekler `401` döner.

## Çalıştırma Sırası

Servisler arasında bağımlılık olduğu için belirli bir sırayla başlatılmaları gerekir:

1. `infra/` → `docker compose up -d` (altyapı)
2. `eureka-server` → çalıştır, `http://localhost:8761` açıldığından emin ol
3. `user-service`, `messaging-service`, `feed-service`, `notification-service`, `media-service` → herhangi bir sırayla, paralel çalıştırılabilir
4. Eureka dashboard'unda (`localhost:8761`) 5 servisin de `UP` durumda listelendiğini doğrula
5. `api-gateway` → en son başlat

Bu sıradan sonra tüm istekler `http://localhost:8080` üzerinden tek noktadan yapılabilir.

## Servis Portları

| Servis | Port |
|---|---|
| Eureka Server | 8761 |
| API Gateway | 8080 |
| User Service | 8081 |
| Messaging Service | 8082 |
| Feed Service | 8083 |
| Notification Service | 8084 |
| Media Service | 8085 |
| PostgreSQL (user) | 5432 |
| PostgreSQL (feed) | 5433 |
| PostgreSQL (media) | 5434 |
| MongoDB | 27017 |
| Redis | 6379 |
| Kafka | 9092 |
| Kafka UI | 8090 |
| MinIO API / Console | 9000 / 9001 |
| pgAdmin | 5050 |
| Mongo Express | 8091 |

## API Kullanımı

Tüm istekler Gateway (`http://localhost:8080`) üzerinden yapılmalıdır.

**Kayıt / Giriş (JWT gerektirmez):**
```
POST /api/v1/auth/register
POST /api/v1/auth/login
POST /api/v1/auth/refresh
```

**Diğer tüm endpoint'ler `Authorization: Bearer <token>` header'ı gerektirir:**
```
POST   /api/v1/posts                          — gönderi oluştur
GET    /api/v1/posts                           — feed'i getir
POST   /api/v1/posts/{id}/like                 — beğen
POST   /api/v1/posts/{id}/comments             — yorum yap
GET    /api/v1/conversations/{id}/messages      — mesaj geçmişi
GET    /api/v1/notifications?userId=...        — bildirimleri getir
POST   /api/v1/media                           — dosya yükle (multipart/form-data)
```

**WebSocket uç noktaları (STOMP üzerinden):**
```
ws://localhost:8080/ws?token=<jwt>              — Messaging Service
ws://localhost:8080/ws-notifications?token=<jwt> — Notification Service
```

## Event-Driven İletişim

Servisler arası asenkron iletişim Kafka üzerinden yürür. Kullanılan topic'ler:

| Topic | Yayınlayan | Dinleyen |
|---|---|---|
| `user.registered` | User Service | Notification Service |
| `post.created` | Feed Service | — |
| `post.liked` | Feed Service | Notification Service |
| `post.commented` | Feed Service | Notification Service |
| `message.sent` | Messaging Service | Notification Service |
| `media.processed` | Media Service | — |

Event'ler Jackson 3 tabanlı `JacksonJsonSerializer`/`JacksonJsonDeserializer` ile serileştirilir. Servisler arası tip uyumluluğu, tam sınıf adı yerine **type mapping** (kısa takma isimler: `postLiked`, `userRegistered` vb.) ile sağlanır — böylece her servis event kayıtlarını kendi paketinde bağımsız tutabilir.

## İzleme Araçları

- **Kafka UI** (`localhost:8090`): Topic'leri, mesajları, consumer group'ları görsel olarak izle
- **MinIO Console** (`localhost:9001`): Yüklenen dosyaları ve thumbnail'leri görüntüle
- **pgAdmin** (`localhost:5050`): PostgreSQL veritabanlarını yönet
- **Mongo Express** (`localhost:8091`): MongoDB koleksiyonlarını görüntüle/düzenle
- **Eureka Dashboard** (`localhost:8761`): Hangi servislerin ayakta olduğunu gör

## Bilinen Sınırlamalar

Bu proje bir öğrenme/geliştirme ortamı için kurulmuştur, production'a taşınmadan önce şu noktalar ele alınmalı:

- Event contract'ları (record'lar) her serviste ayrı ayrı kopyalanmış durumda — ortak bir `common-events` modülüne taşınması, tutarlılığı garanti altına alır.
- Notification Service ve Messaging Service, tek instance için tasarlanmış in-memory STOMP broker'ı kullanıyor — yatay ölçekleme için RabbitMQ/Redis tabanlı external broker'a geçiş gerekir.
- Feed Service'teki cache invalidation stratejisi (`@CacheEvict(allEntries = true)`) basit tutulmuştur, yüksek trafikte daha granüler bir invalidation stratejisi (post bazlı) gerekir.
- JWT secret'lar `application.yml` içinde düz metin olarak tutuluyor — production'da Vault/AWS Secrets Manager gibi bir secret yönetim sistemine taşınmalı.
