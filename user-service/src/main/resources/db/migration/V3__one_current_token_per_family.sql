CREATE UNIQUE INDEX refresh_tokens_one_current_per_family
    ON refresh_tokens (family_id) WHERE revoked_at IS NULL;
