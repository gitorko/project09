-- Long-term memory of the todo assistant: short facts remembered per user across conversations.
CREATE TABLE user_memory
(
    id         BIGSERIAL PRIMARY KEY,
    user_id    VARCHAR(64)  NOT NULL,
    fact       VARCHAR(200) NOT NULL,
    created_at TIMESTAMP    NOT NULL DEFAULT now()
);

CREATE INDEX idx_user_memory_user ON user_memory (user_id);
