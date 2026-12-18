-- Gönderiler artık serbest URL yerine media-service'teki bir varlığa (UUID) referans verir:
-- istemciden gelen keyfi URL'ler (javascript:, izleme pikselleri vb.) engellenir.
ALTER TABLE posts ADD COLUMN media_id UUID;

-- Keyset (cursor) sayfalama için bileşik indeksler
DROP INDEX IF EXISTS idx_post_created;
DROP INDEX IF EXISTS idx_post_author;
CREATE INDEX idx_post_created_id ON posts (created_at DESC, id DESC);
CREATE INDEX idx_post_author_created_id ON posts (author_id, created_at DESC, id DESC);

DROP INDEX IF EXISTS idx_comment_post;
CREATE INDEX idx_comment_post_created ON comments (post_id, created_at DESC, id DESC);
CREATE INDEX idx_likes_user ON likes (user_id);

-- Gönderi silinince beğeni ve yorumları da silinsin
ALTER TABLE likes DROP CONSTRAINT IF EXISTS likes_post_id_fkey;
ALTER TABLE likes ADD CONSTRAINT likes_post_id_fkey FOREIGN KEY (post_id) REFERENCES posts (id) ON DELETE CASCADE;
ALTER TABLE comments DROP CONSTRAINT IF EXISTS comments_post_id_fkey;
ALTER TABLE comments ADD CONSTRAINT comments_post_id_fkey FOREIGN KEY (post_id) REFERENCES posts (id) ON DELETE CASCADE;

-- user.followed / user.unfollowed event'lerinden beslenen yerel takip projeksiyonu
-- (servisler arası senkron çağrı yapmadan "Takip Edilenler" akışını üretmek için)
CREATE TABLE follow_edges (
    follower_id UUID NOT NULL,
    followee_id UUID NOT NULL,
    PRIMARY KEY (follower_id, followee_id)
);
