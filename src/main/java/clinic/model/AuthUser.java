package clinic.model;

/** 当前请求中已通过数据库复核的登录身份。 */
public final class AuthUser {
    public static final String ROLE_ADMIN = "ADMIN";
    public static final String ROLE_DOCTOR = "DOCTOR";

    public final int accountId;
    public final String username;
    public final String role;
    public final Integer doctorId;
    public final String displayName;

    public AuthUser(int accountId, String username, String role, Integer doctorId, String displayName) {
        this.accountId = accountId;
        this.username = username;
        this.role = role;
        this.doctorId = doctorId;
        this.displayName = displayName;
    }

    public boolean isAdmin() {
        return ROLE_ADMIN.equals(role);
    }

    public boolean isDoctor() {
        return ROLE_DOCTOR.equals(role);
    }

    public String homePath() {
        return isAdmin() ? "/admin/doctors" : "/doctor/patients";
    }
}
