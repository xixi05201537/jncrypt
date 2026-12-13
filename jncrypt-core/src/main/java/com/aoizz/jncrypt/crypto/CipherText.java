package com.aoizz.jncrypt.crypto;

import java.util.Base64;

/**
 * 密文格式：{@code ENC$<格式版本>$<算法名>$<密钥版本>$<base64(iv || ciphertext)>}
 *
 * <p>例如：{@code ENC$1$SM4CBC$v1$q83vASNFZ4mrze8BI0VniavN7w==}</p>
 *
 * <p>带上格式与算法前缀换来四个能力：</p>
 * <ol>
 *   <li><b>幂等</b>：{@link #isCipher(Object)} 命中即跳过，避免 TypeHandler 与拦截器叠加时二次加密；</li>
 *   <li><b>密钥轮换</b>：按密钥版本路由解密，新旧密文可以共存；</li>
 *   <li><b>明文兼容</b>：读到无前缀的历史明文原样返回，支持渐进迁移；</li>
 *   <li><b>混合场景兜底</b>：结果集为 Map 时无法靠注解判断字段类型，可凭前缀识别。</li>
 * </ol>
 */
public final class CipherText {

    /** 前缀标识，用于快速排除：不以它开头的字符串不可能是本组件产出的密文。 */
    public static final String PREFIX = "ENC$";

    /** 当前写出的格式版本。读取时兼容所有历史版本。 */
    public static final int FORMAT_VERSION = 1;

    private static final char SEP = '$';
    private static final Base64.Encoder ENCODER = Base64.getEncoder().withoutPadding();
    private static final Base64.Decoder DECODER = Base64.getDecoder();

    private final int formatVersion;
    private final String algorithm;
    private final String keyVersion;
    private final byte[] iv;
    private final byte[] payload;

    private CipherText(int formatVersion, String algorithm, String keyVersion,
                       byte[] iv, byte[] payload) {
        this.formatVersion = formatVersion;
        this.algorithm = algorithm;
        this.keyVersion = keyVersion;
        this.iv = iv;
        this.payload = payload;
    }

    /** 组装密文串。 */
    public static String format(String algorithm, String keyVersion, byte[] iv, byte[] payload) {
        int ivLen = iv == null ? 0 : iv.length;
        byte[] body = new byte[ivLen + payload.length];
        if (ivLen > 0) {
            System.arraycopy(iv, 0, body, 0, ivLen);
        }
        System.arraycopy(payload, 0, body, ivLen, payload.length);

        String version = keyVersion == null ? "v1" : keyVersion;
        return new StringBuilder(PREFIX.length() + algorithm.length() + version.length()
                + body.length * 2 + 8)
                .append(PREFIX)
                .append(FORMAT_VERSION).append(SEP)
                .append(algorithm).append(SEP)
                .append(version).append(SEP)
                .append(ENCODER.encodeToString(body))
                .toString();
    }

    /**
     * 是否为密文。
     *
     * <p>只做前缀与结构检查，不尝试解密——这是热路径，必须足够便宜。</p>
     */
    public static boolean isCipher(Object value) {
        if (!(value instanceof CharSequence)) {
            return false;
        }
        CharSequence cs = (CharSequence) value;
        if (cs.length() < PREFIX.length()) {
            return false;
        }
        for (int i = 0; i < PREFIX.length(); i++) {
            if (cs.charAt(i) != PREFIX.charAt(i)) {
                return false;
            }
        }
        return true;
    }

    /** 解析密文串。 */
    public static CipherText parse(String raw) {
        if (raw == null || !raw.startsWith(PREFIX)) {
            throw new IllegalArgumentException("不是本组件产出的密文");
        }
        int sep1 = raw.indexOf(SEP, PREFIX.length());
        if (sep1 < 0) {
            throw malformed(raw, "缺少格式版本分隔符");
        }
        int sep2 = raw.indexOf(SEP, sep1 + 1);
        if (sep2 < 0) {
            throw malformed(raw, "缺少算法段分隔符");
        }
        int sep3 = raw.indexOf(SEP, sep2 + 1);
        if (sep3 < 0) {
            throw malformed(raw, "缺少密钥版本分隔符");
        }

        int version;
        try {
            version = Integer.parseInt(raw.substring(PREFIX.length(), sep1));
        } catch (NumberFormatException e) {
            throw malformed(raw, "格式版本非法");
        }
        String algorithm = raw.substring(sep1 + 1, sep2);
        String keyVersion = raw.substring(sep2 + 1, sep3);

        byte[] body;
        try {
            body = DECODER.decode(raw.substring(sep3 + 1));
        } catch (IllegalArgumentException e) {
            throw malformed(raw, "base64 解码失败");
        }

        // IV 长度由算法决定，这里不猜：把整段交给调用方按算法切分
        return new CipherText(version, algorithm, keyVersion, null, body);
    }

    private static IllegalArgumentException malformed(String raw, String reason) {
        // 不把原始密文打进异常信息，避免日志泄漏
        return new IllegalArgumentException("密文格式非法：" + reason);
    }

    public int formatVersion() {
        return formatVersion;
    }

    public String algorithm() {
        return algorithm;
    }

    public String keyVersion() {
        return keyVersion;
    }

    /** 密文主体（iv || ciphertext 的原始字节），由算法层按 ivLength 切分。 */
    public byte[] body() {
        return payload;
    }

    public byte[] iv() {
        return iv;
    }

    @Override
    public String toString() {
        return "CipherText{alg=" + algorithm + ", keyVer=" + keyVersion
                + ", bodyLen=" + payload.length + "}";
    }
}
