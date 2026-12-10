DROP TABLE IF EXISTS t_user;

CREATE TABLE t_user (
    id          BIGINT AUTO_INCREMENT PRIMARY KEY,
    name        VARCHAR(64),
    mobile      VARCHAR(64),
    id_card     VARCHAR(256),
    search_key  VARCHAR(256),
    -- 密文列宽度按明文 4 倍预留，这是上线前必须确认的
    remark      VARCHAR(512)
);
