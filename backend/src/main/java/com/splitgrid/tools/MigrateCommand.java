package com.splitgrid.tools;

import com.splitgrid.config.AppProperties;
import org.flywaydb.core.Flyway;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.ApplicationArguments;
import org.springframework.boot.ApplicationRunner;
import org.springframework.context.annotation.Profile;
import org.springframework.stereotype.Component;
import org.springframework.util.StringUtils;

/**
 * One-shot Flyway migration runner executed under sg_owner via the 'migrate' Spring profile.
 * Uses org.postgresql.Driver separately from the runtime YugabyteDB smart driver.
 */
@Component
@Profile("migrate")
public class MigrateCommand implements ApplicationRunner {

    private static final Logger log = LoggerFactory.getLogger(MigrateCommand.class);

    private final AppProperties.MigrationProps migrationProps;

    public MigrateCommand(AppProperties props) {
        this.migrationProps = props.migration();
    }

    @Override
    public void run(ApplicationArguments args) {
        if (!StringUtils.hasText(migrationProps.jdbcUrl())
            || !StringUtils.hasText(migrationProps.user())
            || !StringUtils.hasText(migrationProps.password())) {
            throw new IllegalStateException("MIGRATION_JDBC_URL, DB_OWNER_USER, and DB_OWNER_PASSWORD are required.");
        }

        Flyway flyway = Flyway.configure()
            .dataSource(migrationProps.jdbcUrl(), migrationProps.user(), migrationProps.password())
            .locations("classpath:db/migration")
            .driver("org.postgresql.Driver")
            .validateOnMigrate(true)
            .load();

        var result = flyway.migrate();
        log.info(
            "Flyway migration complete: executed={}, targetSchemaVersion={}, success={}",
            result.migrationsExecuted,
            result.targetSchemaVersion,
            result.success
        );
    }
}
