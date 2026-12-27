package clinic.service;

/** 登录失败（账号或密码错误、账号停用等）。 */
public class AuthException extends RuntimeException {
    public AuthException(String message) {
        super(message);
    }
}
