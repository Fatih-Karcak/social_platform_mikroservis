#!/usr/bin/env bash
# Tüm kalıcı verinin yedeği: PostgreSQL (3 veritabanı + roller), MongoDB (2 veritabanı), MinIO (medya).
# Redis (oran sınırları, kısa ömürlü token iptalleri) ve Kafka (outbox'tan türeyen olaylar) kayıt sistemi
# değildir; yedeklenmez. Ayrıntı: docs/operations.md
#
# Kullanım: scripts/backup.sh [hedef-kök-dizin]      (varsayılan: ./backups)
# docker compose ayarları ortamdan gelir (COMPOSE_PROJECT_NAME, COMPOSE_FILE, COMPOSE_ENV_FILES).
set -euo pipefail

root="${1:-backups}"
stamp="$(date -u +%Y%m%dT%H%M%SZ)"
dir="$root/$stamp"
mkdir -p "$dir/minio"
chmod 700 "$root" "$dir"
dc() { docker compose "$@"; }

PG_DATABASES=(social_platform_users social_platform_feed social_platform_media)
MONGO_DATABASES=(social_platform_messaging social_platform_notifications)
BUCKET="${MINIO_BUCKET:-social-platform-media}"

echo "==> PostgreSQL rolleri"
dc exec -T postgres pg_dumpall -U postgres --globals-only > "$dir/postgres-globals.sql"
for db in "${PG_DATABASES[@]}"; do
  echo "==> PostgreSQL $db"
  dc exec -T postgres pg_dump -U postgres -d "$db" --format=custom --compress=6 > "$dir/postgres-$db.dump"
  # Tam sayım (istatistik değil): doğrulama aşaması bu değerlerle karşılaştırır
  for table in $(dc exec -T postgres psql -U postgres -d "$db" -tAc \
      "select tablename from pg_tables where schemaname = 'public' order by tablename"); do
    count="$(dc exec -T postgres psql -U postgres -d "$db" -tAc "select count(*) from public.\"$table\"")"
    echo "pg $db $table $count" >> "$dir/manifest.txt"
  done
done

for db in "${MONGO_DATABASES[@]}"; do
  echo "==> MongoDB $db"
  dc exec -T mongo sh -c 'mongodump --quiet -u "$MONGO_INITDB_ROOT_USERNAME" -p "$MONGO_INITDB_ROOT_PASSWORD" \
      --authenticationDatabase admin --db "$1" --archive --gzip' _ "$db" > "$dir/mongo-$db.archive.gz"
  dc exec -T mongo sh -c 'mongosh --quiet -u "$MONGO_INITDB_ROOT_USERNAME" -p "$MONGO_INITDB_ROOT_PASSWORD" \
      --authenticationDatabase admin --eval "const d = db.getSiblingDB(process.argv[process.argv.length - 1]);
      d.getCollectionNames().sort().forEach(c => print(\"mongo \" + d.getName() + \" \" + c + \" \" + d.getCollection(c).countDocuments({})))" "$1"' \
      _ "$db" >> "$dir/manifest.txt"
done

echo "==> MinIO $BUCKET"
container="$(dc ps -q minio)"
dc exec -T minio sh -c 'rm -rf /tmp/backup-export && mc alias set backup http://127.0.0.1:9000 "$MINIO_ROOT_USER" "$MINIO_ROOT_PASSWORD" >/dev/null \
  && mc mirror --quiet "backup/$1" /tmp/backup-export >/dev/null' _ "$BUCKET"
if dc exec -T minio sh -c 'test -d /tmp/backup-export'; then
  docker cp "$container:/tmp/backup-export/." "$dir/minio/" >/dev/null
  dc exec -T minio rm -rf /tmp/backup-export
fi
echo "minio $BUCKET objects $(find "$dir/minio" -type f | wc -l | tr -d ' ')" >> "$dir/manifest.txt"

echo "==> Bütünlük özeti"
(cd "$dir" && find . -type f ! -name SHA256SUMS -print0 | sort -z | xargs -0 sha256sum > SHA256SUMS)
echo "Yedek: $dir"
cat "$dir/manifest.txt"
