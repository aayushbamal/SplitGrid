package com.splitgrid.config;

import java.util.ArrayList;
import java.util.List;
import javax.sql.DataSource;
import org.flywaydb.core.Flyway;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.ApplicationRunner;
import org.springframework.boot.autoconfigure.condition.ConditionalOnWebApplication;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.core.env.Environment;
import org.springframework.util.StringUtils;

/**
 * Validates Flyway schema history on API startup without executing DDL migrations.
 * Tries configured validation URL first, then falls back across configured probe hosts
 * so API restarts succeed while a single YugabyteDB node is down.
 */
@Configuration
@ConditionalOnWebApplication
public class FlywayValidationConfig {

    private static final Logger log = LoggerFactory.getLogger(FlywayValidationConfig.class);

    @Bean
    public ApplicationRunner flywayHistoryValidator(
        AppProperties props,
        DataSource dataSource,
        Environment env
    ) {
        return args -> {
            if (!props.flyway().validateOnBoot()) {
                log.info("Flyway boot validation skipped by configuration.");
                return;
            }
            String dbUser = env.getProperty("spring.datasource.username", "");
            String dbPassword = env.getProperty("spring.datasource.password", "");
            List<String> urls = candidateUrls(props, env);

            if (urls.isEmpty()) {
                Flyway.configure()
                    .dataSource(dataSource)
                    .locations("classpath:db/migration")
                    .load()
                    .validate();
                log.info("Flyway schema history validation passed via runtime DataSource.");
                return;
            }

            Exception lastFailure = null;
            for (String url : urls) {
                try {
                    Flyway.configure()
                        .dataSource(url, dbUser, dbPassword)
                        .driver("org.postgresql.Driver")
                        .locations("classpath:db/migration")
                        .load()
                        .validate();
                    log.info("Flyway schema history validation passed against {}.", url);
                    return;
                } catch (Exception ex) {
                    lastFailure = ex;
                    log.warn("Flyway validation failed against {}: {}", url, ex.getClass().getSimpleName());
                }
            }
            throw new IllegalStateException("Flyway validation failed against all candidate endpoints.", lastFailure);
        };
    }

    private List<String> candidateUrls(AppProperties props, Environment env) {
        List<String> urls = new ArrayList<>();
        String primary = props.flyway().validationUrl();
        if (StringUtils.hasText(primary)) {
            urls.add(primary.trim());
        }
        String dbName = env.getProperty("DB_NAME", "splitgrid");
        String hosts = props.probes() != null ? props.probes().hosts() : null;
        if (StringUtils.hasText(hosts)) {
            for (String host : hosts.split(",")) {
                String trimmed = host.trim();
                if (!trimmed.isEmpty()) {
                    String candidate = "jdbc:postgresql://" + trimmed + "/" + dbName;
                    if (!urls.contains(candidate)) {
                        urls.add(candidate);
                    }
                }
            }
        }
        return urls;
    }
}
