package clinic.model;

/** 账号及其关联的医生档案摘要（用于登录认证与会话刷新）。 */
public final class Account {
    public final int id;
    public final String username;
    public final String passwordHash;
    public final String role;
    public final boolean active;
    public final Integer doctorId;
    public final String doctorName;

    public Account(int id, String username, String passwordHash, String role,
                   boolean active, Integer doctorId, String doctorName) {
        this.id = id;
        this.username = username;
        this.passwordHash = passwordHash;
        this.role = role;
        this.active = active;
        this.doctorId = doctorId;
        this.doctorName = doctorName;
    }
}
