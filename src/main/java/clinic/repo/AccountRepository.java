package clinic.repo;

import clinic.model.Account;

import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Statement;
import java.util.Optional;

public final class AccountRepository {
    private static final String BASE_SELECT =
            "SELECT a.id, a.username, a.password_hash, a.role, a.active,"
                    + " d.id AS doctor_id, d.name AS doctor_name"
                    + " FROM accounts a LEFT JOIN doctors d ON d.account_id = a.id ";

    public Optional<Account> findByUsername(Connection c, String username) throws SQLException {
        try (PreparedStatement ps = c.prepareStatement(BASE_SELECT + "WHERE a.username = ?")) {
            ps.setString(1, username);
            try (ResultSet rs = ps.executeQuery()) {
                return rs.next() ? Optional.of(map(rs)) : Optional.empty();
            }
        }
    }

    public Optional<Account> findById(Connection c, int id) throws SQLException {
        try (PreparedStatement ps = c.prepareStatement(BASE_SELECT + "WHERE a.id = ?")) {
            ps.setInt(1, id);
            try (ResultSet rs = ps.executeQuery()) {
                return rs.next() ? Optional.of(map(rs)) : Optional.empty();
            }
        }
    }

    public boolean usernameExists(Connection c, String username, Integer excludeAccountId) throws SQLException {
        String sql = "SELECT 1 FROM accounts WHERE username = ?"
                + (excludeAccountId == null ? "" : " AND id <> ?") + " LIMIT 1";
        try (PreparedStatement ps = c.prepareStatement(sql)) {
            ps.setString(1, username);
            if (excludeAccountId != null) {
                ps.setInt(2, excludeAccountId);
            }
            try (ResultSet rs = ps.executeQuery()) {
                return rs.next();
            }
        }
    }

    public int insert(Connection c, String username, String passwordHash, String role, boolean active)
            throws SQLException {
        try (PreparedStatement ps = c.prepareStatement(
                "INSERT INTO accounts(username, password_hash, role, active) VALUES (?,?,?,?)",
                Statement.RETURN_GENERATED_KEYS)) {
            ps.setString(1, username);
            ps.setString(2, passwordHash);
            ps.setString(3, role);
            ps.setInt(4, active ? 1 : 0);
            ps.executeUpdate();
            try (ResultSet keys = ps.getGeneratedKeys()) {
                if (!keys.next()) {
                    throw new SQLException("未能获取新账号 ID");
                }
                return keys.getInt(1);
            }
        }
    }

    public void updateUsername(Connection c, int accountId, String username) throws SQLException {
        try (PreparedStatement ps = c.prepareStatement(
                "UPDATE accounts SET username = ?, updated_at = CURRENT_TIMESTAMP WHERE id = ?")) {
            ps.setString(1, username);
            ps.setInt(2, accountId);
            ps.executeUpdate();
        }
    }

    public void updatePasswordHash(Connection c, int accountId, String passwordHash) throws SQLException {
        try (PreparedStatement ps = c.prepareStatement(
                "UPDATE accounts SET password_hash = ?, updated_at = CURRENT_TIMESTAMP WHERE id = ?")) {
            ps.setString(1, passwordHash);
            ps.setInt(2, accountId);
            ps.executeUpdate();
        }
    }

    public void setActive(Connection c, int accountId, boolean active) throws SQLException {
        try (PreparedStatement ps = c.prepareStatement(
                "UPDATE accounts SET active = ?, updated_at = CURRENT_TIMESTAMP WHERE id = ?")) {
            ps.setInt(1, active ? 1 : 0);
            ps.setInt(2, accountId);
            ps.executeUpdate();
        }
    }

    public int deleteById(Connection c, int accountId) throws SQLException {
        try (PreparedStatement ps = c.prepareStatement("DELETE FROM accounts WHERE id = ?")) {
            ps.setInt(1, accountId);
            return ps.executeUpdate();
        }
    }

    private Account map(ResultSet rs) throws SQLException {
        int doctorId = rs.getInt("doctor_id");
        Integer doctorIdValue = rs.wasNull() ? null : doctorId;
        return new Account(
                rs.getInt("id"),
                rs.getString("username"),
                rs.getString("password_hash"),
                rs.getString("role"),
                rs.getInt("active") == 1,
                doctorIdValue,
                rs.getString("doctor_name")
        );
    }
}
