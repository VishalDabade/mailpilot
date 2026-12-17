package com.mailpilot.identity.account.domain;

import static org.assertj.core.api.Assertions.assertThat;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Collectors;
import org.junit.jupiter.api.Test;

/** docs/permission-catalog.md must list exactly the code catalog, in the same order. */
class PermissionCatalogDocTest {

    private static final Path DOC = Path.of("../../../docs/permission-catalog.md");
    private static final Pattern ROW = Pattern.compile(
            "^\\| `([a-z_]+\\.[a-z_]+\\.[a-z_]+)` \\| ([^|]+) \\| ([^|]+) \\| (yes|no) \\| ([^|]+) \\|.*$");

    @Test
    void documentMatchesTheCatalog() throws IOException {
        List<Matcher> rows = Files.readAllLines(DOC).stream()
                .map(ROW::matcher)
                .filter(Matcher::matches)
                .toList();

        assertThat(rows.stream().map(m -> m.group(1)))
                .as("permissions in %s", DOC)
                .containsExactlyElementsOf(PermissionCatalog.ALL.stream()
                        .map(PermissionCatalog.Permission::code)
                        .toList());

        for (Matcher row : rows) {
            PermissionCatalog.Permission p =
                    PermissionCatalog.find(row.group(1)).orElseThrow();
            assertThat(row.group(2).trim()).as("name of %s", p.code()).isEqualTo(p.name());
            assertThat(row.group(3).trim()).as("description of %s", p.code()).isEqualTo(p.description());
            assertThat(row.group(4)).as("OWN of %s", p.code()).isEqualTo(p.ownScope() ? "yes" : "no");
            assertThat(row.group(5).trim()).as("default roles of %s", p.code()).isEqualTo(defaultRoles(p));
        }
    }

    private static String defaultRoles(PermissionCatalog.Permission p) {
        Map<String, Boolean> granted = RoleTemplates.ALL.stream()
                .collect(Collectors.toMap(
                        RoleTemplates.Template::name,
                        t -> t.grants().test(p),
                        (a, b) -> a,
                        java.util.LinkedHashMap::new));
        String names = granted.entrySet().stream()
                .filter(Map.Entry::getValue)
                .map(Map.Entry::getKey)
                .collect(Collectors.joining(", "));
        return names.isEmpty() ? "none" : names;
    }
}
