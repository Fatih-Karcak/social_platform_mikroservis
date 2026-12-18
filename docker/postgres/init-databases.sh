#!/bin/sh
# Her servis için ayrı veritabanı ve yalnızca kendi veritabanına yetkili ayrı kullanıcı (en az yetki ilkesi).
set -eu

create() {
  db="$1"; user="$2"; pass="$3"
  psql -v ON_ERROR_STOP=1 --username "$POSTGRES_USER" --dbname postgres \
       -v db="$db" -v user="$user" -v pass="$pass" <<'SQL'
CREATE ROLE :"user" LOGIN PASSWORD :'pass';
CREATE DATABASE :"db" OWNER :"user";
REVOKE ALL ON DATABASE :"db" FROM PUBLIC;
SQL
}

create social_platform_users "$USER_DB_USER"  "$USER_DB_PASSWORD"
create social_platform_feed  "$FEED_DB_USER"  "$FEED_DB_PASSWORD"
create social_platform_media "$MEDIA_DB_USER" "$MEDIA_DB_PASSWORD"
