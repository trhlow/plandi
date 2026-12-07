-- Link mời vào quỹ Cặp đôi. DB chỉ giữ SHA-256 của token; token gốc chỉ nằm trong link.
CREATE TABLE fund_invite (
    id                    BIGSERIAL PRIMARY KEY,
    fund_id               BIGINT NOT NULL REFERENCES fund (id),
    token_hash            TEXT NOT NULL UNIQUE,
    created_by_account_id BIGINT NOT NULL,
    created_at            TIMESTAMPTZ NOT NULL,
    expires_at            TIMESTAMPTZ NOT NULL,
    used_at               TIMESTAMPTZ,
    used_by_account_id    BIGINT,
    revoked_at            TIMESTAMPTZ
);

CREATE INDEX fund_invite_fund_idx ON fund_invite (fund_id);
CREATE INDEX fund_invite_created_by_idx ON fund_invite (created_by_account_id);
CREATE INDEX fund_invite_used_by_idx ON fund_invite (used_by_account_id);
