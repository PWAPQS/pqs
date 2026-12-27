package clinic.service;

/** 可向用户直接展示的业务规则错误（如删除有病历的客户）。 */
public class BusinessException extends RuntimeException {
    public BusinessException(String message) {
        super(message);
    }
}
