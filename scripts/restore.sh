#!/usr/bin/env bash
# Yedeği ÇALIŞAN yığına geri yükler. YIKICIDIR: mevcut veritabanı içerikleri ve medya, yedekteki hâlleriyle
# DEĞİŞTİRİLİR. Önce scripts/verify-backup.sh ile yedeği doğrulayın ve mümkünse güncel bir yedek daha alın.
#
# Kullanım: scripts/restore.sh backups/<zaman-damgası> --yes
set -euo pipefail

dir="${1:?yedek dizini gerekli}"
if [[ "${2:-}" != "--yes" ]]; then
  echo "Bu işlem mevcut veriyi yedekteki hâliyle değiştirir. Onaylamak için: $0 $dir --yes" >&2
  exit 2
fi
[[ -f "$dir/SHA256SUMS" ]] || { echo "Geçersiz yedek dizini: $dir" >&2; exit 1; }
(cd "$dir" && sha256sum --quiet -c SHA256SUMS)
dc() { docker compose "$@"; }
BUCKET="${MINIO_BUCKET:-social-platform-media}"
APP_SERVICES=(api-gateway user-service feed-service media-service messaging-service notification-service)

echo "==> Uygulama servisleri durduruluyor (geri yükleme sırasında yazma olmasın)"
dc stop "${APP_SERVICES[@]}"
restart() { echo "==> Uygulama servisleri başlatılıyor"; dc start "${APP_SERVICES[@]}"; }
trap restart EXIT

for dump in "$dir"/postgres-*.dump; do
  db="$(basename "$dump" .dump)"; db="${db#postgres-}"
  echo "==> PostgreSQL $db"
  dc exec -T postgres pg_restore -U postgres -d "$db" --clean --if-exists --single-transaction --exit-on-error < "$dump"
done

for archive in "$dir"/mongo-*.archive.gz; do
  echo "==> MongoDB $(basename "$archive")"
  dc exec -T mongo sh -c 'mongorestore --quiet -u "$MONGO_INITDB_ROOT_USERNAME" -p "$MONGO_INITDB_ROOT_PASSWORD" \
      --authenticationDatabase admin --drop --archive --gzip' < "$archive"
done

echo "==> MinIO $BUCKET"
container="$(dc ps -q minio)"
dc exec -T minio rm -rf /tmp/restore-import
docker cp "$dir/minio/." "$container:/tmp/restore-import" >/dev/null
dc exec -T minio sh -c 'mc alias set restore http://127.0.0.1:9000 "$MINIO_ROOT_USER" "$MINIO_ROOT_PASSWORD" >/dev/null \
  && mc mb --ignore-existing "restore/$1" >/dev/null \
  && mc mirror --quiet --overwrite --remove /tmp/restore-import "restore/$1" >/dev/null; rc=$?; rm -rf /tmp/restore-import; exit $rc' _ "$BUCKET"

echo "Geri yükleme tamamlandı: $dir"
