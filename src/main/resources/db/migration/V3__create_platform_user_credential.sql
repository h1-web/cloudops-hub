CREATE TABLE platform_user_credential (
    user_id BIGINT NOT NULL,
    password_hash VARCHAR(255) NOT NULL,
    PRIMARY KEY (user_id),
    CONSTRAINT fk_platform_user_credential_user FOREIGN KEY (user_id)
        REFERENCES platform_user (id) ON DELETE RESTRICT
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4;
