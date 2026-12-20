package com.securedoc.platform.application.error;

import java.sql.SQLException;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Optional;
import java.util.regex.Pattern;

/**
 * Task 0150 (D21): what a database failure really was, safe to log. The type of the failure as thrown (for example
 * {@code JpaSystemException}), the SQLSTATE of the first SQL failure in its cause chain, and the table when the driver
 * names it (PostgreSQL does for a refused rule, not for a value too long), and the constraint a refused rule broke. Never
 * the failure's message: it can hold SQL or document values. The app's connection also asks the driver to leave the
 * server's detail out of that message ({@code logServerErrorDetail=false} in application.yml).
 *
 * <p>SQLSTATE class 22 (data exception, for example 22001 value too long) and 23 (integrity rule) are a write the
 * database refused: LexaVault's fault, not an outage ({@code LV-SYS-017}). Everything else stays "Database not
 * available" ({@code LV-SYS-003}), class 08 (connection) first among them.
 */
public record DatabaseFailure(String type, String sqlState, String table, String constraint) {

    private static final int MAX_DEPTH = 12;
    /** A table or constraint name as PostgreSQL gives it; anything else is left out. */
    private static final Pattern NAME = Pattern.compile("[A-Za-z_][A-Za-z0-9_]{0,62}");
    private static final Pattern STATE = Pattern.compile("[0-9A-Z]{5}");

    /** The database failure in {@code failure}, or empty when it is not one ({@link LvErrorCodes#isDatabaseFailure}). */
    public static Optional<DatabaseFailure> of(Throwable failure) {
        if (failure == null || !LvErrorCodes.isDatabaseFailure(failure)) return Optional.empty();
        SQLException sql = firstSql(failure);
        String state = sql == null ? null : sql.getSQLState();
        if (state != null && !STATE.matcher(state).matches()) state = null;
        return Optional.of(new DatabaseFailure(failure.getClass().getSimpleName(), state, serverName(sql, "getTable"),
                serverName(sql, "getConstraint")));
    }

    /** The SQLSTATE of the first SQL failure in the chain, or null. */
    public static String sqlState(Throwable failure) {
        SQLException sql = firstSql(failure);
        return sql == null ? null : sql.getSQLState();
    }

    /** SQLSTATE class 22 or 23: the database refused the write. */
    public boolean writeRefused() {
        return writeRefused(sqlState);
    }

    static boolean writeRefused(String sqlState) {
        return sqlState != null && (sqlState.startsWith("22") || sqlState.startsWith("23"));
    }

    /** For the failure line: {@code type}, {@code sqlState}, {@code table} and {@code constraint}, the last three only when known. */
    public Map<String, String> logDetails() {
        Map<String, String> details = new LinkedHashMap<>();
        details.put("type", type);
        if (sqlState != null) details.put("sqlState", sqlState);
        if (table != null) details.put("table", table);
        if (constraint != null) details.put("constraint", constraint);
        return details;
    }

    /** {@code type=… sqlState=… table=… constraint=…}, the last three only when known. */
    public String logText() {
        StringBuilder text = new StringBuilder();
        logDetails().forEach((k, v) -> text.append(text.isEmpty() ? "" : " ").append(k).append('=').append(v));
        return text.toString();
    }

    private static SQLException firstSql(Throwable failure) {
        int depth = 0;
        for (Throwable current = failure; current != null && depth < MAX_DEPTH; current = current.getCause(), depth++) {
            if (current instanceof SQLException sql) {
                for (SQLException next = sql; next != null; next = next.getNextException()) {
                    if (next.getSQLState() != null) return next;
                }
                return sql;
            }
            if (current.getCause() == current) break;
        }
        return null;
    }

    /** A name the PostgreSQL driver gives (table, constraint), read by name (the application does not depend on the driver). */
    private static String serverName(SQLException sql, String getter) {
        if (sql == null) return null;
        try {
            Object message = sql.getClass().getMethod("getServerErrorMessage").invoke(sql);
            if (message == null) return null;
            Object value = message.getClass().getMethod(getter).invoke(message);
            return value instanceof String name && NAME.matcher(name).matches() ? name : null;
        } catch (ReflectiveOperationException | RuntimeException notThere) {
            return null;
        }
    }
}
