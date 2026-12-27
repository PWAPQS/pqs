package clinic.model;

public final class Patient {
    public final int id;
    public final int doctorId;
    public final String name;
    public final String gender;
    public final String birthDate;
    public final String phone;
    public final String address;
    public final boolean active;
    public final int recordCount;

    public Patient(int id, int doctorId, String name, String gender, String birthDate,
                   String phone, String address, boolean active, int recordCount) {
        this.id = id;
        this.doctorId = doctorId;
        this.name = name;
        this.gender = gender;
        this.birthDate = birthDate;
        this.phone = phone;
        this.address = address;
        this.active = active;
        this.recordCount = recordCount;
    }
}
