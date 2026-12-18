#!/usr/bin/env bash
# Yedeği CANLI SİSTEME DOKUNMADAN doğrular: geçici PostgreSQL ve MongoDB konteynerlerine geri yükler ve
# tablo/koleksiyon sayılarını yedek anındaki manifest ile karşılaştırır. Ayrıca sağlama toplamlarını denetler.
# "Yedeğimiz var" ile "geri yükleyebiliyoruz" arasındaki fark budur: düzenli (ör. haftalık) çalıştırın.
#
# Kullanım: scripts/verify-backup.sh backups/<zaman-damgası>
set -euo pipefail

dir="${1:?yedek dizini gerekli}"
[[ -f "$dir/manifest.txt" && -f "$dir/SHA256SUMS" ]] || { echo "Geçersiz yedek dizini: $dir" >&2; exit 1; }
PG_IMAGE="${PG_IMAGE:-postgres:17-alpine}"
MONGO_IMAGE="${MONGO_IMAGE:-mongo:8.0}"
suffix="verify-$$"
pg="backup-$suffix-pg"
mongo="backup-$suffix-mongo"
cleanup() { docker rm -f "$pg" "$mongo" >/dev/null 2>&1 || true; }
trap cleanup EXIT

echo "==> Sağlama toplamları"
(cd "$dir" && sha256sum --quiet -c SHA256SUMS)

echo "==> Geçici veritabanları başlatılıyor"
docker run -d --name "$pg" -e POSTGRES_PASSWORD=verify "$PG_IMAGE" >/dev/null
docker run -d --name "$mongo" "$MONGO_IMAGE" >/dev/null
for _ in $(seq 60); do docker exec "$pg" pg_isready -U postgres >/dev/null 2>&1 && break; sleep 1; done
for _ in $(seq 60); do docker exec "$mongo" mongosh --quiet --eval 'db.adminCommand("ping").ok' >/dev/null 2>&1 && break; sleep 1; done

echo "==> PostgreSQL geri yükleme"
# Roller (parolalar dahil) yedekten; "postgres" rolü zaten var, o satırın hatası yok sayılır
docker exec -i "$pg" psql -q -U postgres -d postgres < "$dir/postgres-globals.sql" >/dev/null 2>&1 || true
for dump in "$dir"/postgres-*.dump; do
  db="$(basename "$dump" .dump)"; db="${db#postgres-}"
  docker exec "$pg" createdb -U postgres "$db"
  docker exec -i "$pg" pg_restore -U postgres -d "$db" --exit-on-error < "$dump"
done

echo "==> MongoDB geri yükleme"
for archive in "$dir"/mongo-*.archive.gz; do
  docker exec -i "$mongo" mongorestore --quiet --archive --gzip < "$archive"
done

echo "==> Sayılar karşılaştırılıyor"
failures=0
while read -r kind db name expected; do
  case "$kind" in
    pg) actual="$(docker exec "$pg" psql -U postgres -d "$db" -tAc "select count(*) from public.\"$name\"")" ;;
    mongo) actual="$(docker exec "$mongo" mongosh --quiet --eval "db.getSiblingDB('$db').getCollection('$name').countDocuments({})")" ;;
    minio) actual="$(find "$dir/minio" -type f | wc -l | tr -d ' ')"; name="objects" ;;
    *) continue ;;
  esac
  if [[ "$actual" == "$expected" ]]; then
    printf '  ok    %-6s %-32s %-22s %s\n' "$kind" "$db" "$name" "$actual"
  else
    printf '  FARK  %-6s %-32s %-22s beklenen=%s geri-yüklenen=%s\n' "$kind" "$db" "$name" "$expected" "$actual"
    failures=$((failures + 1))
  fi
done < "$dir/manifest.txt"

if (( failures > 0 )); then
  echo "DOĞRULAMA BAŞARISIZ: $failures fark (yedek sırasında yazma olduysa sayılar kayabilir; bkz. docs/operations.md)" >&2
  exit 1
fi
echo "Doğrulama başarılı: $dir geri yüklenebilir."
