ALTER TABLE user_account
    ADD CONSTRAINT ck_user_account_account_length CHECK (char_length(account) BETWEEN 1 AND 64),
    ADD CONSTRAINT ck_user_account_normalized_length CHECK (char_length(normalized_account) BETWEEN 1 AND 64),
    ADD CONSTRAINT ck_user_account_account_chars CHECK (account ~ '^[A-Za-z0-9._@+-]+$'),
    ADD CONSTRAINT ck_user_account_normalized_chars CHECK (normalized_account ~ '^[a-z0-9._@+-]+$'),
    ADD CONSTRAINT ck_user_account_password_hash_length CHECK (char_length(password_hash) BETWEEN 1 AND 100),
    ADD CONSTRAINT ck_user_account_english_name CHECK (char_length(btrim(english_name)) BETWEEN 1 AND 100),
    ADD CONSTRAINT ck_user_account_chinese_name CHECK (char_length(btrim(chinese_name)) BETWEEN 1 AND 100);
