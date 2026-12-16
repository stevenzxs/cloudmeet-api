CREATE TABLE admin_ai_provider_setting (
    provider VARCHAR(16) NOT NULL,
    setting_key VARCHAR(32) NOT NULL,
    setting_value TEXT NOT NULL,
    updated_at TIMESTAMPTZ NOT NULL DEFAULT CURRENT_TIMESTAMP,
    updated_by UUID REFERENCES user_account(id) ON DELETE SET NULL,
    PRIMARY KEY (provider, setting_key),
    CONSTRAINT admin_ai_provider_setting_provider_check CHECK (provider IN ('asr', 'minutes'))
);
