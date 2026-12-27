package clinic.util;

public final class SqlErrors {
    private SqlErrors() {
    }

    public static boolean contains(Throwable error, String text) {
        Throwable current = error;
        int depth = 0;
        while (current != null && depth < 12) {
            String message = current.getMessage();
            if (message != null && message.contains(text)) {
                return true;
            }
            current = current.getCause();
            depth++;
        }
        return false;
    }
}
