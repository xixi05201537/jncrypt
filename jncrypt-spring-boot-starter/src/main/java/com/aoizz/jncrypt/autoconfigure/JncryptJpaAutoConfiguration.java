package com.aoizz.jncrypt.autoconfigure;

import org.springframework.boot.autoconfigure.condition.ConditionalOnClass;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.context.annotation.Configuration;
import org.springframework.context.annotation.Import;

@Configuration(proxyBeanMethods = false)
@ConditionalOnClass(name = "org.springframework.orm.jpa.LocalContainerEntityManagerFactoryBean")
@ConditionalOnProperty(prefix = "jncrypt", name = "enabled", havingValue = "true", matchIfMissing = true)
@Import(JncryptEngineConfiguration.class)
public class JncryptJpaAutoConfiguration {
}
