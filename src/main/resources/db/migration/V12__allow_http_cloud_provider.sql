ALTER TABLE cloud_account
    DROP CHECK ck_cloud_account_provider;

ALTER TABLE cloud_account
    ADD CONSTRAINT ck_cloud_account_provider CHECK (
        provider IN ('MOCK', 'HTTP') AND CHAR_LENGTH(provider) = 4
    );
