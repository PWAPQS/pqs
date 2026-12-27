package clinic.db;

/** 持久层异常统一包装，避免各层声明大量受检 SQLException。 */
public class DataAccessException extends RuntimeException {
    public DataAccessException(String message, Throwable cause) {
        super(message, cause);
    }
}
