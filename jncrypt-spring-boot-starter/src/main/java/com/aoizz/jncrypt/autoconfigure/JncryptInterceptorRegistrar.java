package com.aoizz.jncrypt.autoconfigure;

import com.aoizz.jncrypt.mybatis.JncryptInterceptor;
import org.apache.ibatis.session.SqlSessionFactory;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.beans.factory.SmartInitializingSingleton;
import org.springframework.boot.autoconfigure.condition.ConditionalOnClass;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.context.annotation.Configuration;

import java.util.List;

/**
 * 把 {@link JncryptInterceptor} 注入到所有 {@link SqlSessionFactory}。
 *
 * <p>用 {@link SmartInitializingSingleton} 而不是 {@code @Bean}，原因：</p>
 * <ul>
 *   <li>MyBatis-Spring 只会把容器中 <b>类型为 Interceptor 且已注册</b> 的 Bean 装配进
 *       SqlSessionFactory；直接声明 Bean 在部分版本/自定义 SqlSessionFactory 场景下不生效。</li>
 *   <li>这里主动加进去，多数据源时每个工厂都能覆盖到。</li>
 * </ul>
 *
 * <p>注意不要重复添加：若某工厂已含本拦截器实例则跳过。</p>
 */
@Configuration(proxyBeanMethods = false)
@ConditionalOnClass(SqlSessionFactory.class)
@ConditionalOnProperty(prefix = "jncrypt", name = "enabled", havingValue = "true", matchIfMissing = true)
public class JncryptInterceptorRegistrar implements SmartInitializingSingleton {

    private static final Logger log = LoggerFactory.getLogger(JncryptInterceptorRegistrar.class);

    private final ObjectProvider<SqlSessionFactory> factories;
    private final ObjectProvider<JncryptInterceptor> interceptor;

    public JncryptInterceptorRegistrar(ObjectProvider<SqlSessionFactory> factories,
                                       ObjectProvider<JncryptInterceptor> interceptor) {
        this.factories = factories;
        this.interceptor = interceptor;
    }

    @Override
    public void afterSingletonsInstantiated() {
        JncryptInterceptor target = interceptor.getIfAvailable();
        if (target == null) {
            return;
        }
        List<SqlSessionFactory> all = factories.orderedStream().collect(java.util.stream.Collectors.toList());
        if (all.isEmpty()) {
            log.warn("未找到 SqlSessionFactory，Jncrypt 拦截器未生效。"
                    + "请确认使用的是 mybatis-spring-boot-starter");
            return;
        }
        for (SqlSessionFactory factory : all) {
            boolean exists = factory.getConfiguration().getInterceptors().stream()
                    .anyMatch(i -> i instanceof JncryptInterceptor);
            if (!exists) {
                factory.getConfiguration().addInterceptor(target);
                log.info("Jncrypt 拦截器已注册到 {}", factory.getConfiguration().getEnvironment().getId());
            }
        }
    }
}
