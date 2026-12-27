package clinic.service;

import clinic.db.Database;
import clinic.model.MedicalRecord;
import clinic.model.Patient;
import clinic.repo.MedicalRecordRepository;
import clinic.repo.PatientRepository;

import java.time.LocalDate;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

public final class MedicalRecordService {
    private final Database db;
    private final MedicalRecordRepository records;
    private final PatientRepository patients;

    public MedicalRecordService(Database db, MedicalRecordRepository records, PatientRepository patients) {
        this.db = db;
        this.records = records;
        this.patients = patients;
    }

    public List<MedicalRecord> listByDoctor(int doctorId, String keyword) {
        String q = keyword == null ? "" : keyword.trim();
        if (q.length() > Validators.MAX_SEARCH_LENGTH) {
            q = q.substring(0, Validators.MAX_SEARCH_LENGTH);
        }
        final String search = q;
        return db.inTransaction(c -> records.listByDoctor(c, doctorId, search));
    }

    public MedicalRecord getOwned(int doctorId, int recordId) {
        return db.inTransaction(c -> records.findByIdAndDoctor(c, recordId, doctorId))
                .orElseThrow(() -> new NotFoundException("病历不存在或不属于当前医生"));
    }

    public int create(int doctorId, Map<String, String> input) {
        ValidatedRecord form = validate(input);
        return db.inTransaction(c -> {
            Patient patient = requireOwnedActivePatient(c, doctorId, form.patientId);
            ensureVisitNotBeforeBirth(form, patient);
            return records.insert(c, form.patientId, doctorId, form.visitDate, form.chiefComplaint,
                    form.diagnosis, form.prescription, form.notes);
        });
    }

    public void update(int doctorId, int recordId, Map<String, String> input) {
        ValidatedRecord form = validate(input);
        db.inTransaction(c -> {
            records.findByIdAndDoctor(c, recordId, doctorId)
                    .orElseThrow(() -> new NotFoundException("病历不存在或不属于当前医生"));
            Patient patient = requireOwnedActivePatient(c, doctorId, form.patientId);
            ensureVisitNotBeforeBirth(form, patient);
            int changed = records.update(c, recordId, doctorId, form.patientId, form.visitDate,
                    form.chiefComplaint, form.diagnosis, form.prescription, form.notes);
            if (changed != 1) {
                throw new NotFoundException("病历不存在或不属于当前医生");
            }
            return null;
        });
    }

    public void delete(int doctorId, int recordId) {
        db.inTransaction(c -> {
            int changed = records.delete(c, recordId, doctorId);
            if (changed != 1) {
                throw new NotFoundException("病历不存在或不属于当前医生");
            }
            return null;
        });
    }

    private Patient requireOwnedActivePatient(java.sql.Connection c, int doctorId, int patientId)
            throws java.sql.SQLException {
        Patient patient = patients.findByIdAndDoctor(c, patientId, doctorId).orElse(null);
        if (patient == null || !patient.active) {
            throw new ValidationException("patientId", "所选客户不存在、不属于当前医生或已停用");
        }
        return patient;
    }

    private void ensureVisitNotBeforeBirth(ValidatedRecord form, Patient patient) {
        LocalDate birth = LocalDate.parse(patient.birthDate);
        LocalDate visit = LocalDate.parse(form.visitDate);
        if (visit.isBefore(birth)) {
            throw new ValidationException("visitDate", "就诊日期不能早于客户出生日期");
        }
    }

    private ValidatedRecord validate(Map<String, String> input) {
        Map<String, String> errors = new LinkedHashMap<>();
        ValidatedRecord form = new ValidatedRecord();
        Integer patientId = Validators.positiveId(input, "patientId", "客户", errors);
        LocalDate visit = Validators.date(input, "visitDate", "就诊日期", errors);
        if (visit != null && visit.isAfter(LocalDate.now())) {
            errors.put("visitDate", "就诊日期不能晚于今天");
        }
        form.chiefComplaint = Validators.required(input, "chiefComplaint", "主诉", 200, errors);
        form.diagnosis = Validators.required(input, "diagnosis", "诊断", 500, errors);
        form.prescription = Validators.optional(input, "prescription", "处方", 1000, errors);
        form.notes = Validators.optional(input, "notes", "医嘱", 1000, errors);
        if (!errors.isEmpty()) {
            throw new ValidationException(errors);
        }
        form.patientId = patientId == null ? 0 : patientId;
        form.visitDate = visit == null ? "" : visit.toString();
        return form;
    }

    private static final class ValidatedRecord {
        int patientId;
        String visitDate;
        String chiefComplaint;
        String diagnosis;
        String prescription;
        String notes;
    }
}
