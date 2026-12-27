package clinic.web;

/** 带 HTTP 状态码的请求级错误。 */
final class HttpException extends RuntimeException {
    final int status;

    HttpException(int status, String message) {
        super(message);
        this.status = status;
    }
}
