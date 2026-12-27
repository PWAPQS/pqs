package clinic.db;

import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.SQLException;
import java.sql.Statement;

/**
 * SQLite 连接工厂。每次连接都启用外键与忙等待；写操作通过 inTransaction 保证原子性。
 */
public final class Database {
    @FunctionalInterface
    public interface TxWork<T> {
        T run(Connection connection) throws SQLException;
    }

    private final Path dbPath;
    private final String jdbcUrl;

    public Database(String dbPathText) {
        if (dbPathText == null || dbPathText.trim().isEmpty()) {
            throw new IllegalArgumentException("数据库路径不能为空");
        }
        this.dbPath = Paths.get(dbPathText).toAbsolutePath().normalize();
        this.jdbcUrl = "jdbc:sqlite:" + this.dbPath;
    }

    public Path path() {
        return dbPath;
    }

    public void initialize() {
        try {
            Class.forName("org.sqlite.JDBC");
        } catch (ClassNotFoundException ex) {
            throw new IllegalStateException("未找到 SQLite JDBC 驱动，请通过 run.sh 启动以自动下载依赖", ex);
        }
        try {
            Path parent = dbPath.getParent();
            if (parent != null) {
                Files.createDirectories(parent);
            }
            if (Files.isDirectory(dbPath)) {
                throw new IllegalStateException("数据库路径是目录而不是文件：" + dbPath);
            }
        } catch (java.io.IOException ex) {
            throw new IllegalStateException("无法创建数据库目录：" + dbPath, ex);
        }
        try (Connection connection = getConnection()) {
            try (Statement st = connection.createStatement()) {
                st.execute("PRAGMA journal_mode = WAL");
                st.execute("PRAGMA synchronous = NORMAL");
            }
            SchemaInitializer.initialize(connection);
        } catch (SQLException ex) {
            throw new DataAccessException("数据库初始化失败：" + dbPath, ex);
        }
    }

    public Connection getConnection() throws SQLException {
        Connection connection = DriverManager.getConnection(jdbcUrl);
        try (Statement st = connection.createStatement()) {
            st.execute("PRAGMA foreign_keys = ON");
            st.execute("PRAGMA busy_timeout = 5000");
        } catch (SQLException ex) {
            try {
                connection.close();
            } catch (SQLException ignored) {
                ex.addSuppressed(ignored);
            }
            throw ex;
        }
        return connection;
    }

    public <T> T inTransaction(TxWork<T> work) {
        try (Connection connection = getConnection()) {
            connection.setAutoCommit(false);
            try {
                T result = work.run(connection);
                connection.commit();
                return result;
            } catch (SQLException | RuntimeException ex) {
                try {
                    connection.rollback();
                } catch (SQLException rollbackError) {
                    ex.addSuppressed(rollbackError);
                }
                throw ex;
            }
        } catch (SQLException ex) {
            throw new DataAccessException("数据库操作失败，请稍后重试", ex);
        }
    }
}
