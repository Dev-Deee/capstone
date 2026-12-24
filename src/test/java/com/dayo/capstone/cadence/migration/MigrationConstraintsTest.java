package com.dayo.capstone.cadence.migration;

import com.dayo.capstone.cadence.audit.enums.AuditAction;
import com.dayo.capstone.cadence.common.enums.Permission;
import com.dayo.capstone.cadence.notification.model.NotificationType;
import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Arrays;
import java.util.List;
import java.util.Set;
import java.util.TreeSet;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Collectors;
import java.util.stream.Stream;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * ddl-auto=update never widens CHECK constraints on existing @Enumerated(STRING)
 * columns, so dated migrations in docker/migrations rebuild them, run in filename
 * order, with the last rebuild winning. After every migration has run, the last
 * rebuild of each constraint must accept every value of its enum, or an existing
 * database refuses rows the code writes. H2 builds its own constraints from the
 * enums, so the other tests can't see this.
 */
class MigrationConstraintsTest {

    private static final Path MIGRATIONS = Path.of("docker/migrations");

    @Test
    void theLastNotificationTypeRebuildAcceptsEveryNotificationType() throws IOException {
        assertThat(lastRebuild("notification_type_check"))
                .isEqualTo(names(NotificationType.values()));
    }

    @Test
    void theLastAuditActionRebuildAcceptsEveryAuditAction() throws IOException {
        assertThat(lastRebuild("audit_log_action_check"))
                .isEqualTo(names(AuditAction.values()));
    }

    @Test
    void theLastPermissionRebuildAcceptsEveryPermission() throws IOException {
        assertThat(lastRebuild("admin_role_permission_permission_check"))
                .isEqualTo(names(Permission.values()));
    }

    // B2: the database layer of "one unresolved dispute per item". H2 has no
    // partial indexes, so the integration tests can't run it; this checks the
    // migration has it, and the B2 PR shows it refusing a second row on Postgres.
    @Test
    void theDisputesMigrationAllowsOneUnresolvedDisputePerItem() throws IOException {
        String sql = Files.readString(MIGRATIONS.resolve("2026-12-27_disputes.sql")).replaceAll("\\s+", " ");
        assertThat(sql).contains("CREATE UNIQUE INDEX IF NOT EXISTS uq_dispute_unresolved_item ON dispute (item_key) "
                + "WHERE status IN ('OPEN', 'IN_REVIEW');");
    }

    private static Set<String> names(Enum<?>[] values) {
        return Arrays.stream(values).map(Enum::name).collect(Collectors.toCollection(TreeSet::new));
    }

    // The value list of the last "ADD CONSTRAINT <name> CHECK (... IN (...))" across
    // the migrations in the order they run.
    private static Set<String> lastRebuild(String constraint) throws IOException {
        List<Path> files;
        try (Stream<Path> s = Files.list(MIGRATIONS)) {
            files = s.filter(p -> p.getFileName().toString().endsWith(".sql")).sorted().toList();
        }
        Pattern add = Pattern.compile("ADD\\s+CONSTRAINT\\s+" + constraint + "\\s+CHECK\\s*\\([^(]*IN\\s*\\(([^)]*)\\)",
                Pattern.CASE_INSENSITIVE);
        Set<String> last = null;
        for (Path f : files) {
            Matcher m = add.matcher(Files.readString(f));
            while (m.find()) {
                last = Pattern.compile("'([A-Z_]+)'").matcher(m.group(1)).results()
                        .map(r -> r.group(1)).collect(Collectors.toCollection(TreeSet::new));
            }
        }
        assertThat(last).as("no migration rebuilds " + constraint).isNotNull();
        return last;
    }
}
