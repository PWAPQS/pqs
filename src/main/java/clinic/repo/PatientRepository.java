package clinic.repo;

import clinic.model.Patient;
import clinic.util.SqlLike;

import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Statement;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;

public final class PatientRepository {
    private static final String SELECT =
            "SELECT p.id, p.doctor_id, p.name, p.gender, p.birth_date, p.phone, p.address, p.active,"
                    + " (SELECT COUNT(*) FROM medical_records r WHERE r.patient_id = p.id) AS record_count"
                    + " FROM patients p ";

    public List<Patient> listByDoctor(Connection c, int doctorId, String keyword) throws SQLException {
        StringBuilder sql = new StringBuilder(SELECT).append("WHERE p.doctor_id = ? ");
        String q = keyword == null ? "" : keyword.trim();
        if (!q.isEmpty()) {
            sql.append("AND (p.name LIKE ? ESCAPE '!' OR p.phone LIKE ? ESCAPE '!'"
                    + " OR p.address LIKE ? ESCAPE '!') ");
        }
        sql.append("ORDER BY p.id DESC");
        try (PreparedStatement ps = c.prepareStatement(sql.toString())) {
            ps.setInt(1, doctorId);
            if (!q.isEmpty()) {
                String pattern = SqlLike.pattern(q);
                ps.setString(2, pattern);
                ps.setString(3, pattern);
                ps.setString(4, pattern);
            }
            try (ResultSet rs = ps.executeQuery()) {
                List<Patient> list = new ArrayList<>();
                while (rs.next()) {
                    list.add(map(rs));
                }
                return list;
            }
        }
    }

    public List<Patient> listActiveByDoctor(Connection c, int doctorId) throws SQLException {
        try (PreparedStatement ps = c.prepareStatement(
                "SELECT p.id, p.doctor_id, p.name, p.gender, p.birth_date, p.phone, p.address, p.active,"
                        + " (SELECT COUNT(*) FROM medical_records r WHERE r.patient_id = p.id) AS record_count"
                        + " FROM patients p WHERE p.doctor_id = ? AND p.active = 1 ORDER BY p.id")) {
            ps.setInt(1, doctorId);
            try (ResultSet rs = ps.executeQuery()) {
                List<Patient> list = new ArrayList<>();
                while (rs.next()) {
                    list.add(map(rs));
                }
                return list;
            }
        }
    }

    public Optional<Patient> findByIdAndDoctor(Connection c, int id, int doctorId) throws SQLException {
        try (PreparedStatement ps = c.prepareStatement(SELECT + "WHERE p.id = ? AND p.doctor_id = ?")) {
            ps.setInt(1, id);
            ps.setInt(2, doctorId);
            try (ResultSet rs = ps.executeQuery()) {
                return rs.next() ? Optional.of(map(rs)) : Optional.empty();
            }
        }
    }

    public int countByDoctor(Connection c, int doctorId) throws SQLException {
        try (PreparedStatement ps = c.prepareStatement("SELECT COUNT(*) FROM patients WHERE doctor_id = ?")) {
            ps.setInt(1, doctorId);
            try (ResultSet rs = ps.executeQuery()) {
                rs.next();
                return rs.getInt(1);
            }
        }
    }

    public int insert(Connection c, int doctorId, String name, String gender, String birthDate,
                      String phone, String address, boolean active) throws SQLException {
        try (PreparedStatement ps = c.prepareStatement(
                "INSERT INTO patients(doctor_id, name, gender, birth_date, phone, address, active)"
                        + " VALUES (?,?,?,?,?,?,?)", Statement.RETURN_GENERATED_KEYS)) {
            ps.setInt(1, doctorId);
            ps.setString(2, name);
            ps.setString(3, gender);
            ps.setString(4, birthDate);
            ps.setString(5, phone);
            ps.setString(6, address);
            ps.setInt(7, active ? 1 : 0);
            ps.executeUpdate();
            try (ResultSet keys = ps.getGeneratedKeys()) {
                if (!keys.next()) {
                    throw new SQLException("未能获取新客户 ID");
                }
                return keys.getInt(1);
            }
        }
    }

    public int update(Connection c, int id, int doctorId, String name, String gender, String birthDate,
                      String phone, String address, boolean active) throws SQLException {
        try (PreparedStatement ps = c.prepareStatement(
                "UPDATE patients SET name = ?, gender = ?, birth_date = ?, phone = ?, address = ?, active = ?,"
                        + " updated_at = CURRENT_TIMESTAMP WHERE id = ? AND doctor_id = ?")) {
            ps.setString(1, name);
            ps.setString(2, gender);
            ps.setString(3, birthDate);
            ps.setString(4, phone);
            ps.setString(5, address);
            ps.setInt(6, active ? 1 : 0);
            ps.setInt(7, id);
            ps.setInt(8, doctorId);
            return ps.executeUpdate();
        }
    }

    public int delete(Connection c, int id, int doctorId) throws SQLException {
        try (PreparedStatement ps = c.prepareStatement("DELETE FROM patients WHERE id = ? AND doctor_id = ?")) {
            ps.setInt(1, id);
            ps.setInt(2, doctorId);
            return ps.executeUpdate();
        }
    }

    private Patient map(ResultSet rs) throws SQLException {
        return new Patient(
                rs.getInt("id"),
                rs.getInt("doctor_id"),
                rs.getString("name"),
                rs.getString("gender"),
                rs.getString("birth_date"),
                rs.getString("phone"),
                rs.getString("address"),
                rs.getInt("active") == 1,
                rs.getInt("record_count")
        );
    }
}
