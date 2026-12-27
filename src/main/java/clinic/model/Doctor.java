package clinic.model;

public final class Doctor {
    public final int id;
    public final int accountId;
    public final String username;
    public final boolean active;
    public final String name;
    public final String gender;
    public final String title;
    public final String phone;
    public final String specialty;
    public final int patientCount;

    public Doctor(int id, int accountId, String username, boolean active, String name, String gender,
                  String title, String phone, String specialty, int patientCount) {
        this.id = id;
        this.accountId = accountId;
        this.username = username;
        this.active = active;
        this.name = name;
        this.gender = gender;
        this.title = title;
        this.phone = phone;
        this.specialty = specialty;
        this.patientCount = patientCount;
    }
}
