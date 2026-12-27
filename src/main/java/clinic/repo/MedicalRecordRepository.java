package clinic.repo;

import clinic.model.MedicalRecord;
import clinic.util.SqlLike;

import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Statement;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;

public final class MedicalRecordRepository {
    private static final String SELECT =
            "SELECT r.id, r.patient_id, r.doctor_id, p.name AS patient_name, r.visit_date,"
                    + " r.chief_complaint, r.diagnosis, r.prescription, r.notes"
                    + " FROM medical_records r"
                    + " JOIN patients p ON p.id = r.patient_id AND p.doctor_id = r.doctor_id ";

    public List<MedicalRecord> listByDoctor(Connection c, int doctorId, String keyword) throws SQLException {
        StringBuilder sql = new StringBuilder(SELECT).append("WHERE r.doctor_id = ? ");
        String q = keyword == null ? "" : keyword.trim();
        if (!q.isEmpty()) {
            sql.append("AND (p.name LIKE ? ESCAPE '!' OR r.diagnosis LIKE ? ESCAPE '!'"
                    + " OR r.chief_complaint LIKE ? ESCAPE '!' OR r.visit_date LIKE ? ESCAPE '!') ");
        }
        sql.append("ORDER BY r.visit_date DESC, r.id DESC");
        try (PreparedStatement ps = c.prepareStatement(sql.toString())) {
            ps.setInt(1, doctorId);
            if (!q.isEmpty()) {
                String pattern = SqlLike.pattern(q);
                for (int i = 2; i <= 5; i++) {
                    ps.setString(i, pattern);
                }
            }
            try (ResultSet rs = ps.executeQuery()) {
                List<MedicalRecord> list = new ArrayList<>();
                while (rs.next()) {
                    list.add(map(rs));
                }
                return list;
            }
        }
    }

    public Optional<MedicalRecord> findByIdAndDoctor(Connection c, int id, int doctorId) throws SQLException {
        try (PreparedStatement ps = c.prepareStatement(SELECT + "WHERE r.id = ? AND r.doctor_id = ?")) {
            ps.setInt(1, id);
            ps.setInt(2, doctorId);
            try (ResultSet rs = ps.executeQuery()) {
                return rs.next() ? Optional.of(map(rs)) : Optional.empty();
            }
        }
    }

    public int countByPatientId(Connection c, int patientId) throws SQLException {
        try (PreparedStatement ps = c.prepareStatement(
                "SELECT COUNT(*) FROM medical_records WHERE patient_id = ?")) {
            ps.setInt(1, patientId);
            try (ResultSet rs = ps.executeQuery()) {
                rs.next();
                return rs.getInt(1);
            }
        }
    }

    public int insert(Connection c, int patientId, int doctorId, String visitDate, String chiefComplaint,
                      String diagnosis, String prescription, String notes) throws SQLException {
        try (PreparedStatement ps = c.prepareStatement(
                "INSERT INTO medical_records(patient_id, doctor_id, visit_date, chief_complaint, diagnosis,"
                        + " prescription, notes) VALUES (?,?,?,?,?,?,?)",
                Statement.RETURN_GENERATED_KEYS)) {
            ps.setInt(1, patientId);
            ps.setInt(2, doctorId);
            ps.setString(3, visitDate);
            ps.setString(4, chiefComplaint);
            ps.setString(5, diagnosis);
            ps.setString(6, prescription);
            ps.setString(7, notes);
            ps.executeUpdate();
            try (ResultSet keys = ps.getGeneratedKeys()) {
                if (!keys.next()) {
                    throw new SQLException("未能获取新病历 ID");
                }
                return keys.getInt(1);
            }
        }
    }

    public int update(Connection c, int id, int doctorId, int patientId, String visitDate, String chiefComplaint,
                      String diagnosis, String prescription, String notes) throws SQLException {
        try (PreparedStatement ps = c.prepareStatement(
                "UPDATE medical_records SET patient_id = ?, visit_date = ?, chief_complaint = ?, diagnosis = ?,"
                        + " prescription = ?, notes = ?, updated_at = CURRENT_TIMESTAMP"
                        + " WHERE id = ? AND doctor_id = ?")) {
            ps.setInt(1, patientId);
            ps.setString(2, visitDate);
            ps.setString(3, chiefComplaint);
            ps.setString(4, diagnosis);
            ps.setString(5, prescription);
            ps.setString(6, notes);
            ps.setInt(7, id);
            ps.setInt(8, doctorId);
            return ps.executeUpdate();
        }
    }

    public int delete(Connection c, int id, int doctorId) throws SQLException {
        try (PreparedStatement ps = c.prepareStatement(
                "DELETE FROM medical_records WHERE id = ? AND doctor_id = ?")) {
            ps.setInt(1, id);
            ps.setInt(2, doctorId);
            return ps.executeUpdate();
        }
    }

    private MedicalRecord map(ResultSet rs) throws SQLException {
        return new MedicalRecord(
                rs.getInt("id"),
                rs.getInt("patient_id"),
                rs.getInt("doctor_id"),
                rs.getString("patient_name"),
                rs.getString("visit_date"),
                rs.getString("chief_complaint"),
                rs.getString("diagnosis"),
                rs.getString("prescription"),
                rs.getString("notes")
        );
    }
}
