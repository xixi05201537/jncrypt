package com.aoizz.jncrypt.sample;

import org.mybatis.spring.annotation.MapperScan;
import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;

/**
 * Jncrypt 演示应用。
 *
 * <p>注意：这里没有任何与 Jncrypt 相关的配置类、Bean 定义或初始化代码。
 * 引入 starter、在实体上打注解，就是全部接入成本。</p>
 */
@SpringBootApplication
@MapperScan("com.aoizz.jncrypt.sample.mapper")
public class SampleApplication {

    public static void main(String[] args) {
        SpringApplication.run(SampleApplication.class, args);
    }
}
