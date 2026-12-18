-- Profil alanları
ALTER TABLE users ADD COLUMN bio VARCHAR(160);

-- Büyük/küçük harf duyarsız benzersizlik: "Ali" ve "ali" aynı kullanıcı adı sayılır
CREATE UNIQUE INDEX ux_users_username_lower ON users (lower(username));
CREATE UNIQUE INDEX ux_users_email_lower ON users (lower(email));

-- Refresh token "family": rotation zincirinde çalınmış bir token tekrar kullanılırsa
-- tüm aile iptal edilir (reuse detection, bkz. OAuth 2.0 Security BCP / RFC 9700)
ALTER TABLE refresh_tokens ADD COLUMN family_id UUID;
UPDATE refresh_tokens SET family_id = id WHERE family_id IS NULL;
ALTER TABLE refresh_tokens ALTER COLUMN family_id SET NOT NULL;
ALTER TABLE refresh_tokens ADD COLUMN revoked_at TIMESTAMPTZ;
-- true: token yenisiyle değiştirildi (rotation); false: logout/iptal
ALTER TABLE refresh_tokens ADD COLUMN rotated BOOLEAN NOT NULL DEFAULT false;
CREATE INDEX idx_refresh_token_family ON refresh_tokens (family_id);
-- token_hash zaten UNIQUE constraint ile indeksli; mükerrer index kaldırılıyor
DROP INDEX IF EXISTS idx_refresh_token_hash;

-- Takip ilişkisi
CREATE TABLE follows (
    follower_id UUID NOT NULL REFERENCES users (id) ON DELETE CASCADE,
    followee_id UUID NOT NULL REFERENCES users (id) ON DELETE CASCADE,
    created_at  TIMESTAMPTZ NOT NULL DEFAULT now(),
    PRIMARY KEY (follower_id, followee_id),
    CONSTRAINT chk_no_self_follow CHECK (follower_id <> followee_id)
);
CREATE INDEX idx_follows_followee ON follows (followee_id);
