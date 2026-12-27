package clinic.db;

import clinic.security.PasswordHasher;

import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Statement;

/**
 * 建表与首次种子数据初始化。整个过程在一个事务中完成；
 * PRAGMA user_version >= 1 时不再写入种子，避免覆盖或恢复用户已修改/删除的数据。
 */
final class SchemaInitializer {
    static final String ADMIN_USERNAME = "admin";
    static final String ADMIN_PASSWORD = "Admin@12345";
    static final String DOCTOR_PASSWORD = "Doctor@12345";

    private static final String[] DDL = {
            "CREATE TABLE IF NOT EXISTS accounts ("
                    + " id INTEGER PRIMARY KEY AUTOINCREMENT,"
                    + " username TEXT NOT NULL COLLATE NOCASE UNIQUE,"
                    + " password_hash TEXT NOT NULL,"
                    + " role TEXT NOT NULL CHECK (role IN ('ADMIN','DOCTOR')),"
                    + " active INTEGER NOT NULL DEFAULT 1 CHECK (active IN (0,1)),"
                    + " created_at TEXT NOT NULL DEFAULT CURRENT_TIMESTAMP,"
                    + " updated_at TEXT NOT NULL DEFAULT CURRENT_TIMESTAMP"
                    + ")",
            "CREATE TABLE IF NOT EXISTS doctors ("
                    + " id INTEGER PRIMARY KEY AUTOINCREMENT,"
                    + " account_id INTEGER NOT NULL UNIQUE REFERENCES accounts(id) ON DELETE CASCADE,"
                    + " name TEXT NOT NULL,"
                    + " gender TEXT NOT NULL CHECK (gender IN ('男','女','其他')),"
                    + " title TEXT NOT NULL,"
                    + " phone TEXT NOT NULL,"
                    + " specialty TEXT NOT NULL,"
                    + " created_at TEXT NOT NULL DEFAULT CURRENT_TIMESTAMP,"
                    + " updated_at TEXT NOT NULL DEFAULT CURRENT_TIMESTAMP"
                    + ")",
            "CREATE TABLE IF NOT EXISTS medicines ("
                    + " id INTEGER PRIMARY KEY AUTOINCREMENT,"
                    + " name TEXT NOT NULL,"
                    + " category TEXT NOT NULL,"
                    + " specification TEXT NOT NULL,"
                    + " unit TEXT NOT NULL,"
                    + " stock INTEGER NOT NULL CHECK (stock BETWEEN 0 AND 999999),"
                    + " price_cents INTEGER NOT NULL CHECK (price_cents BETWEEN 0 AND 9999999),"
                    + " manufacturer TEXT NOT NULL DEFAULT '',"
                    + " created_at TEXT NOT NULL DEFAULT CURRENT_TIMESTAMP,"
                    + " updated_at TEXT NOT NULL DEFAULT CURRENT_TIMESTAMP,"
                    + " UNIQUE (name, specification)"
                    + ")",
            "CREATE TABLE IF NOT EXISTS patients ("
                    + " id INTEGER PRIMARY KEY AUTOINCREMENT,"
                    + " doctor_id INTEGER NOT NULL REFERENCES doctors(id) ON DELETE RESTRICT,"
                    + " name TEXT NOT NULL,"
                    + " gender TEXT NOT NULL CHECK (gender IN ('男','女','其他')),"
                    + " birth_date TEXT NOT NULL,"
                    + " phone TEXT NOT NULL,"
                    + " address TEXT NOT NULL DEFAULT '',"
                    + " active INTEGER NOT NULL DEFAULT 1 CHECK (active IN (0,1)),"
                    + " created_at TEXT NOT NULL DEFAULT CURRENT_TIMESTAMP,"
                    + " updated_at TEXT NOT NULL DEFAULT CURRENT_TIMESTAMP,"
                    + " UNIQUE (id, doctor_id)"
                    + ")",
            "CREATE TABLE IF NOT EXISTS medical_records ("
                    + " id INTEGER PRIMARY KEY AUTOINCREMENT,"
                    + " patient_id INTEGER NOT NULL,"
                    + " doctor_id INTEGER NOT NULL,"
                    + " visit_date TEXT NOT NULL,"
                    + " chief_complaint TEXT NOT NULL,"
                    + " diagnosis TEXT NOT NULL,"
                    + " prescription TEXT NOT NULL DEFAULT '',"
                    + " notes TEXT NOT NULL DEFAULT '',"
                    + " created_at TEXT NOT NULL DEFAULT CURRENT_TIMESTAMP,"
                    + " updated_at TEXT NOT NULL DEFAULT CURRENT_TIMESTAMP,"
                    + " FOREIGN KEY (patient_id, doctor_id)"
                    + "   REFERENCES patients(id, doctor_id) ON DELETE RESTRICT"
                    + ")",
            "CREATE INDEX IF NOT EXISTS idx_patients_doctor_id ON patients(doctor_id)",
            "CREATE INDEX IF NOT EXISTS idx_patients_doctor_active ON patients(doctor_id, active)",
            "CREATE INDEX IF NOT EXISTS idx_records_doctor_visit ON medical_records(doctor_id, visit_date)",
            "CREATE INDEX IF NOT EXISTS idx_records_patient_id ON medical_records(patient_id)",
            "CREATE INDEX IF NOT EXISTS idx_medicines_name ON medicines(name)"
    };

    private static final String[][] DOCTORS = {
            {"doctor1", "张伟", "男", "主任医师", "13800000001", "全科"},
            {"doctor2", "李娜", "女", "副主任医师", "13800000002", "内科"},
            {"doctor3", "王强", "男", "主治医师", "13800000003", "儿科"},
            {"doctor4", "刘洋", "女", "主治医师", "13800000004", "皮肤科"},
            {"doctor5", "陈静", "女", "副主任医师", "13800000005", "妇科"},
            {"doctor6", "赵磊", "男", "主治医师", "13800000006", "骨科"},
            {"doctor7", "孙丽", "女", "主治医师", "13800000007", "中医科"},
            {"doctor8", "周明", "男", "住院医师", "13800000008", "眼科"},
            {"doctor9", "吴敏", "女", "主治医师", "13800000009", "口腔科"},
            {"doctor10", "郑浩", "男", "住院医师", "13800000010", "心理科"}
    };

    private static final String[][] MEDICINES = {
            {"阿莫西林胶囊", "抗生素", "0.25g*24粒", "盒", "120", "18.50", "安宁制药"},
            {"布洛芬缓释胶囊", "解热镇痛", "0.3g*20粒", "盒", "86", "22.00", "康禾药业"},
            {"维生素C片", "维生素类", "0.1g*100片", "瓶", "200", "8.80", "青禾生物"},
            {"盐酸氨溴索口服溶液", "呼吸系统", "100ml:0.6g", "瓶", "54", "26.00", "安宁制药"},
            {"蒙脱石散", "消化系统", "3g*10袋", "盒", "75", "19.90", "康禾药业"},
            {"氯雷他定片", "抗过敏", "10mg*12片", "盒", "96", "15.60", "青禾生物"},
            {"二甲双胍片", "降糖药", "0.5g*60片", "瓶", "60", "32.00", "安宁制药"},
            {"硝苯地平控释片", "降压药", "30mg*14片", "盒", "42", "28.50", "康禾药业"},
            {"奥美拉唑肠溶胶囊", "消化系统", "20mg*14粒", "盒", "110", "24.80", "青禾生物"},
            {"对乙酰氨基酚片", "解热镇痛", "0.5g*20片", "盒", "150", "9.90", "安宁制药"},
            {"生理性海水鼻腔喷雾", "耳鼻喉", "50ml", "瓶", "35", "39.00", "康禾药业"},
            {"医用退热贴", "医疗器械", "4贴装", "盒", "88", "12.00", "青禾生物"}
    };

    // 每行：医生下标(0-9)、姓名、性别、出生日期、手机、地址、是否有效
    private static final String[][] PATIENTS = {
            {"0", "王芳", "女", "1988-04-12", "13900000001", "安宁市朝阳路18号", "1"},
            {"0", "李小明", "男", "2015-09-23", "13900000002", "安宁市和平街6号", "1"},
            {"1", "赵敏", "女", "1976-11-05", "13900000003", "安宁市人民路88号", "1"},
            {"1", "孙浩", "男", "1992-02-17", "13900000004", "安宁市滨河小区3栋", "1"},
            {"2", "周欣", "女", "2018-06-30", "13900000005", "安宁市育才路12号", "1"},
            {"3", "吴磊", "男", "1995-08-08", "13900000006", "安宁市花园路9号", "1"},
            {"4", "郑雅", "女", "1989-12-21", "13900000007", "安宁市翠湖路21号", "1"},
            {"5", "冯涛", "男", "1982-03-14", "13900000008", "安宁市体育路5号", "1"},
            {"6", "何静", "女", "1971-07-19", "13900000009", "安宁市老街32号", "1"},
            {"7", "高远", "男", "2001-01-25", "13900000010", "安宁市学府路77号", "1"},
            {"8", "蒋丽", "女", "1993-10-11", "13900000011", "安宁市康乐路15号", "1"},
            {"9", "沈默", "男", "1990-05-02", "13900000012", "安宁市静安巷8号", "1"},
            {"9", "测试停用客户", "女", "1999-03-03", "13900000013", "安宁市测试路1号", "0"}
    };

    // 每行：患者下标(0-12)、就诊日期、主诉、诊断、处方、医嘱；医生由患者归属一致确定
    private static final String[][] RECORDS = {
            {"0", "2025-11-03", "反复咳嗽伴咽痛3天", "急性上呼吸道感染",
                    "阿莫西林胶囊 0.25g 口服 每日3次，共5天；对乙酰氨基酚片 按需服用",
                    "多饮水，注意休息，症状加重及时复诊。"},
            {"1", "2025-11-18", "发热伴流涕2天", "普通感冒",
                    "布洛芬缓释胶囊 按体重服用；生理性海水鼻腔喷雾 每日2次",
                    "监测体温，清淡饮食。"},
            {"2", "2025-10-12", "头晕、乏力1周", "原发性高血压（1级）",
                    "硝苯地平控释片 30mg 口服 每日1次",
                    "低盐饮食，每日监测血压，两周后复诊。"},
            {"3", "2025-12-01", "上腹隐痛伴反酸2周", "慢性胃炎",
                    "奥美拉唑肠溶胶囊 20mg 口服 每日1次，早餐前",
                    "规律饮食，避免辛辣刺激食物。"},
            {"4", "2025-11-22", "咳嗽5天，夜间加重", "急性支气管炎",
                    "盐酸氨溴索口服溶液 5ml 口服 每日2次",
                    "注意保暖，避免剧烈活动。"},
            {"5", "2025-09-15", "面部红斑伴瘙痒3天", "接触性皮炎",
                    "氯雷他定片 10mg 口服 每日1次",
                    "停用可疑护肤品，保持皮肤清洁。"},
            {"6", "2025-08-20", "下腹隐痛伴分泌物增多4天", "盆腔炎性疾病（轻症）",
                    "阿莫西林胶囊 0.25g 口服 每日3次，共7天",
                    "注意休息，一周后复诊。"},
            {"7", "2025-07-08", "右膝关节扭伤后疼痛2天", "右膝软组织挫伤",
                    "布洛芬缓释胶囊 0.3g 口服 每日2次",
                    "制动休息，抬高患肢，必要时复查。"},
            {"8", "2025-06-16", "失眠伴心烦1月", "不寐（心脾两虚证）",
                    "归脾丸 按说明书服用（虚构演示处方）",
                    "规律作息，睡前避免饮浓茶咖啡。"},
            {"9", "2025-05-21", "双眼干涩、视物疲劳1周", "干眼症",
                    "玻璃酸钠滴眼液 双眼各1滴 每日3次（虚构演示处方）",
                    "减少屏幕使用时间，注意用眼卫生。"}
    };

    private SchemaInitializer() {
    }

    static void initialize(Connection connection) throws SQLException {
        boolean oldAutoCommit = connection.getAutoCommit();
        connection.setAutoCommit(false);
        try {
            try (Statement st = connection.createStatement()) {
                for (String sql : DDL) {
                    st.execute(sql);
                }
            }
            if (!isSeeded(connection)) {
                seed(connection);
                // SQLite 数据库头部的 user_version 作为“已完成首次种子初始化”标记，
                // 与建表、种子数据处于同一事务；不额外占用业务表数量。
                try (Statement st = connection.createStatement()) {
                    st.execute("PRAGMA user_version = 1");
                }
            }
            connection.commit();
        } catch (SQLException | RuntimeException ex) {
            try {
                connection.rollback();
            } catch (SQLException rollbackError) {
                ex.addSuppressed(rollbackError);
            }
            throw ex;
        } finally {
            connection.setAutoCommit(oldAutoCommit);
        }
    }

    private static boolean isSeeded(Connection connection) throws SQLException {
        try (Statement st = connection.createStatement();
             ResultSet rs = st.executeQuery("PRAGMA user_version")) {
            return rs.next() && rs.getInt(1) >= 1;
        }
    }

    private static void seed(Connection connection) throws SQLException {
        String adminHash = PasswordHasher.hash(ADMIN_PASSWORD);
        insertAccount(connection, ADMIN_USERNAME, adminHash, "ADMIN", true);

        int[] doctorIds = new int[DOCTORS.length];
        for (int i = 0; i < DOCTORS.length; i++) {
            String[] d = DOCTORS[i];
            int accountId = insertAccount(connection, d[0], PasswordHasher.hash(DOCTOR_PASSWORD), "DOCTOR", true);
            try (PreparedStatement ps = connection.prepareStatement(
                    "INSERT INTO doctors(account_id, name, gender, title, phone, specialty) VALUES (?,?,?,?,?,?)",
                    Statement.RETURN_GENERATED_KEYS)) {
                ps.setInt(1, accountId);
                ps.setString(2, d[1]);
                ps.setString(3, d[2]);
                ps.setString(4, d[3]);
                ps.setString(5, d[4]);
                ps.setString(6, d[5]);
                ps.executeUpdate();
                try (ResultSet keys = ps.getGeneratedKeys()) {
                    if (!keys.next()) {
                        throw new SQLException("生成医生 ID 失败");
                    }
                    doctorIds[i] = keys.getInt(1);
                }
            }
        }

        for (String[] m : MEDICINES) {
            try (PreparedStatement ps = connection.prepareStatement(
                    "INSERT INTO medicines(name, category, specification, unit, stock, price_cents, manufacturer)"
                            + " VALUES (?,?,?,?,?,?,?)")) {
                ps.setString(1, m[0]);
                ps.setString(2, m[1]);
                ps.setString(3, m[2]);
                ps.setString(4, m[3]);
                ps.setInt(5, Integer.parseInt(m[4]));
                ps.setInt(6, new java.math.BigDecimal(m[5]).movePointRight(2).intValueExact());
                ps.setString(7, m[6]);
                ps.executeUpdate();
            }
        }

        int[] patientIds = new int[PATIENTS.length];
        int[] patientDoctors = new int[PATIENTS.length];
        for (int i = 0; i < PATIENTS.length; i++) {
            String[] p = PATIENTS[i];
            int doctorIndex = Integer.parseInt(p[0]);
            int doctorId = doctorIds[doctorIndex];
            try (PreparedStatement ps = connection.prepareStatement(
                    "INSERT INTO patients(doctor_id, name, gender, birth_date, phone, address, active)"
                            + " VALUES (?,?,?,?,?,?,?)",
                    Statement.RETURN_GENERATED_KEYS)) {
                ps.setInt(1, doctorId);
                ps.setString(2, p[1]);
                ps.setString(3, p[2]);
                ps.setString(4, p[3]);
                ps.setString(5, p[4]);
                ps.setString(6, p[5]);
                ps.setInt(7, Integer.parseInt(p[6]));
                ps.executeUpdate();
                try (ResultSet keys = ps.getGeneratedKeys()) {
                    if (!keys.next()) {
                        throw new SQLException("生成患者 ID 失败");
                    }
                    patientIds[i] = keys.getInt(1);
                }
                patientDoctors[i] = doctorId;
            }
        }

        for (String[] r : RECORDS) {
            int patientIndex = Integer.parseInt(r[0]);
            int patientId = patientIds[patientIndex];
            int doctorId = patientDoctors[patientIndex];
            try (PreparedStatement ps = connection.prepareStatement(
                    "INSERT INTO medical_records(patient_id, doctor_id, visit_date, chief_complaint,"
                            + " diagnosis, prescription, notes) VALUES (?,?,?,?,?,?,?)")) {
                ps.setInt(1, patientId);
                ps.setInt(2, doctorId);
                ps.setString(3, r[1]);
                ps.setString(4, r[2]);
                ps.setString(5, r[3]);
                ps.setString(6, r[4]);
                ps.setString(7, r[5]);
                ps.executeUpdate();
            }
        }
    }

    private static int insertAccount(Connection connection, String username, String passwordHash,
                                     String role, boolean active) throws SQLException {
        try (PreparedStatement ps = connection.prepareStatement(
                "INSERT INTO accounts(username, password_hash, role, active) VALUES (?,?,?,?)",
                Statement.RETURN_GENERATED_KEYS)) {
            ps.setString(1, username);
            ps.setString(2, passwordHash);
            ps.setString(3, role);
            ps.setInt(4, active ? 1 : 0);
            ps.executeUpdate();
            try (ResultSet keys = ps.getGeneratedKeys()) {
                if (!keys.next()) {
                    throw new SQLException("生成账号 ID 失败");
                }
                return keys.getInt(1);
            }
        }
    }
}
