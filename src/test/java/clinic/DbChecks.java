package clinic;

import clinic.db.Database;

import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Statement;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/** 数据库结构、种子数据与约束的自检工具，由 scripts/test.sh 编译并运行。 */
public final class DbChecks {
    private static int checks = 0;

    private DbChecks() {
    }

    public static void main(String[] args) throws Exception {
        if (args.length != 1) {
            System.err.println("用法: clinic.DbChecks <sqlite-db-path>");
            System.exit(2);
        }
        Database db = new Database(args[0]);
        try (Connection c = db.getConnection()) {
            check(queryInt(c, "PRAGMA foreign_keys") == 1, "连接已启用 PRAGMA foreign_keys = ON");
            check(queryInt(c, "PRAGMA busy_timeout") == 5000, "连接已设置 busy_timeout = 5000ms");
            check(queryInt(c, "PRAGMA user_version") >= 1, "首次种子初始化标记（PRAGMA user_version）已写入");

            List<String> tables = queryStrings(c,
                    "SELECT name FROM sqlite_master WHERE type='table' AND name NOT LIKE 'sqlite_%' ORDER BY name");
            List<String> expectedTables = Arrays.asList(
                    "accounts", "doctors", "medical_records", "medicines", "patients");
            check(tables.equals(expectedTables), "恰有 5 张业务表: " + tables);

            Map<String, Integer> counts = new LinkedHashMap<>();
            for (String table : expectedTables) {
                int count = queryInt(c, "SELECT COUNT(*) FROM " + table);
                counts.put(table, count);
                check(count >= 10, table + " 至少 10 条数据（实际 " + count + " 条）");
            }

            check(queryInt(c, "SELECT COUNT(*) FROM accounts WHERE role='ADMIN'") == 1,
                    "恰有 1 个管理员账号");
            check(queryInt(c, "SELECT COUNT(*) FROM accounts WHERE role='DOCTOR'") == 10,
                    "恰有 10 个医生登录账号");
            check(count(c, "SELECT COUNT(*) FROM doctors") == 10, "恰有 10 份医生档案");
            check(count(c, "SELECT COUNT(*) FROM accounts a WHERE a.role='DOCTOR'"
                    + " AND NOT EXISTS (SELECT 1 FROM doctors d WHERE d.account_id = a.id)") == 0,
                    "每个医生账号均有对应的医生档案");
            check(count(c, "SELECT COUNT(*) FROM doctors d JOIN accounts a ON a.id = d.account_id"
                    + " WHERE a.role <> 'DOCTOR'") == 0, "每份医生档案均关联医生角色账号");
            check(count(c, "SELECT COUNT(*) FROM doctors d WHERE EXISTS"
                    + " (SELECT 1 FROM medical_records r WHERE r.doctor_id = d.id)") >= 2,
                    "至少 2 个医生各自拥有患者病历，可演示数据隔离");
            check(count(c, "SELECT COUNT(*) FROM medical_records r JOIN patients p ON p.id = r.patient_id"
                    + " WHERE p.doctor_id <> r.doctor_id") == 0, "现有病历的患者归属与医生一致");
            check(count(c, "SELECT COUNT(*) FROM medical_records r"
                    + " LEFT JOIN patients p ON p.id = r.patient_id AND p.doctor_id = r.doctor_id"
                    + " WHERE p.id IS NULL") == 0, "所有病历均可通过归属关系关联到患者");

            List<String[]> fkViolations = new ArrayList<>();
            try (Statement st = c.createStatement(); ResultSet rs = st.executeQuery("PRAGMA foreign_key_check")) {
                while (rs.next()) {
                    fkViolations.add(new String[]{rs.getString(1), rs.getString(2)});
                }
            }
            check(fkViolations.isEmpty(), "PRAGMA foreign_key_check 无违规记录");

            String recordsDdl = queryString(c,
                    "SELECT sql FROM sqlite_master WHERE type='table' AND name='medical_records'");
            check(recordsDdl != null && recordsDdl.contains("FOREIGN KEY (patient_id, doctor_id)")
                            && recordsDdl.contains("REFERENCES patients(id, doctor_id)"),
                    "medical_records 使用复合外键约束患者与医生归属");

            for (String indexName : Arrays.asList("idx_patients_doctor_id", "idx_patients_doctor_active",
                    "idx_records_doctor_visit", "idx_records_patient_id", "idx_medicines_name")) {
                check(queryInt(c, "SELECT COUNT(*) FROM sqlite_master WHERE type='index' AND name='"
                        + indexName + "'") == 1, "索引存在: " + indexName);
            }

            check(count(c, "SELECT COUNT(*) FROM accounts WHERE password_hash NOT LIKE 'pbkdf2_sha256$%'") == 0,
                    "所有密码均保存为 PBKDF2 格式哈希");
            check(count(c, "SELECT COUNT(*) FROM accounts WHERE password_hash IN"
                            + " ('Admin@12345','Doctor@12345')") == 0, "数据库中不含明文演示密码");

            Map<String, Integer> before = new LinkedHashMap<>();
            for (String table : expectedTables) {
                before.put(table, count(c, "SELECT COUNT(*) FROM " + table));
            }

            expectSqlFailure(c,
                    "INSERT INTO medical_records(patient_id, doctor_id, visit_date, chief_complaint, diagnosis)"
                            + " SELECT p.id, (SELECT d.id FROM doctors d WHERE d.id <> p.doctor_id LIMIT 1),"
                            + " '2025-01-01', '跨医生测试', '应被复合外键拒绝'"
                            + " FROM patients p WHERE p.active = 1 LIMIT 1",
                    "FOREIGN KEY", "复合外键拒绝病历患者与医生跨医生错配");
            expectSqlFailure(c,
                    "INSERT INTO accounts(username, password_hash, role, active)"
                            + " VALUES ('ADMIN', 'x', 'ADMIN', 1)",
                    "UNIQUE", "accounts.username 唯一约束不区分大小写");
            expectSqlFailure(c,
                    "INSERT INTO medicines(name, category, specification, unit, stock, price_cents, manufacturer)"
                            + " SELECT name, category, specification, unit, 0, 0, '' FROM medicines LIMIT 1",
                    "UNIQUE", "medicines(name, specification) 唯一约束拒绝重复药品");
            expectSqlFailure(c,
                    "DELETE FROM patients WHERE id = (SELECT patient_id FROM medical_records LIMIT 1)",
                    "FOREIGN KEY", "存在病历时外键 RESTRICT 拒绝删除患者");

            for (String table : expectedTables) {
                check(count(c, "SELECT COUNT(*) FROM " + table) == before.get(table),
                        "约束失败回滚后 " + table + " 数据条数未变化");
            }
        }
        System.out.println("DB_CHECKS_OK checks=" + checks);
    }

    private static void expectSqlFailure(Connection c, String sql, String expectedFragment, String label)
            throws SQLException {
        boolean autoCommit = c.getAutoCommit();
        c.setAutoCommit(false);
        boolean rolledBack = false;
        try (Statement st = c.createStatement()) {
            st.executeUpdate(sql);
            c.rollback();
            rolledBack = true;
            throw new AssertionError(label + " 未按预期失败");
        } catch (SQLException ex) {
            String message = ex.getMessage() == null ? "" : ex.getMessage();
            if (!message.contains(expectedFragment)) {
                throw new AssertionError(label + " 失败原因不符合预期: " + message, ex);
            }
            if (!rolledBack) {
                c.rollback();
            }
            checks++;
            System.out.println("  [DB-PASS] " + label + "（" + expectedFragment + "）");
        } finally {
            c.setAutoCommit(autoCommit);
        }
    }

    private static int count(Connection c, String sql) throws SQLException {
        return queryInt(c, sql);
    }

    private static int queryInt(Connection c, String sql) throws SQLException {
        try (Statement st = c.createStatement(); ResultSet rs = st.executeQuery(sql)) {
            if (!rs.next()) {
                throw new SQLException("查询没有返回结果: " + sql);
            }
            return rs.getInt(1);
        }
    }

    private static String queryString(Connection c, String sql) throws SQLException {
        try (Statement st = c.createStatement(); ResultSet rs = st.executeQuery(sql)) {
            return rs.next() ? rs.getString(1) : null;
        }
    }

    private static List<String> queryStrings(Connection c, String sql) throws SQLException {
        List<String> values = new ArrayList<>();
        try (Statement st = c.createStatement(); ResultSet rs = st.executeQuery(sql)) {
            while (rs.next()) {
                values.add(rs.getString(1));
            }
        }
        return values;
    }

    private static void check(boolean condition, String message) {
        if (!condition) {
            throw new AssertionError("数据库检查失败: " + message);
        }
        checks++;
        System.out.println("  [DB-PASS] " + message);
    }
}
