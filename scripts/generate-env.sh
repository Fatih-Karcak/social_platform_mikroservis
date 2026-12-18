#!/usr/bin/env bash
# Rastgele parolalar ve ES256 (P-256) JWT anahtar çifti ile .env üretir.
# Kullanım: scripts/generate-env.sh [hedef-dosya]   (varsayılan: .env; var olan dosyanın üzerine YAZMAZ)
set -euo pipefail

target="${1:-.env}"
if [[ -e "$target" ]]; then
  echo "HATA: $target zaten var. Mevcut anahtar ve parolaları kaybetmemek için üzerine yazılmaz." >&2
  echo "Yeniden üretmek için önce dosyayı taşıyın/silin (veritabanı parolaları volume'larda saklıdır!)." >&2
  exit 1
fi
command -v openssl >/dev/null || { echo "HATA: openssl gerekli" >&2; exit 1; }

secret() { openssl rand -base64 48 | tr -d '\n/+=' | cut -c1-40; }
b64() { base64 | tr -d '\n'; }

workdir="$(mktemp -d)"
trap 'rm -rf "$workdir"' EXIT
openssl genpkey -algorithm EC -pkeyopt ec_paramgen_curve:P-256 -out "$workdir/jwt.pem" 2>/dev/null
jwt_private="$(openssl pkcs8 -topk8 -nocrypt -in "$workdir/jwt.pem" -outform DER | b64)"
jwt_public="$(openssl pkey -in "$workdir/jwt.pem" -pubout -outform DER | b64)"

umask 077
cat > "$target" <<ENV
# scripts/generate-env.sh tarafından $(date -u +%Y-%m-%dT%H:%M:%SZ) tarihinde üretildi. GİZLİDİR: sürüm kontrolüne eklemeyin.

# --- Kimlik doğrulama (ES256) ---
# Özel anahtar yalnızca user-service'e verilir; diğer servisler yalnızca public anahtar(lar)ı görür.
# Rotasyon: yeni çifti üretin, JWT_PUBLIC_KEYS="yeni,eski" ve JWT_PRIVATE_KEY=yeni yapın; erişim token
# ömrü (JWT_ACCESS_TTL_SECONDS) dolunca eskiyi listeden çıkarın. Ayrıntı: docs/operations.md
JWT_PRIVATE_KEY=${jwt_private}
JWT_PUBLIC_KEYS=${jwt_public}
JWT_ACCESS_TTL_SECONDS=900
REFRESH_TOKEN_TTL=P30D
# Yalnızca yerelde düz HTTP için false. HTTPS arkasında MUTLAKA true.
REFRESH_COOKIE_SECURE=false

# --- Dışarı açılan port / origin ---
WEB_PORT=3000
CORS_ALLOWED_ORIGINS=http://localhost:3000

# --- PostgreSQL ---
POSTGRES_ADMIN_PASSWORD=$(secret)
USER_DB_USER=user_service
USER_DB_PASSWORD=$(secret)
FEED_DB_USER=feed_service
FEED_DB_PASSWORD=$(secret)
MEDIA_DB_USER=media_service
MEDIA_DB_PASSWORD=$(secret)

# --- MongoDB ---
MONGO_ROOT_PASSWORD=$(secret)
MESSAGING_DB_USER=messaging_service
MESSAGING_DB_PASSWORD=$(secret)
NOTIFICATION_DB_USER=notification_service
NOTIFICATION_DB_PASSWORD=$(secret)

# --- Redis (rate limiting, token iptali, instance'lar arası WebSocket dağıtımı) ---
REDIS_PASSWORD=$(secret)

# --- MinIO ---
MINIO_IMAGE=quay.io/minio/minio:RELEASE.2025-09-07T16-13-09Z
MINIO_ROOT_USER=minio-admin
MINIO_ROOT_PASSWORD=$(secret)
ENV
echo "$target oluşturuldu (izinler: 600)."
