package com.aoizz.jncrypt.jpa;

import com.aoizz.jncrypt.jpa.javax.EncryptedConverter;
import com.aoizz.jncrypt.jpa.javax.SearchableConverter;
import org.junit.jupiter.api.Test;
import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.EnableAutoConfiguration;
import org.springframework.boot.autoconfigure.domain.EntityScan;
import org.springframework.context.ConfigurableApplicationContext;
import org.springframework.context.annotation.Configuration;

import javax.persistence.Convert;
import javax.persistence.Entity;
import javax.persistence.EntityManager;
import javax.persistence.EntityManagerFactory;
import javax.persistence.Id;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

class JpaIntegrationTest {
    @Configuration(proxyBeanMethods = false)
    @EnableAutoConfiguration
    @EntityScan(basePackageClasses = JpaIntegrationTest.class)
    static class Application {
    }

    @Entity(name = "Customer")
    static class Customer {
        @Id
        Long id;
        @Convert(converter = EncryptedConverter.class)
        String mobile;
        @Convert(converter = SearchableConverter.class)
        String account;
        String nickname;
    }

    @Test
    void encryptedRoundTripAndQuery() {
        try (ConfigurableApplicationContext context = SpringApplication.run(Application.class,
                "--spring.datasource.url=jdbc:h2:mem:jpa", "--spring.jpa.hibernate.ddl-auto=create-drop",
                "--jncrypt.crypto.key=0123456789abcdeffedcba9876543210")) {
            EntityManager manager = context.getBean(EntityManagerFactory.class).createEntityManager();
            try {
                manager.getTransaction().begin();
                Customer customer = new Customer();
                customer.id = 1L;
                customer.mobile = "13812348000";
                customer.account = "订单-01";
                manager.persist(customer);
                manager.flush();
                assertEquals("13812348000", customer.mobile);
                Object[] raw = (Object[]) manager.createNativeQuery("select mobile, account from customer").getSingleResult();
                assertTrue(raw[0].toString().startsWith("ENC$"));
                assertTrue(raw[1].toString().startsWith("ENC$"));
                manager.clear();
                Customer loaded = manager.createQuery("select customer from Customer customer where customer.account = :account", Customer.class)
                        .setParameter("account", "订单-01").getSingleResult();
                assertEquals("订单-01", loaded.account);
                loaded.nickname = "更新";
                manager.flush();
                manager.clear();
                assertEquals("13812348000", manager.find(Customer.class, 1L).mobile);
                manager.getTransaction().commit();
            } finally {
                manager.close();
            }
        }
    }
}
