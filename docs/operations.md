# İşletim kılavuzu (runbook)

## İlk kurulum

```bash
./scripts/generate-env.sh          # rastgele parolalar + ES256 anahtar çifti; var olan .env'in üzerine yazmaz
docker compose up -d --build --wait
```

`.env` gizlidir (izin 600). Veritabanı parolaları ilk başlatmada volume'lara yazılır: `.env`'i silip yeniden üretmek mevcut veritabanlarına erişimi keser.

## Dağıtım (deploy)

1. CI yeşil olmalı (birim + Testcontainers entegrasyon, önyüz, gitleaks, Trivy, E2E, yedek doğrulama).
2. Dağıtımdan **önce yedek alın**: `scripts/backup.sh` (aşağıda).
3. İmajları derleyip servisleri tek tek yenileyin; `--wait` sağlık kontrollerini bekler:
   ```bash
   docker compose build
   ```
   ```bash
   docker compose up -d --wait --no-deps user-service feed-service media-service messaging-service notification-service api-gateway web
   ```
4. Doğrulama: `docker compose ps` (tümü `healthy`), giriş yapıp gönderi/mesaj atın, loglarda `ERROR` arayın.

**Veritabanı göçleri (Flyway)** servis açılışında uygulanır. Kural: göçler **yalnızca ekleyici** (expand) yazılır — yeni tablo/sütun/indeks; sütun silme veya yeniden adlandırma bir sonraki sürüme, eski kod artık kullanmadığında bırakılır (expand → migrate → contract). Böylece yeni şemayla eski imaj da çalışır ve geri dönüş için veritabanını geri almak gerekmez. Bu sürümdeki V2/V3 göçleri yalnızca tablo/sütun/indeks ekler; silinen tek şeyler yeniden oluşturulan indeks ve kısıtlardır, veri silinmez.

## Geri alma (rollback)

1. Önceki imaj etiketine dönün (`git checkout <önceki-sürüm>` + `docker compose build`, ya da kayıt defterinden önceki etiket) ve `docker compose up -d --wait --no-deps <servis>`.
2. Göçler ekleyici olduğundan şema geri alınmaz. Flyway'in varsayılanı (`ignore-migration-patterns: *:future`) yeni sürümün uyguladığı, eski imajın tanımadığı göçleri yoksayar; eski servis açılır.
3. Veri bozulması varsa son doğrulanmış yedekten geri yükleyin (aşağıda). Bu son çaredir: yedekten sonraki tüm yazmalar kaybolur.

## Yedekleme ve geri yükleme

| Bileşen | Yedeklenir mi | Neden |
|---|---|---|
| PostgreSQL (users, feed, media + roller) | Evet, `pg_dump -Fc` | Kayıt sistemi |
| MongoDB (messaging, notifications) | Evet, `mongodump --archive --gzip` | Kayıt sistemi |
| MinIO (medya) | Evet, `mc mirror` | Kayıt sistemi |
| Redis | Hayır | Oran sınırları ve kısa ömürlü iptal kayıtları; kaybı en fazla bir access token ömrü (15 dk) kadar iptal bilgisini düşürür. Daha sıkı gereksinimde `logout-all` sonrası Redis kalıcılığı açılmalı. |
| Kafka | Hayır | Olaylar outbox tablolarından türetilir; tüketiciler idempotenttir. |

```bash
scripts/backup.sh                         # backups/<UTC-zaman-damgası>/ : dökümler, manifest.txt (tam satır sayıları), SHA256SUMS
```

```bash
scripts/verify-backup.sh backups/<zaman-damgası>    # canlıya dokunmaz: geçici konteynerlere geri yükler, sayıları manifest ile karşılaştırır
```

```bash
scripts/restore.sh backups/<zaman-damgası> --yes    # YIKICI: uygulama servislerini durdurur, verileri yedekteki hâline getirir, servisleri yeniden başlatır
```

Doğrulama: üç betik de tek kullanımlık bir yığında uçtan uca çalıştırıldı — yedekten sonra eklenen kullanıcı/gönderi geri yüklemeyle kayboldu, silinen MinIO nesnesi geri geldi, sayılar manifest ile eşleşti, servisler sağlıklı açıldı. CI her çalıştırmada `backup.sh` + `verify-backup.sh` koşar.

Öneriler: yedekleri makine dışına (şifreli nesne deposu) kopyalayın; günlük yedek + haftalık `verify-backup.sh` zamanlayın; yedek dizini `.env` kadar gizlidir (parola özetleri içerir).

## JWT anahtar rotasyonu (ES256)

Özel anahtar yalnızca user-service'tedir; diğer servisler `JWT_PUBLIC_KEYS` listesindeki herhangi bir anahtarla doğrular (`kid` ile seçilir).

1. Yeni çift üretin:
   ```bash
   openssl genpkey -algorithm EC -pkeyopt ec_paramgen_curve:P-256 -out new.pem
   ```
   ```bash
   openssl pkcs8 -topk8 -nocrypt -in new.pem -outform DER | base64 -w0   # JWT_PRIVATE_KEY
   ```
   ```bash
   openssl pkey -in new.pem -pubout -outform DER | base64 -w0             # yeni public anahtar
   ```
2. `.env`: `JWT_PUBLIC_KEYS="<yeni>,<eski>"` yapın ve **önce doğrulayıcıları** yeniden başlatın (gateway, feed, media, messaging, notification).
3. Ardından `JWT_PRIVATE_KEY=<yeni>` ile user-service'i yeniden başlatın.
4. `JWT_ACCESS_TTL_SECONDS` (varsayılan 900 sn) geçince eski public anahtarı listeden çıkarıp doğrulayıcıları yeniden başlatın. `new.pem`'i güvenle silin.

Sızıntı şüphesinde: 2–3. adımları hemen uygulayın, eski anahtarı beklemeden çıkarın (tüm kullanıcılar yeniden giriş yapar).

## Ölü mektup (DLT) işlemleri

Bir olay üstel geri çekilmeyle (0,5 sn'den başlayıp toplam ≈15 sn) işlenemezse ya da hiç yeniden denenmeyecek bir hata ise (`IllegalArgumentException`, deserialize hatası) **`<topic>.DLT`** topic'ine taşınır ve tüketici sıradaki kayda geçer (bölüm tıkanmaz). Log satırı: `Olay işlenemedi, DLT'ye taşınıyor: topic=… partition=… offset=…`.

İnceleme:

```bash
docker compose exec kafka /opt/kafka/bin/kafka-console-consumer.sh --bootstrap-server kafka:9092 --topic post.liked.DLT --from-beginning --property print.headers=true --timeout-ms 10000
```

Başlıklar (`kafka_dlt-exception-message`, `kafka_dlt-original-offset` …) nedeni gösterir. Hatayı düzelttikten sonra yeniden oynatma: kayıtları özgün topic'e geri yazın. Tüketiciler `eventId` ile tekrarları ayıkladığından aynı olayı iki kez oynatmak güvenlidir. Bu işlem için hazır bir araç yoktur (elle `kafka-console-*` ya da Kafka UI "Produce" ile yapılır).

## İzleme

- **Sağlık:** her servis `/actuator/health/liveness` ve `/readiness`; Docker healthcheck liveness kullanır.
- **Metrikler:** `/actuator/prometheus` (iç ağda). Önerilen alarmlar: outbox'ta 1 dakikadan eski yayınlanmamış satır, `*.DLT` topic'lerine yazılan kayıt, tüketici gecikmesi, HTTP 5xx oranı, `jvm_memory_used_bytes`.
- **Loglar:** konsola ECS JSON (`LOGGING_STRUCTURED_FORMAT_CONSOLE=ecs`); gateway her isteğe `X-Request-Id` ekler. Merkezi bir log toplayıcıya (Loki, Elastic) doğrudan alınabilir.

Outbox gecikmesi kontrolü:

```bash
docker compose exec postgres psql -U postgres -d social_platform_feed -c "select count(*), min(created_at) from outbox_events where published_at is null"
```
