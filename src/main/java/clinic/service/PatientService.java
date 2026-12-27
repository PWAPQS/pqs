package clinic.service;

import clinic.db.DataAccessException;
import clinic.db.Database;
import clinic.model.Patient;
import clinic.repo.MedicalRecordRepository;
import clinic.repo.PatientRepository;
import clinic.util.SqlErrors;

import java.time.LocalDate;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

public final class PatientService {
    private static final String[] GENDERS = {"男", "女", "其他"};
    private static final String[] ACTIVE_OPTIONS = {"1", "0"};

    private final Database db;
    private final PatientRepository patients;
    private final MedicalRecordRepository records;

    public PatientService(Database db, PatientRepository patients, MedicalRecordRepository records) {
        this.db = db;
        this.patients = patients;
        this.records = records;
    }

    public List<Patient> listByDoctor(int doctorId, String keyword) {
        final String search = normalize(keyword);
        return db.inTransaction(c -> patients.listByDoctor(c, doctorId, search));
    }

    public List<Patient> listActiveByDoctor(int doctorId) {
        return db.inTransaction(c -> patients.listActiveByDoctor(c, doctorId));
    }

    public Patient getOwned(int doctorId, int patientId) {
        return db.inTransaction(c -> patients.findByIdAndDoctor(c, patientId, doctorId))
                .orElseThrow(() -> new NotFoundException("客户不存在或不属于当前医生"));
    }

    public int create(int doctorId, Map<String, String> input) {
        ValidatedPatient form = validate(input);
        return db.inTransaction(c -> patients.insert(c, doctorId, form.name, form.gender, form.birthDate,
                form.phone, form.address, form.active));
    }

    public void update(int doctorId, int patientId, Map<String, String> input) {
        ValidatedPatient form = validate(input);
        db.inTransaction(c -> {
            patients.findByIdAndDoctor(c, patientId, doctorId)
                    .orElseThrow(() -> new NotFoundException("客户不存在或不属于当前医生"));
            int changed = patients.update(c, patientId, doctorId, form.name, form.gender, form.birthDate,
                    form.phone, form.address, form.active);
            if (changed != 1) {
                throw new NotFoundException("客户不存在或不属于当前医生");
            }
            return null;
        });
    }

    public Patient delete(int doctorId, int patientId) {
        try {
            return db.inTransaction(c -> {
                Patient existing = patients.findByIdAndDoctor(c, patientId, doctorId)
                        .orElseThrow(() -> new NotFoundException("客户不存在或不属于当前医生"));
                int recordCount = records.countByPatientId(c, patientId);
                if (recordCount > 0) {
                    throw new BusinessException("该客户存在" + recordCount + "份病历，请先删除相关病历后再删除客户");
                }
                int changed = patients.delete(c, patientId, doctorId);
                if (changed != 1) {
                    throw new NotFoundException("客户不存在或不属于当前医生");
                }
                return existing;
            });
        } catch (DataAccessException ex) {
            if (SqlErrors.contains(ex, "FOREIGN KEY")) {
                throw new BusinessException("该客户仍存在关联病历，请先删除相关病历后再删除客户");
            }
            throw ex;
        }
    }

    private ValidatedPatient validate(Map<String, String> input) {
        Map<String, String> errors = new LinkedHashMap<>();
        ValidatedPatient form = new ValidatedPatient();
        form.name = Validators.required(input, "name", "客户姓名", 30, errors);
        form.gender = Validators.choice(input, "gender", "性别", GENDERS, errors);
        LocalDate birth = Validators.date(input, "birthDate", "出生日期", errors);
        if (birth != null) {
            if (birth.isBefore(Validators.MIN_BIRTH_DATE) || birth.isAfter(LocalDate.now())) {
                errors.put("birthDate", "出生日期需在1900-01-01至今天之间");
            } else {
                form.birthDate = birth.toString();
            }
        }
        form.phone = Validators.phone(input, "phone", "手机号", errors);
        form.address = Validators.optional(input, "address", "联系地址", 120, errors);
        String activeValue = Validators.choice(input, "active", "客户状态", ACTIVE_OPTIONS, errors);
        form.active = "1".equals(activeValue);
        if (!errors.isEmpty()) {
            throw new ValidationException(errors);
        }
        return form;
    }

    private String normalize(String keyword) {
        String q = keyword == null ? "" : keyword.trim();
        return q.length() > Validators.MAX_SEARCH_LENGTH ? q.substring(0, Validators.MAX_SEARCH_LENGTH) : q;
    }

    private static final class ValidatedPatient {
        String name;
        String gender;
        String birthDate;
        String phone;
        String address;
        boolean active;
    }
}
