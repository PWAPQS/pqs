package clinic.model;

public final class MedicalRecord {
    public final int id;
    public final int patientId;
    public final int doctorId;
    public final String patientName;
    public final String visitDate;
    public final String chiefComplaint;
    public final String diagnosis;
    public final String prescription;
    public final String notes;

    public MedicalRecord(int id, int patientId, int doctorId, String patientName,
                         String visitDate, String chiefComplaint, String diagnosis,
                         String prescription, String notes) {
        this.id = id;
        this.patientId = patientId;
        this.doctorId = doctorId;
        this.patientName = patientName;
        this.visitDate = visitDate;
        this.chiefComplaint = chiefComplaint;
        this.diagnosis = diagnosis;
        this.prescription = prescription;
        this.notes = notes;
    }
}
