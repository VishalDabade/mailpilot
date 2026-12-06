package com.mailpilot.common.tenant.guard;

/**
 * Hand-over between the Hibernate inspector and the JDBC wrapper: the SQL string Hibernate is about
 * to prepare was already checked (with the entity-DML exemption), so the JDBC layer skips it. Matched
 * by identity, so hand-written SQL with the same text is still checked strictly.
 */
final class CheckedSql {

    private static final ThreadLocal<String> LAST = new ThreadLocal<>();

    private CheckedSql() {}

    static void mark(String sql) {
        LAST.set(sql);
    }

    @SuppressWarnings("StringEquality")
    static boolean consume(String sql) {
        String last = LAST.get();
        if (last != null && last == sql) {
            LAST.remove();
            return true;
        }
        return false;
    }
}
