CREATE TABLE posts (
                       id UUID PRIMARY KEY DEFAULT gen_random_uuid(),
                       author_id UUID NOT NULL,
                       author_username VARCHAR(30) NOT NULL,
                       content VARCHAR(2000) NOT NULL,
                       media_url VARCHAR(500),
                       like_count BIGINT NOT NULL DEFAULT 0,
                       comment_count BIGINT NOT NULL DEFAULT 0,
                       created_at TIMESTAMPTZ NOT NULL DEFAULT now(),
                       version BIGINT NOT NULL DEFAULT 0
);

CREATE INDEX idx_post_author ON posts(author_id);
CREATE INDEX idx_post_created ON posts(created_at);

CREATE TABLE likes (
                       id UUID PRIMARY KEY DEFAULT gen_random_uuid(),
                       post_id UUID NOT NULL REFERENCES posts(id),
                       user_id UUID NOT NULL,
                       created_at TIMESTAMPTZ NOT NULL DEFAULT now(),
                       UNIQUE(post_id, user_id)
);

CREATE TABLE comments (
                          id UUID PRIMARY KEY DEFAULT gen_random_uuid(),
                          post_id UUID NOT NULL REFERENCES posts(id),
                          author_id UUID NOT NULL,
                          author_username VARCHAR(30) NOT NULL,
                          content VARCHAR(1000) NOT NULL,
                          created_at TIMESTAMPTZ NOT NULL DEFAULT now()
);

CREATE INDEX idx_comment_post ON comments(post_id);