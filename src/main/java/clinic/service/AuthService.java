package clinic.service;

import clinic.db.Database;
import clinic.model.Account;
import clinic.model.AuthUser;
import clinic.repo.AccountRepository;
import clinic.security.PasswordHasher;

import java.util.Locale;
import java.util.Optional;

public final class AuthService {
    private final Database db;
    private final AccountRepository accounts;

    public AuthService(Database db, AccountRepository accounts) {
        this.db = db;
        this.accounts = accounts;
    }

    public AuthUser login(String usernameRaw, String passwordRaw) {
        String username = usernameRaw == null ? "" : usernameRaw.trim().toLowerCase(Locale.ROOT);
        String password = passwordRaw == null ? "" : passwordRaw;
        if (username.isEmpty() || password.isEmpty()) {
            throw new AuthException("请输入账号和密码");
        }
        Account account = db.inTransaction(c -> accounts.findByUsername(c, username)).orElse(null);
        // 先校验密码，再区分停用状态，避免对陌生访问者泄露账号状态。
        if (account == null || !PasswordHasher.verify(password, account.passwordHash)) {
            throw new AuthException("账号或密码错误");
        }
        if (!account.active) {
            throw new AuthException("账号已停用，请联系管理员");
        }
        return toAuthUser(account);
    }

    /** 每次请求都从数据库复核账号与医生档案，确保管理员停用医生后既有会话立即失效。 */
    public Optional<AuthUser> loadActiveUser(int accountId) {
        return db.inTransaction(c -> accounts.findById(c, accountId))
                .filter(account -> account.active)
                .map(this::toAuthUserOrNull);
    }

    private AuthUser toAuthUser(Account account) {
        AuthUser user = toAuthUserOrNull(account);
        if (user == null) {
            throw new AuthException("账号配置异常，请联系管理员");
        }
        return user;
    }

    private AuthUser toAuthUserOrNull(Account account) {
        if (AuthUser.ROLE_ADMIN.equals(account.role)) {
            return new AuthUser(account.id, account.username, account.role, null, "管理员");
        }
        if (AuthUser.ROLE_DOCTOR.equals(account.role) && account.doctorId != null) {
            return new AuthUser(account.id, account.username, account.role, account.doctorId,
                    account.doctorName == null ? account.username : account.doctorName);
        }
        return null;
    }
}
