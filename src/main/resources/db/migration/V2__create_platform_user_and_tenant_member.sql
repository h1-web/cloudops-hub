CREATE TABLE platform_user (
    id BIGINT NOT NULL AUTO_INCREMENT,
    username VARCHAR(64) COLLATE utf8mb4_0900_as_ci NOT NULL,
    PRIMARY KEY (id),
    CONSTRAINT uk_platform_user_username UNIQUE (username)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4;

CREATE TABLE tenant_member (
    id BIGINT NOT NULL AUTO_INCREMENT,
    tenant_id BIGINT NOT NULL,
    user_id BIGINT NOT NULL,
    role VARCHAR(16) COLLATE utf8mb4_0900_bin NOT NULL,
    PRIMARY KEY (id),
    CONSTRAINT uk_tenant_member_tenant_user UNIQUE (tenant_id, user_id),
    KEY idx_tenant_member_user (user_id),
    CONSTRAINT fk_tenant_member_tenant FOREIGN KEY (tenant_id) REFERENCES tenant (id) ON DELETE RESTRICT,
    CONSTRAINT fk_tenant_member_user FOREIGN KEY (user_id) REFERENCES platform_user (id) ON DELETE RESTRICT,
    CONSTRAINT ck_tenant_member_role CHECK (role IN ('ADMIN', 'MEMBER'))
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4;
