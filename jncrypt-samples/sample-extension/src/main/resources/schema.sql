-- 扩展示例建表脚本
CREATE TABLE IF NOT EXISTS t_ext_user
(
    id         BIGINT AUTO_INCREMENT PRIMARY KEY,
    login_name VARCHAR(128)          DEFAULT NULL COMMENT '登录名｜自定义脱敏',
    id_card    VARCHAR(256)          DEFAULT NULL COMMENT '身份证｜XOR 算法加密',
    aes_field  VARCHAR(512)          DEFAULT NULL COMMENT '自定义 AES 字段',
    account_no VARCHAR(256)          DEFAULT NULL COMMENT '账号｜确定性加密，可查询',
    mobile     VARCHAR(64)           DEFAULT NULL COMMENT '手机号｜自定义遮蔽字符',
    secret     VARCHAR(256)          DEFAULT NULL COMMENT '密钥串｜自定义保留位数',
    birthday   VARCHAR(256)          DEFAULT NULL COMMENT '生日｜TypeHandler 加密',

    UNIQUE KEY uk_account_no (account_no)
) ENGINE = InnoDB
  DEFAULT CHARSET = utf8mb4
  COLLATE = utf8mb4_unicode_ci COMMENT ='扩展示例表';
