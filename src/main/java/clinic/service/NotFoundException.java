package clinic.service;

/** 资源不存在，或当前医生无权访问（统一返回 404，避免泄露他人数据是否存在）。 */
public class NotFoundException extends RuntimeException {
    public NotFoundException(String message) {
        super(message);
    }
}
