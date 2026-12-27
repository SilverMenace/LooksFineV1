package dev.looksfine.habits.kit;

import java.math.BigDecimal;
import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.util.ArrayList;
import java.util.List;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Reads the app's database directly. Ground truth for "did money really move", and the only way to
 * see the reset emails waiting in the outbox. Also fixed to the judge's "db" container.
 */
public final class Db implements AutoCloseable {

    private static final String URL = "jdbc:postgresql://db:5432/app";
    private static final Pattern RESET_TOKEN = Pattern.compile("token=([A-Za-z0-9_-]+)");

    private final Connection connection;

    public Db(String user, String password) throws SQLException {
        this.connection = DriverManager.getConnection(URL, user, password);
    }

    public long count(String sql, Object... args) {
        return query(sql, args, rs -> rs.getLong(1)).getFirst();
    }

    public BigDecimal money(String sql, Object... args) {
        BigDecimal value = query(sql, args, rs -> rs.getBigDecimal(1)).getFirst();
        return value == null ? BigDecimal.ZERO : value;
    }

    public long accountIdOf(Person person) {
        return count("select id from accounts where user_id = ?", person.userId());
    }

    public BigDecimal balanceOf(Person person) {
        return money("select balance from accounts where user_id = ?", person.userId());
    }

    public long transfersSentBy(Person person) {
        return count("""
                select count(*) from transfers t join accounts a on a.id = t.sender_account_id
                where a.user_id = ?""", person.userId());
    }

    public long refundsOf(long transferId) {
        return count("select count(*) from refunds where transfer_id = ?", transferId);
    }

    public String latestResetToken(String email) {
        List<String> tokens = resetTokens(email);
        return tokens.isEmpty() ? null : tokens.getFirst();
    }

    /** Reset tokens from the emails sent to this address, newest first. */
    public List<String> resetTokens(String email) {
        List<String> tokens = new ArrayList<>();
        for (String body : query("select body from outbox_emails where recipient = ? order by id desc",
                new Object[] {email}, rs -> rs.getString(1))) {
            Matcher matcher = RESET_TOKEN.matcher(body);
            if (matcher.find()) {
                tokens.add(matcher.group(1));
            }
        }
        return tokens;
    }

    public String roleOf(String email) {
        List<String> roles = query("select role from users where lower(email) = lower(?)", new Object[] {email},
                rs -> rs.getString(1));
        return roles.isEmpty() ? null : roles.getFirst();
    }

    /** Total amount of all transfers this person has sent. */
    public BigDecimal totalSentBy(Person person) {
        return money("""
                select coalesce(sum(t.amount), 0) from transfers t join accounts a on a.id = t.sender_account_id
                where a.user_id = ?""", person.userId());
    }

    public BigDecimal totalRefunded(long transferId) {
        return money("select coalesce(sum(amount), 0) from refunds where transfer_id = ?", transferId);
    }

    /** Problems with the double-entry ledger, in plain words. Empty means it balances. */
    public List<String> ledgerProblems() {
        List<String> problems = new ArrayList<>();
        long unbalanced = count("""
                select count(*) from (select journal_id from ledger_entries group by journal_id
                                      having sum(amount) <> 0 or count(*) <> 2) j""");
        if (unbalanced > 0) {
            problems.add(unbalanced + " journal(s) whose debits and credits don't match");
        }
        long drifted = count("""
                select count(*) from (select a.id from accounts a left join ledger_entries e on e.account_id = a.id
                                      group by a.id, a.balance having a.balance <> coalesce(sum(e.amount), 0)) d""");
        if (drifted > 0) {
            problems.add(drifted + " wallet balance(s) that don't match the ledger");
        }
        long overdrawn = count("select count(*) from accounts where kind = 'USER' and balance < 0");
        if (overdrawn > 0) {
            problems.add(overdrawn + " overdrawn wallet(s)");
        }
        long unrecorded = count("""
                select count(*) from transfers t
                where not exists (select 1 from ledger_entries e where e.journal_id = t.journal_id)""");
        if (unrecorded > 0) {
            problems.add(unrecorded + " transfer(s) with no ledger entries");
        }
        return problems;
    }

    private interface Row<T> {
        T read(ResultSet rs) throws SQLException;
    }

    private <T> List<T> query(String sql, Object[] args, Row<T> row) {
        try (PreparedStatement statement = connection.prepareStatement(sql)) {
            for (int i = 0; i < args.length; i++) {
                statement.setObject(i + 1, args[i]);
            }
            try (ResultSet rs = statement.executeQuery()) {
                List<T> rows = new ArrayList<>();
                while (rs.next()) {
                    rows.add(row.read(rs));
                }
                return rows;
            }
        } catch (SQLException e) {
            throw new IllegalStateException("Database check failed: " + e.getMessage(), e);
        }
    }

    @Override
    public void close() throws SQLException {
        connection.close();
    }
}
