package conecta.demo;

import static org.assertj.core.api.Assertions.assertThat;

import io.zonky.test.db.postgres.embedded.EmbeddedPostgres;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.springframework.boot.WebApplicationType;
import org.springframework.boot.builder.SpringApplicationBuilder;
import org.springframework.context.ConfigurableApplicationContext;
import org.springframework.core.env.MapPropertySource;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.DriverManagerDataSource;

/**
 * Valida V1 em um PostgreSQL descartavel com o formato legado da tabela.
 * Nao usa o datasource dos testes de aplicacao nem qualquer banco compartilhado.
 */
class FlywayMigrationIsolatedTest {
    private static EmbeddedPostgres postgres;
    private static JdbcTemplate jdbc;
    private static String jdbcUrl;

    @BeforeAll
    static void criarSchemaLegado() throws Exception {
        postgres = EmbeddedPostgres.start();
        jdbcUrl = postgres.getJdbcUrl("postgres", "postgres");
        try (ConfigurableApplicationContext ignored = contexto("create", false)) {
            // Hibernate cria o schema completo representativo da aplicacao.
        }
        DriverManagerDataSource dataSource = new DriverManagerDataSource(jdbcUrl, "postgres", "postgres");
        jdbc = new JdbcTemplate(dataSource);
        jdbc.execute("ALTER TABLE sinc_operacoes DROP COLUMN usuario_id");
        jdbc.update("INSERT INTO sinc_operacoes (id, resposta_json, criada_em) "
                + "VALUES (?, ?, CURRENT_TIMESTAMP)", "legacy-op", "{}");
        // Simula um banco anterior a V2: a tabela de leituras ainda nao existe.
        jdbc.execute("DROP TABLE notificacao_leituras");
    }

    @AfterAll
    static void fecharPostgres() throws Exception {
        if (postgres != null) postgres.close();
    }

    @Test
    void autoConfiguracaoAplicaV1PreservaLegadoEValidaNasInicializacoesSeguintes() {
        try (ConfigurableApplicationContext ignored = contexto("validate", true)) {
            // A inicializacao prova a auto-configuracao do Spring Boot; nao ha
            // chamada manual ao Flyway neste teste.
        }

        assertThat(jdbc.queryForObject(
                "SELECT usuario_id FROM sinc_operacoes WHERE id = 'legacy-op'", Long.class))
                .isNull();
        assertThat(jdbc.queryForObject(
                "SELECT data_type FROM information_schema.columns "
                 + "WHERE table_name = 'sinc_operacoes' AND column_name = 'usuario_id'",
                 String.class)).isEqualTo("bigint");
        assertThat(jdbc.queryForObject(
                "SELECT is_nullable FROM information_schema.columns "
                        + "WHERE table_name = 'sinc_operacoes' AND column_name = 'usuario_id'",
                String.class)).isEqualTo("YES");
        assertThat(jdbc.queryForObject(
                "SELECT count(*) FROM flyway_schema_history "
                        + "WHERE version = '1' AND success",
                Integer.class)).isEqualTo(1);
        assertThat(jdbc.queryForObject(
                "SELECT count(*) FROM flyway_schema_history "
                        + "WHERE version = '2' AND success",
                Integer.class)).isEqualTo(1);
        // V2 cria a tabela vazia: nenhum backfill da coluna legada.
        assertThat(jdbc.queryForObject(
                "SELECT count(*) FROM notificacao_leituras", Integer.class))
                .isZero();
        assertThat(jdbc.queryForObject(
                "SELECT count(*) FROM information_schema.columns "
                        + "WHERE table_name = 'notificacoes' AND column_name = 'lida'",
                Integer.class)).isEqualTo(1);
        assertThat(jdbc.queryForObject(
                "SELECT count(*) FROM information_schema.table_constraints "
                        + "WHERE table_name = 'notificacao_leituras' "
                        + "AND constraint_type = 'PRIMARY KEY'",
                Integer.class)).isEqualTo(1);
        assertThat(jdbc.queryForObject(
                "SELECT count(*) FROM pg_indexes WHERE tablename = 'notificacao_leituras' "
                        + "AND indexname = 'ix_notificacao_leituras_usuario_id'",
                Integer.class)).isEqualTo(1);
        assertThat(jdbc.queryForObject(
                "SELECT count(*) FROM information_schema.table_constraints "
                        + "WHERE table_name = 'notificacao_leituras' "
                        + "AND constraint_type = 'FOREIGN KEY'",
                Integer.class)).isEqualTo(2);
        assertThat(jdbc.queryForObject(
                "SELECT count(*) FROM pg_indexes WHERE tablename = 'sinc_operacoes' "
                        + "AND indexname = 'ux_sinc_operacoes_id_global'", Integer.class))
                .isEqualTo(0);
        assertThat(jdbc.queryForObject(
                "SELECT count(*) FROM information_schema.table_constraints "
                        + "WHERE table_name = 'sinc_operacoes' AND constraint_type = 'PRIMARY KEY'",
                Integer.class)).isEqualTo(1);
        assertThat(jdbc.queryForObject(
                "SELECT count(*) FROM pg_indexes WHERE tablename = 'sinc_operacoes' "
                        + "AND indexname = 'ix_sinc_operacoes_usuario_id'", Integer.class))
                .isEqualTo(1);
        assertThat(jdbc.queryForObject(
                "SELECT convalidated FROM pg_constraint "
                + "WHERE conname = 'fk_sinc_operacoes_usuario'", Boolean.class))
                .isFalse();
        assertThat(jdbc.queryForObject(
                "SELECT count(*) FROM information_schema.table_constraints "
                        + "WHERE table_name = 'sinc_operacoes' AND constraint_type = 'PRIMARY KEY'",
                Integer.class)).isEqualTo(1);

        jdbc.update("INSERT INTO usuarios "
                + "(id, nome, email, senha, perfil, unidade_id) "
                + "VALUES (?, ?, ?, ?, ?, ?)",
                42L, "Migration User", "migration@edu.df.senac.br",
                "Senha.123", "ADMIN", 1001L);
        jdbc.update("INSERT INTO sinc_operacoes (id, resposta_json, usuario_id, criada_em) "
                + "VALUES (?, ?, ?, CURRENT_TIMESTAMP)", "owned-op", "{}", 42L);
        assertThat(jdbc.queryForObject(
                "SELECT usuario_id FROM sinc_operacoes WHERE id = 'owned-op'", Long.class))
                .isEqualTo(42L);

        int historicoAntes = jdbc.queryForObject(
                "SELECT count(*) FROM flyway_schema_history WHERE version = '1' AND success",
                Integer.class);
        try (ConfigurableApplicationContext ignored = contexto("validate", true)) {
            // Uma segunda inicializacao prova que a migration nao e repetida e
            // que o Hibernate continua validando o schema migrado.
        }
        assertThat(jdbc.queryForObject(
                "SELECT count(*) FROM flyway_schema_history WHERE version = '1' AND success",
                Integer.class)).isEqualTo(historicoAntes);
    }

    private static ConfigurableApplicationContext contexto(String ddlAuto, boolean flywayEnabled) {
        return new SpringApplicationBuilder(DemoApplication.class)
                .web(WebApplicationType.NONE)
                .initializers(context -> context.getEnvironment().getPropertySources().addFirst(
                        new MapPropertySource("isolatedMigration", java.util.Map.of(
                                "spring.datasource.url", jdbcUrl,
                                "spring.datasource.username", "postgres",
                                "spring.datasource.password", "postgres",
                                "spring.datasource.driver-class-name", "org.postgresql.Driver",
                                 "spring.flyway.enabled", Boolean.toString(flywayEnabled),
                                 "spring.flyway.baseline-on-migrate", "true",
                                 "spring.flyway.baseline-version", "0",
                                "spring.jpa.hibernate.ddl-auto", ddlAuto,
                                "JWT_SECRET", "teste-seguro-com-pelo-menos-32-caracteres-123456"))))
                .run();
    }
}
