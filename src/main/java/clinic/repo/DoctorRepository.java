package clinic.repo;

import clinic.model.Doctor;
import clinic.util.SqlLike;

import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Statement;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;

public final class DoctorRepository {
    private static final String SELECT =
            "SELECT d.id, d.account_id, a.username, a.active, d.name, d.gender, d.title, d.phone, d.specialty,"
                    + " (SELECT COUNT(*) FROM patients p WHERE p.doctor_id = d.id) AS patient_count"
                    + " FROM doctors d JOIN accounts a ON a.id = d.account_id ";

    public List<Doctor> list(Connection c, String keyword) throws SQLException {
        StringBuilder sql = new StringBuilder(SELECT);
        String q = keyword == null ? "" : keyword.trim();
        if (!q.isEmpty()) {
            sql.append("WHERE d.name LIKE ? ESCAPE '!' OR a.username LIKE ? ESCAPE '!'"
                    + " OR d.specialty LIKE ? ESCAPE '!' OR d.phone LIKE ? ESCAPE '!'");
        }
        sql.append(" ORDER BY d.id");
        try (PreparedStatement ps = c.prepareStatement(sql.toString())) {
            if (!q.isEmpty()) {
                String pattern = SqlLike.pattern(q);
                for (int i = 1; i <= 4; i++) {
                    ps.setString(i, pattern);
                }
            }
            try (ResultSet rs = ps.executeQuery()) {
                List<Doctor> list = new ArrayList<>();
                while (rs.next()) {
                    list.add(map(rs));
                }
                return list;
            }
        }
    }

    public Optional<Doctor> findById(Connection c, int id) throws SQLException {
        try (PreparedStatement ps = c.prepareStatement(SELECT + "WHERE d.id = ?")) {
            ps.setInt(1, id);
            try (ResultSet rs = ps.executeQuery()) {
                return rs.next() ? Optional.of(map(rs)) : Optional.empty();
            }
        }
    }

    public int insert(Connection c, int accountId, String name, String gender, String title,
                      String phone, String specialty) throws SQLException {
        try (PreparedStatement ps = c.prepareStatement(
                "INSERT INTO doctors(account_id, name, gender, title, phone, specialty) VALUES (?,?,?,?,?,?)",
                Statement.RETURN_GENERATED_KEYS)) {
            ps.setInt(1, accountId);
            ps.setString(2, name);
            ps.setString(3, gender);
            ps.setString(4, title);
            ps.setString(5, phone);
            ps.setString(6, specialty);
            ps.executeUpdate();
            try (ResultSet keys = ps.getGeneratedKeys()) {
                if (!keys.next()) {
                    throw new SQLException("未能获取新医生 ID");
                }
                return keys.getInt(1);
            }
        }
    }

    public int update(Connection c, int id, String name, String gender, String title,
                      String phone, String specialty) throws SQLException {
        try (PreparedStatement ps = c.prepareStatement(
                "UPDATE doctors SET name = ?, gender = ?, title = ?, phone = ?, specialty = ?,"
                        + " updated_at = CURRENT_TIMESTAMP WHERE id = ?")) {
            ps.setString(1, name);
            ps.setString(2, gender);
            ps.setString(3, title);
            ps.setString(4, phone);
            ps.setString(5, specialty);
            ps.setInt(6, id);
            return ps.executeUpdate();
        }
    }

    public int delete(Connection c, int id) throws SQLException {
        try (PreparedStatement ps = c.prepareStatement("DELETE FROM doctors WHERE id = ?")) {
            ps.setInt(1, id);
            return ps.executeUpdate();
        }
    }

    private Doctor map(ResultSet rs) throws SQLException {
        return new Doctor(
                rs.getInt("id"),
                rs.getInt("account_id"),
                rs.getString("username"),
                rs.getInt("active") == 1,
                rs.getString("name"),
                rs.getString("gender"),
                rs.getString("title"),
                rs.getString("phone"),
                rs.getString("specialty"),
                rs.getInt("patient_count")
        );
    }
}
