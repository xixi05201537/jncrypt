package com.aoizz.jncrypt.crypto;

import com.aoizz.jncrypt.crypto.aes.AesGcmAlgorithm;
import com.aoizz.jncrypt.crypto.sm4.Sm3;
import com.aoizz.jncrypt.crypto.sm4.Sm4CbcAlgorithm;
import com.aoizz.jncrypt.crypto.sm4.Sm4EcbDeterministicAlgorithm;
import com.aoizz.jncrypt.spi.CryptoAlgorithm;

import javax.crypto.Cipher;
import javax.crypto.spec.GCMParameterSpec;
import javax.crypto.spec.IvParameterSpec;
import javax.crypto.spec.SecretKeySpec;
import java.nio.charset.StandardCharsets;
import java.security.GeneralSecurityException;
import java.security.Provider;
import java.security.spec.AlgorithmParameterSpec;
import java.util.Arrays;
import java.util.LinkedHashMap;
import java.util.Map;

public enum BuiltinAlgorithms implements CryptoAlgorithm {
    AES128GCM("AES/GCM/NoPadding", 16),
    AES192GCM("AES/GCM/NoPadding", 24),
    AESCCM("AES/CCM/NoPadding", 32),
    AESGCMSIV("AES/GCM-SIV/NoPadding", 32),
    CHACHA20POLY1305("ChaCha20-Poly1305", 32),
    SM4GCM("SM4/GCM/NoPadding", 16),
    SM4CCM("SM4/CCM/NoPadding", 16),
    CAMELLIAGCM("Camellia/GCM/NoPadding", 32),
    ARIAGCM("ARIA/GCM/NoPadding", 32),
    TWOFISHGCM("Twofish/GCM/NoPadding", 32),
    SEEDGCM("SEED/GCM/NoPadding", 16);

    private final String transformation;
    private final int length;
    private final Provider provider;

    BuiltinAlgorithms(String transformation, int length) {
        this.transformation = transformation;
        this.length = length;
        this.provider = findProvider(transformation);
    }

    private static Provider findProvider(String transformation) {
        try {
            return Cipher.getInstance(transformation).getProvider();
        } catch (GeneralSecurityException unavailable) {
            if (OptionalProvider.INSTANCE == null) {
                return null;
            }
            try {
                return Cipher.getInstance(transformation, OptionalProvider.INSTANCE).getProvider();
            } catch (GeneralSecurityException unsupported) {
                return null;
            }
        }
    }

    private static class OptionalProvider {
        static final Provider INSTANCE = load();

        static Provider load() {
            try {
                return (Provider) Class.forName("org.bouncycastle.jce.provider.BouncyCastleProvider")
                        .getDeclaredConstructor().newInstance();
            } catch (ClassNotFoundException absent) {
                return null;
            } catch (ReflectiveOperationException failure) {
                throw new IllegalStateException("无法加载 Bouncy Castle", failure);
            }
        }
    }

    public static Map<String, CryptoAlgorithm> create() {
        Map<String, CryptoAlgorithm> algorithms = new LinkedHashMap<>();
        for (CryptoAlgorithm algorithm : Arrays.asList(new Sm4CbcAlgorithm(),
                new Sm4EcbDeterministicAlgorithm(), new AesGcmAlgorithm())) {
            algorithms.put(algorithm.name(), algorithm);
        }
        for (BuiltinAlgorithms algorithm : values()) {
            if (algorithm.provider != null) {
                algorithms.put(algorithm.name(), algorithm);
            }
        }
        return algorithms;
    }

    static void validate(String name, CryptoAlgorithm registered, boolean equality) {
        if (registered instanceof BuiltinAlgorithms) {
            if (((BuiltinAlgorithms) registered).provider == null) {
                throw new IllegalStateException(name + " 缺少 JCE 实现");
            }
            if (equality && registered != AESGCMSIV) {
                throw new IllegalArgumentException(name + " 不支持 EQUAL，请用 AESGCMSIV");
            }
        }
        if (registered == null) {
            for (BuiltinAlgorithms algorithm : values()) {
                if (algorithm.name().equalsIgnoreCase(name)) {
                    throw new IllegalStateException(name + " 未注册，请检查 JCE 或 bcprov-jdk18on 依赖");
                }
            }
        }
    }

    @Override public int keyLength() { return length; }
    @Override public int ivLength() { return 12; }
    @Override public boolean deterministic() { return false; }

    @Override
    public byte[] encrypt(byte[] plain, KeyEntry key, byte[] iv) {
        return process(Cipher.ENCRYPT_MODE, plain, key, iv);
    }

    @Override
    public byte[] decrypt(byte[] cipher, KeyEntry key, byte[] iv) {
        return process(Cipher.DECRYPT_MODE, cipher, key, iv);
    }

    private byte[] process(int mode, byte[] input, KeyEntry key, byte[] iv) {
        if (provider == null || iv.length != ivLength()) {
            throw new IllegalStateException(name() + " 不可用或 IV 长度不正确");
        }
        try {
            Cipher cipher = Cipher.getInstance(transformation, provider);
            String family = this == CHACHA20POLY1305 ? "ChaCha20" : transformation.substring(0, transformation.indexOf('/'));
            AlgorithmParameterSpec params = this == CHACHA20POLY1305
                    ? new IvParameterSpec(iv) : new GCMParameterSpec(128, iv);
            byte[] label = ("Jncrypt/AEAD/" + name()).getBytes(StandardCharsets.UTF_8);
            byte[] derived = Arrays.copyOf(Sm3.hmac(key.keyUnsafe(), label), length);
            cipher.init(mode, new SecretKeySpec(derived, family), params);
            return cipher.doFinal(input);
        } catch (GeneralSecurityException failure) {
            throw new IllegalStateException(name() + " 加解密失败", failure);
        }
    }
}
