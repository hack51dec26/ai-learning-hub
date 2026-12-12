package com.klx.learninghub.support;

import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;
import org.springframework.test.web.servlet.request.MockMvcRequestBuilders;
import org.testcontainers.postgresql.PostgreSQLContainer;

/**
 * Base dos testes de integração: um Postgres real (partilhado por todas as classes de teste) com TODAS as migrações
 * Flyway, incluindo as cargas de dados. Os testes que alteram dados usam @Transactional (rollback no fim).
 */
@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("test")
public abstract class AbstractIntegrationTest {

    /** Utilizadores demo do FD 3.9 (carga V101). */
    public static final String EMPLOYEE = "adriana.esteves.00279@example.invalid";
    public static final String MANAGER = "adriana.ramos.01875@example.invalid";
    public static final String TRAINING_FINANCE = "pedro.almeida.luar.00030@example.invalid";

    private static final PostgreSQLContainer POSTGRES = new PostgreSQLContainer("postgres:16-alpine");

    static {
        POSTGRES.start();   // singleton: arranca uma vez por JVM e é removido pelo Ryuk no fim
    }

    @DynamicPropertySource
    static void datasource(DynamicPropertyRegistry registry) {
        registry.add("spring.datasource.url", POSTGRES::getJdbcUrl);
        registry.add("spring.datasource.username", POSTGRES::getUsername);
        registry.add("spring.datasource.password", POSTGRES::getPassword);
    }

    @Autowired
    protected MockMvc mvc;

    @Autowired
    protected JdbcTemplate jdbc;

    protected static MockHttpServletRequestBuilder get(String url, String email, String role) {
        return MockMvcRequestBuilders.get(url).header("X-Session-Email", email).header("X-Session-Role", role);
    }

    protected static MockHttpServletRequestBuilder put(String url, String email, String role, String json) {
        return MockMvcRequestBuilders.put(url).header("X-Session-Email", email).header("X-Session-Role", role)
                .contentType("application/json").content(json);
    }

    protected static MockHttpServletRequestBuilder post(String url, String email, String role) {
        return MockMvcRequestBuilders.post(url).header("X-Session-Email", email).header("X-Session-Role", role);
    }
}
