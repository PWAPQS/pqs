package clinic.repo;

import clinic.model.Medicine;
import clinic.util.SqlLike;

import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Statement;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;

public final class MedicineRepository {
    private static final String SELECT =
            "SELECT id, name, category, specification, unit, stock, price_cents, manufacturer FROM medicines ";

    public List<Medicine> list(Connection c, String keyword) throws SQLException {
        StringBuilder sql = new StringBuilder(SELECT);
        String q = keyword == null ? "" : keyword.trim();
        if (!q.isEmpty()) {
            sql.append("WHERE name LIKE ? ESCAPE '!' OR category LIKE ? ESCAPE '!'"
                    + " OR specification LIKE ? ESCAPE '!' OR manufacturer LIKE ? ESCAPE '!'");
        }
        sql.append(" ORDER BY id");
        try (PreparedStatement ps = c.prepareStatement(sql.toString())) {
            if (!q.isEmpty()) {
                String pattern = SqlLike.pattern(q);
                for (int i = 1; i <= 4; i++) {
                    ps.setString(i, pattern);
                }
            }
            try (ResultSet rs = ps.executeQuery()) {
                List<Medicine> list = new ArrayList<>();
                while (rs.next()) {
                    list.add(map(rs));
                }
                return list;
            }
        }
    }

    public Optional<Medicine> findById(Connection c, int id) throws SQLException {
        try (PreparedStatement ps = c.prepareStatement(SELECT + "WHERE id = ?")) {
            ps.setInt(1, id);
            try (ResultSet rs = ps.executeQuery()) {
                return rs.next() ? Optional.of(map(rs)) : Optional.empty();
            }
        }
    }

    public boolean duplicateExists(Connection c, String name, String specification, Integer excludeId)
            throws SQLException {
        String sql = "SELECT 1 FROM medicines WHERE name = ? AND specification = ?"
                + (excludeId == null ? "" : " AND id <> ?") + " LIMIT 1";
        try (PreparedStatement ps = c.prepareStatement(sql)) {
            ps.setString(1, name);
            ps.setString(2, specification);
            if (excludeId != null) {
                ps.setInt(3, excludeId);
            }
            try (ResultSet rs = ps.executeQuery()) {
                return rs.next();
            }
        }
    }

    public int insert(Connection c, String name, String category, String specification, String unit,
                      int stock, int priceCents, String manufacturer) throws SQLException {
        try (PreparedStatement ps = c.prepareStatement(
                "INSERT INTO medicines(name, category, specification, unit, stock, price_cents, manufacturer)"
                        + " VALUES (?,?,?,?,?,?,?)", Statement.RETURN_GENERATED_KEYS)) {
            ps.setString(1, name);
            ps.setString(2, category);
            ps.setString(3, specification);
            ps.setString(4, unit);
            ps.setInt(5, stock);
            ps.setInt(6, priceCents);
            ps.setString(7, manufacturer);
            ps.executeUpdate();
            try (ResultSet keys = ps.getGeneratedKeys()) {
                if (!keys.next()) {
                    throw new SQLException("未能获取新药品 ID");
                }
                return keys.getInt(1);
            }
        }
    }

    public int update(Connection c, int id, String name, String category, String specification, String unit,
                      int stock, int priceCents, String manufacturer) throws SQLException {
        try (PreparedStatement ps = c.prepareStatement(
                "UPDATE medicines SET name = ?, category = ?, specification = ?, unit = ?, stock = ?,"
                        + " price_cents = ?, manufacturer = ?, updated_at = CURRENT_TIMESTAMP WHERE id = ?")) {
            ps.setString(1, name);
            ps.setString(2, category);
            ps.setString(3, specification);
            ps.setString(4, unit);
            ps.setInt(5, stock);
            ps.setInt(6, priceCents);
            ps.setString(7, manufacturer);
            ps.setInt(8, id);
            return ps.executeUpdate();
        }
    }

    public int delete(Connection c, int id) throws SQLException {
        try (PreparedStatement ps = c.prepareStatement("DELETE FROM medicines WHERE id = ?")) {
            ps.setInt(1, id);
            return ps.executeUpdate();
        }
    }

    private Medicine map(ResultSet rs) throws SQLException {
        return new Medicine(
                rs.getInt("id"),
                rs.getString("name"),
                rs.getString("category"),
                rs.getString("specification"),
                rs.getString("unit"),
                rs.getInt("stock"),
                rs.getInt("price_cents"),
                rs.getString("manufacturer")
        );
    }
}
