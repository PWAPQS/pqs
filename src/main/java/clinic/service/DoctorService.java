package clinic.service;

import clinic.db.DataAccessException;
import clinic.db.Database;
import clinic.model.AuthUser;
import clinic.model.Doctor;
import clinic.repo.AccountRepository;
import clinic.repo.DoctorRepository;
import clinic.repo.PatientRepository;
import clinic.security.PasswordHasher;
import clinic.util.SqlErrors;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

public final class DoctorService {
    public static final class ToggleResult {
        public final int accountId;
        public final boolean active;
        public final String doctorName;

        ToggleResult(int accountId, boolean active, String doctorName) {
            this.accountId = accountId;
            this.active = active;
            this.doctorName = doctorName;
        }
    }

    private static final String[] GENDERS = {"男", "女", "其他"};

    private final Database db;
    private final AccountRepository accounts;
    private final DoctorRepository doctors;
    private final PatientRepository patients;

    public DoctorService(Database db, AccountRepository accounts, DoctorRepository doctors,
                         PatientRepository patients) {
        this.db = db;
        this.accounts = accounts;
        this.doctors = doctors;
        this.patients = patients;
    }

    public List<Doctor> list(String keyword) {
        String q = keyword == null ? "" : keyword.trim();
        if (q.length() > Validators.MAX_SEARCH_LENGTH) {
            q = q.substring(0, Validators.MAX_SEARCH_LENGTH);
        }
        final String search = q;
        return db.inTransaction(c -> doctors.list(c, search));
    }

    public Doctor get(int id) {
        return db.inTransaction(c -> doctors.findById(c, id))
                .orElseThrow(() -> new NotFoundException("医生不存在或已被删除"));
    }

    public int create(Map<String, String> input) {
        ValidatedDoctor form = validate(input, true);
        String passwordHash = PasswordHasher.hash(form.password);
        try {
            return db.inTransaction(c -> {
                if (accounts.usernameExists(c, form.username, null)) {
                    throw new ValidationException("username", "该登录账号已存在，请更换");
                }
                int accountId = accounts.insert(c, form.username, passwordHash, AuthUser.ROLE_DOCTOR, true);
                return doctors.insert(c, accountId, form.name, form.gender, form.title, form.phone, form.specialty);
            });
        } catch (DataAccessException ex) {
            if (SqlErrors.contains(ex, "accounts.username")) {
                throw new ValidationException("username", "该登录账号已存在，请更换");
            }
            throw ex;
        }
    }

    public void update(int id, Map<String, String> input) {
        ValidatedDoctor form = validate(input, false);
        String newPasswordHash = form.password.isEmpty() ? null : PasswordHasher.hash(form.password);
        try {
            db.inTransaction(c -> {
                Doctor existing = doctors.findById(c, id)
                        .orElseThrow(() -> new NotFoundException("医生不存在或已被删除"));
                if (accounts.usernameExists(c, form.username, existing.accountId)) {
                    throw new ValidationException("username", "该登录账号已存在，请更换");
                }
                accounts.updateUsername(c, existing.accountId, form.username);
                if (newPasswordHash != null) {
                    accounts.updatePasswordHash(c, existing.accountId, newPasswordHash);
                }
                int changed = doctors.update(c, id, form.name, form.gender, form.title, form.phone, form.specialty);
                if (changed != 1) {
                    throw new NotFoundException("医生不存在或已被删除");
                }
                return null;
            });
        } catch (DataAccessException ex) {
            if (SqlErrors.contains(ex, "accounts.username")) {
                throw new ValidationException("username", "该登录账号已存在，请更换");
            }
            throw ex;
        }
    }

    public ToggleResult toggleActive(int id) {
        return db.inTransaction(c -> {
            Doctor existing = doctors.findById(c, id)
                    .orElseThrow(() -> new NotFoundException("医生不存在或已被删除"));
            boolean newActive = !existing.active;
            accounts.setActive(c, existing.accountId, newActive);
            return new ToggleResult(existing.accountId, newActive, existing.name);
        });
    }

    public Doctor delete(int id) {
        try {
            return db.inTransaction(c -> {
                Doctor existing = doctors.findById(c, id)
                        .orElseThrow(() -> new NotFoundException("医生不存在或已被删除"));
                int patientCount = patients.countByDoctor(c, id);
                if (patientCount > 0) {
                    throw new BusinessException("该医生名下仍有" + patientCount
                            + "位客户，不能删除；可改为停用，停用后业务记录会保留");
                }
                doctors.delete(c, id);
                accounts.deleteById(c, existing.accountId);
                return existing;
            });
        } catch (DataAccessException ex) {
            if (SqlErrors.contains(ex, "FOREIGN KEY")) {
                throw new BusinessException("该医生名下仍有关联客户，不能删除；可改为停用");
            }
            throw ex;
        }
    }

    private ValidatedDoctor validate(Map<String, String> input, boolean passwordRequired) {
        Map<String, String> errors = new LinkedHashMap<>();
        ValidatedDoctor form = new ValidatedDoctor();
        form.username = Validators.username(input, "username", "登录账号", errors);
        form.password = Validators.password(input, "password", "密码", passwordRequired, errors);
        form.name = Validators.required(input, "name", "医生姓名", 30, errors);
        form.gender = Validators.choice(input, "gender", "性别", GENDERS, errors);
        form.title = Validators.required(input, "title", "职称", 30, errors);
        form.phone = Validators.phone(input, "phone", "手机号", errors);
        form.specialty = Validators.required(input, "specialty", "专长/科室", 50, errors);
        if (!errors.isEmpty()) {
            throw new ValidationException(errors);
        }
        return form;
    }

    private static final class ValidatedDoctor {
        String username;
        String password;
        String name;
        String gender;
        String title;
        String phone;
        String specialty;
    }
}
