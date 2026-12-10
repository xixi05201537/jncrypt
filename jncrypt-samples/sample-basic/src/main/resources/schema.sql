-- ════════════════════════════════════════════════════════════
--  t_user 建表脚本
--
--  密文列宽说明（重要）：
--  SM4-CBC 下 18 位身份证密文实测约 80 字符（膨胀 4.4 倍）。
--  下表按「明文长度 × 4 以上」预留，是上线前的必须动作。
--  若按明文长度建 VARCHAR(18)，插入会直接
--  报 ERROR 1406 Data too long for column。
-- ════════════════════════════════════════════════════════════

CREATE TABLE IF NOT EXISTS t_user
(
    id         BIGINT AUTO_INCREMENT PRIMARY KEY COMMENT '主键',
    name       VARCHAR(64)           DEFAULT NULL COMMENT '姓名｜脱敏字段，库中明文',
    mobile     VARCHAR(64)           DEFAULT NULL COMMENT '手机号｜脱敏字段，库中明文',
    id_card    VARCHAR(256)          DEFAULT NULL COMMENT '身份证｜SM4 密文，约 80 字符',
    email      VARCHAR(512)          DEFAULT NULL COMMENT '邮箱｜SM4 密文',
    account_no VARCHAR(256)          DEFAULT NULL COMMENT '账号｜确定性加密，可等值查询',
    -- 备注是长文本 + 加密，密文约为明文 4 倍。
    -- 用 VARCHAR(1024) 时 600 字中文就会触发
    -- "Data too long for column 'remark'"。长文本加密列一律用 TEXT。
    remark     TEXT                  DEFAULT NULL COMMENT '备注｜SM4 密文，长文本用 TEXT',
    age        INT                   DEFAULT NULL COMMENT '年龄｜普通字段，无策略',
    created_at DATETIME     NOT NULL DEFAULT CURRENT_TIMESTAMP COMMENT '创建时间',

    -- 确定性加密字段可以建唯一索引：同明文恒得同密文
    UNIQUE KEY uk_account_no (account_no),
    KEY idx_mobile (mobile),
    KEY idx_name (name)
) ENGINE = InnoDB
  DEFAULT CHARSET = utf8mb4
  COLLATE = utf8mb4_unicode_ci COMMENT ='用户表｜Jncrypt 演示';
