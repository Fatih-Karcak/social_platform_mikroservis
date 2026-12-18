# halka — Mikroservis Sosyal Platform

Gönderi, beğeni, yorum, takip, gerçek zamanlı mesajlaşma ve anlık bildirim sunan; **Spring Boot 4 / Java 25** mikroservisleri ve **React 19 + TypeScript** önyüzünden oluşan, olay güdümlü (event-driven) bir sosyal platform.

- [Mimari](#mimari)
- [Hızlı başlangıç](#hızlı-başlangıç)
- [Geliştirme ortamı](#geliştirme-ortamı)
- [Güvenlik modeli](#güvenlik-modeli)
- [API](#api)
- [Olaylar (Kafka)](#olaylar-kafka)
- [Ölçeklenebilirlik ve doğruluk](#ölçeklenebilirlik-ve-doğruluk)
- [Test ve CI](#test-ve-ci)
- [İşletim, mesajlaşma ve performans belgeleri](#belgeler)
- [Bilinen sınırlamalar / yol haritası](#bilinen-sınırlamalar--yol-haritası)

## Mimari

```
 Tarayıcı ──HTTPS──▶ web (nginx: SPA + CSP + ters vekil)        ← dışarı açılan TEK port
                         │  /api/*  /ws/*  (aynı origin, CORS yok)
                         ▼
                    API Gateway ── Redis (rate limit)
        JWT doğrulama · X-User-Id ezme · güvenlik başlıkları · X-Request-Id
                         │ lb:// (Eureka)
   ┌──────────────┬──────┴───────┬───────────────┬────────────────┐
 user-service  feed-service  messaging-service  notification-svc  media-service
 PostgreSQL    PostgreSQL    MongoDB + STOMP    MongoDB + STOMP   PostgreSQL + MinIO
   │               ▲   │          │                  ▲                 │
   └── user.* ─────┘   └ post.* ─────────────────────┘◀── media.processed
                         Apache Kafka 4 (KRaft)   ·   Redis pub/sub: servisler arası gerçek zamanlı fanout
```

| Servis | Sorumluluk | Depo |
|---|---|---|
| **api-gateway** (8080) | Tek giriş noktası, JWT doğrulama, kimlik başlıklarının sunucu tarafında üretilmesi, IP/kullanıcı bazlı rate limit, güvenlik başlıkları | Redis |
| **user-service** (8081) | Kayıt, giriş, refresh token rotation, profil, arama, takip | PostgreSQL |
| **feed-service** (8083) | Gönderi, beğeni, yorum, “Herkes / Takip ettiklerin” akışı (keyset sayfalama) | PostgreSQL |
| **media-service** (8085) | Görsel yükleme, doğrulama, metadata temizleme, küçük resim | PostgreSQL + MinIO |
| **messaging-service** (8082) | Birebir / grup sohbet, okundu bilgisi, STOMP | MongoDB |
| **notification-service** (8084) | Kafka olaylarından bildirim üretimi, anlık iletim | MongoDB |
| **eureka-server** (8761) | Servis keşfi | — |
| **frontend** (web) | React 19, TypeScript, TanStack Query, Tailwind 4, Vite | — |

## Hızlı başlangıç

Gereksinim: Docker (Compose v2).

Rastgele parolalar ve ES256 JWT anahtar çifti içeren `.env` üretin (var olan dosyanın üzerine yazmaz):

```bash
./scripts/generate-env.sh
```

```bash
docker compose up -d --build --wait
```

Uygulama: <http://localhost:3000>. Yalnızca `web` servisi dışarıya açılır; veritabanları, Kafka, Redis ve iç servisler izole `backend` ağındadır.

Yönetim araçları (yalnızca `127.0.0.1`'e bağlanır):

```bash
docker compose --profile tools up -d
```

Kafka UI: <http://127.0.0.1:8090>, Mongo Express: <http://127.0.0.1:8091>.

> MinIO resmi Docker imajı yayınlamayı bıraktı; varsayılan, bakımı süren topluluk derlemesi `pgsty/minio:RELEASE.2026-08-04T00-00-00Z` (sürüm etiketiyle sabit). İsterseniz `.env` içinde `MINIO_IMAGE` ile S3 uyumlu başka bir imaj seçebilirsiniz.

## Geliştirme ortamı

Altyapıyı Docker'da, servisleri IDE'den çalıştırmak için önce altyapı servislerini başlatın, sonra her servisi `mvn spring-boot:run` ile çalıştırın (varsayılan ayarlar `localhost`'u gösterir; tümü ortam değişkenleriyle değiştirilebilir):

```bash
docker compose up -d postgres mongo redis kafka minio eureka-server
```

Backend tek bir Maven reaktörüdür (`platform-common` ortak modülü + servisler). Tüm testler (birim + Docker gerektiren Testcontainers entegrasyon testleri):

```bash
mvn -B verify
```

Tek servis (ortak modülle birlikte):

```bash
mvn -B -pl messaging-service -am verify
```

Önyüz (Vite, `/api` ve `/ws` isteklerini `localhost:8080`'deki gateway'e vekiller):

```bash
cd frontend && npm ci && npm run dev
```

## Güvenlik modeli

| Konu | Uygulama |
|---|---|
| **Access token** | 15 dk ömürlü **ES256** JWT (`kid`, `iss`, `type=access`, `jti`, 30 sn saat kayması toleransı). Özel anahtar yalnızca user-service'te; diğer servisler yalnızca public anahtarla doğrular, `kid` ile kesintisiz anahtar rotasyonu ([docs/operations.md](docs/operations.md)). `logout-all` ve refresh token yeniden kullanımı, Redis'teki "bu andan önceki token'lar geçersiz" kaydıyla mevcut access token'ları da tüm servislerde iptal eder. Tarayıcıda **yalnızca bellekte** tutulur; `localStorage` kullanılmaz, XSS ile kalıcı çalınamaz. |
| **Refresh token** | `HttpOnly; Secure; SameSite=Strict; Path=/api/v1/auth` cookie. Veritabanında yalnızca SHA-256 özeti saklanır. Her kullanımda **rotation**; iptal edilmiş bir token yeniden kullanılırsa tüm token ailesi iptal edilir (çalıntı tespiti). Eşzamanlı sekmeler için 10 sn tolerans penceresi ve istemcide tek-uçuş + `navigator.locks`. |
| **CSRF** | Cookie'li uçlar (`refresh`, `logout`) ek olarak `X-Requested-With` başlığı ister; diğer tüm uçlar `Authorization` başlığıyla çalıştığı için CSRF'e kapalıdır. |
| **Kimlik sahteciliği** | Gateway, istemciden gelen `X-User-Id`/`X-Username` başlıklarını siler ve doğrulanmış JWT'den yeniden üretir. Servisler yine de JWT'yi **kendileri de doğrular** (derinlemesine savunma); hiçbir uç kullanıcı kimliğini parametreden almaz (IDOR yok). |
| **Kullanıcı numaralandırma** | Bilinmeyen kullanıcı için de sahte bcrypt karşılaştırması yapılır (zamanlama farkı yok); hata mesajları geneldir. |
| **Parolalar** | BCrypt (maliyet 12), 8–64 karakter, büyük/küçük harf ve rakam. |
| **Rate limit** | Auth uçlarında IP başına, API'de kullanıcı başına token bucket (Redis). Gerçek IP yalnızca güvenilir vekil sayısı (`GATEWAY_TRUSTED_PROXIES`) kadar `X-Forwarded-For` atlanarak bulunur. |
| **WebSocket** | SockJS yok; JWT URL'de değil STOMP `CONNECT` başlığında taşınır. SEND yalnızca `/app/**`, abonelik yalnızca `/user/queue/**`'a izinli (broker hedeflerine doğrudan yazma / başkasının kuyruğunu dinleme engelli); mesaj boyutu sınırlı, origin listesi açıkça tanımlı. Süresi dolan veya iptal edilen token'la **dinlemedeki** oturum bir sonraki itmede kapatılır. |
| **Dosya yükleme** | OWASP önerileri: istemcinin `Content-Type`'ına güvenilmez, sihirli baytlarla JPEG/PNG/GIF beyaz listesi; çözmeden önce boyut kontrolü (decompression bomb); yeniden kodlanarak **EXIF/GPS dahil tüm metadata silinir**; nesne anahtarı rastgele UUID; bucket private; dosyalar `nosniff` + `sandbox` CSP ile gateway üzerinden sunulur. |
| **XSS** | React escape eder; `dangerouslySetInnerHTML` ESLint ile yasak; bağlantılar yalnızca `http(s)` ve `rel="noopener noreferrer nofollow ugc"`. nginx katı CSP (`script-src 'self'`, `frame-ancestors 'none'`), HSTS, `nosniff`, `Referrer-Policy`, `Permissions-Policy`. |
| **Hata yanıtları** | RFC 9457 Problem Details; stack trace / iç ayrıntı sızdırılmaz. Yetkisiz kaynaklara 404 dönülür (varlık ifşa edilmez). |
| **Altyapı** | Her servisin ayrı DB kullanıcısı (en az yetki), parolalı Redis, root olmayan konteynerler, gizli bilgiler yalnızca `.env`'de. Actuator yalnızca `health,info,prometheus`. |

## API

Tüm uçlar `/api/v1` altında, gateway (veya web) üzerinden. Sayfalı listeler `{ items, nextCursor }` döner (keyset/cursor).

**Kimlik** — `POST /auth/register`, `POST /auth/login`, `POST /auth/refresh`, `POST /auth/logout`, `POST /auth/logout-all`

**Kullanıcılar** — `GET /users/me`, `PATCH /users/me`, `GET /users/search?q=`, `GET /users?ids=`, `GET /users/{username}`, `PUT|DELETE /users/{username}/follow`

**Akış** — `POST /posts`, `GET /posts?timeline=ALL|FOLLOWING&cursor=&limit=`, `GET /posts/users/{authorId}`, `GET|DELETE /posts/{id}`, `PUT|DELETE /posts/{id}/like`, `GET|POST /posts/{id}/comments`, `DELETE /posts/{id}/comments/{commentId}`

**Medya** — `POST /media` (multipart, ≤10 MB), `GET|DELETE /media/{id}`, `GET /media/{id}/file`, `GET /media/{id}/thumbnail`

**Mesajlaşma** — `GET /conversations`, `POST /conversations/direct`, `POST /conversations/group`, `GET|POST /conversations/{id}/messages`, `POST /conversations/{id}/read`; WebSocket `/ws/chat` → `SEND /app/chat.send`, `SUBSCRIBE /user/queue/messages`, `/user/queue/errors`

**Bildirimler** — `GET /notifications`, `GET /notifications/unread-count`, `POST /notifications/{id}/read`, `POST /notifications/read-all`; WebSocket `/ws/notifications` → `SUBSCRIBE /user/queue/notifications`

## Olaylar (Kafka)

| Topic | Üretici | Tüketici |
|---|---|---|
| `user.registered` (compacted) | user | notification |
| `user.follows` (`UserFollowed` / `UserUnfollowed`, takip edilene göre anahtarlı → aynı çiftin takip/bırakma sırası korunur) | user | feed (takip projeksiyonu), notification |
| `post.created`, `post.liked`, `post.commented` | feed | notification |
| `message.sent` | messaging | — (analitik/entegrasyon için) |
| `media.processed` | media | — |

- **Transactional outbox:** olay, iş verisiyle **aynı veritabanı işleminde** outbox tablosuna yazılır (messaging'de mesaj belgesindeki `published` bayrağı); ayrı bir relay Kafka onayından sonra yayınlandı işaretler. Commit ile yayın arasında çökme olayı kaybettirmez; geri alınan işlem olay üretmez. Çok instance'ta tek yayıncı (PostgreSQL'de `pg_try_advisory_xact_lock`, messaging'de kiralama belgesi); böylece aynı anahtarın olayları sırasını korur.
- **At-least-once + idempotent tüketim:** her olay bir `eventId` taşır; tüketiciler benzersiz anahtarla tekrarları ayıklar.
- **Ölü mektup:** üstel geri çekilmeden sonra işlenemeyen kayıt `<topic>.DLT`'ye taşınır, bölüm tıkanmaz. İşlemler: [docs/operations.md](docs/operations.md#ölü-mektup-dlt-işlemleri).

## Ölçeklenebilirlik ve doğruluk

- **Keyset (cursor) sayfalama** (`createdAt, id`): OFFSET'in derin sayfalarda yavaşlaması ve yeni gönderi eklenince kayma/tekrar sorunları yok; sonsuz kaydırma için idealdir.
- **Atomik sayaçlar**: beğeni/yorum sayıları `UPDATE ... SET n = n + 1`; beğeni `INSERT ... ON CONFLICT DO NOTHING` ile yarış koşulsuz ve idempotent.
- **N+1 yok**: sayfa başına tek sorguyla “beğendim mi?” bilgisi.
- **Kullanıcıya özel veri paylaşımlı önbelleğe konmaz** (eski Redis cache'i bir kullanıcının beğeni bilgisini diğerine sızdırıyordu).
- **Mesajlaşma**: sohbet başına atomik `seq` ile toplam sıra, `clientMessageId` ile idempotent gönderim (WS → REST yedeği), monoton okundu/iletildi filigranları (✓ / ✓✓), istemcide boşluk tespiti ve REST ile tamamlama, yeniden bağlanınca yakalama, Redis pub/sub ile çok instance'lı fanout. Garantiler: [docs/messaging.md](docs/messaging.md).
- **Virtual threads**, graceful shutdown, readiness/liveness probları, Prometheus metrikleri.
- Önyüz: route bazlı code splitting, TanStack Query ile önbellek ve iyimser güncellemeler, sekmeler arası oturum senkronu (BroadcastChannel), erişilebilirlik (skip link, ARIA, `prefers-reduced-motion`), koyu tema.

## Test ve CI

| Katman | Kapsam | Komut |
|---|---|---|
| Birim | Servis mantığı, JWT doğrulama, STOMP yetkilendirme, önyüz önbellek/boşluk hesabı | `mvn -B test`, `cd frontend && npm test` |
| Entegrasyon (Testcontainers: PostgreSQL, MongoDB, Redis, Kafka, MinIO) | Outbox → Kafka, eşzamanlılık (beğeni, takip, kayıt, mesaj seq), DLT, refresh token yeniden kullanımı, WebSocket yetkilendirme ve oturum iptali, medya işleme kurtarma | `mvn -B verify` |
| Uçtan uca (Playwright, çalışan yığına karşı) | Kayıt, XSS, beğeni → bildirim, gerçek zamanlı sohbet, okundu bilgisi, kesinti sonrası yakalama, kaybolan çerçeve, IDOR, `logout-all` | `cd frontend && E2E_BASE_URL=http://localhost:3000 npm run e2e` |
| Erişilebilirlik | axe-core, WCAG 2.1 AA (ciddi/kritik ihlal yok) | E2E ile birlikte |
| Yük (k6) | HTTP karışık yük, sohbet uçtan uca gecikmesi | [docs/performance.md](docs/performance.md) |

GitHub Actions (`.github/workflows/ci.yml`): modül başına `mvn verify`; önyüz lint/typecheck/test/build ve `npm audit`; gitleaks (tüm geçmiş), Trivy bağımlılık ve Dockerfile taraması; üretim Dockerfile'larıyla imaj derleme + imaj taraması, tüm yığınla Playwright E2E ve yedek + geri yükleme doğrulaması.

## Belgeler

- [docs/operations.md](docs/operations.md) — dağıtım, geri alma, göç kuralları, yedekleme/geri yükleme, anahtar rotasyonu, DLT, izleme
- [docs/messaging.md](docs/messaging.md) — mesajlaşma teslimat garantileri ve bunları kanıtlayan testler
- [docs/performance.md](docs/performance.md) — ölçüm sonuçları ve yeniden çalıştırma
- [docs/engineering-report.md](docs/engineering-report.md) — yapılanlar, doğrulama kanıtları, güvenlik bulguları, açık kalanlar

## Bilinen sınırlamalar / yol haritası

- Okunmamış rozeti yalnızca yüklenmiş sohbet sayfalarını toplar (sunucu tarafı toplam sayaç yok).
- Mesaj `seq` boşlukları (başarısız ekleme) okunmamış sayısını boşluk kadar artırabilir; veri kaybı yoktur.
- DLT yeniden oynatma için hazır araç yok (elle; idempotent tüketim sayesinde güvenli).
- GitHub Actions sürüm etiketiyle sabitlenmiştir, commit SHA ile değil (tarayıcı imajları digest ile sabittir).
- Redis yedeklenmez; kaybında `logout-all` iptalleri en fazla bir access token ömrü kadar unutulabilir.
- Henüz yok: e-posta doğrulama, parola sıfırlama, 2FA/passkey, içerik moderasyonu/raporlama, engelleme, push bildirim.
