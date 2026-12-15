package com.yourname.gst;

import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;
import org.springframework.context.annotation.Bean;
import org.springframework.data.jpa.repository.config.EnableJpaRepositories;
import org.springframework.security.config.annotation.method.configuration.EnableMethodSecurity;
import org.springframework.transaction.support.TransactionTemplate;

/**
 * Main application class for the GST Invoice Processor.
 *
 * To run:
 * 1. Create database: createdb gstdb
 * 2. Set environment variables:
 *    - DB_URL=jdbc:postgresql://localhost:5432/gstdb
 *    - DB_USER=postgres
 *    - DB_PASSWORD=postgres
 *    - APP_ADMIN_USERNAME=admin
 *    - APP_ADMIN_PASSWORD_HASH=<bcrypt-hash>
 * 3. Run: mvn spring-boot:run
 */
@SpringBootApplication
@EnableJpaRepositories
@EnableMethodSecurity
public class GstApplication {

    @Bean
    public TransactionTemplate transactionTemplate(org.springframework.transaction.PlatformTransactionManager txManager) {
        return new TransactionTemplate(txManager);
    }

    public static void main(String[] args) {
        SpringApplication.run(GstApplication.class, args);
    }

}