package com.aoizz.jncrypt.sample.extension;

import org.mybatis.spring.annotation.MapperScan;
import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;

/**
 * 扩展示例应用。
 *
 * <p>本模块演示四种扩展方式，每种都对应一个可运行的示例类：</p>
 * <ol>
 *   <li>{@link com.aoizz.jncrypt.sample.extension.crypto.XorAlgorithm} —— 自定义加密算法</li>
 *   <li>{@link com.aoizz.jncrypt.sample.extension.desensitize.CustomMaskHandler} —— 自定义脱敏规则</li>
 *   <li>{@link com.aoizz.jncrypt.sample.extension.key.InMemoryKmsKeyProvider} —— 自定义密钥来源</li>
 *   <li>{@link com.aoizz.jncrypt.sample.extension.handler.EncryptDateTypeHandler} —— 自定义类型处理器</li>
 * </ol>
 */
@SpringBootApplication
@MapperScan("com.aoizz.jncrypt.sample.extension.mapper")
public class ExtensionApplication {

    public static void main(String[] args) {
        SpringApplication.run(ExtensionApplication.class, args);
    }
}
