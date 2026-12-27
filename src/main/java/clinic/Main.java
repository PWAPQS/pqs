package clinic;

import clinic.config.AppConfig;
import clinic.db.Database;
import clinic.repo.AccountRepository;
import clinic.repo.DoctorRepository;
import clinic.repo.MedicalRecordRepository;
import clinic.repo.MedicineRepository;
import clinic.repo.PatientRepository;
import clinic.security.SessionManager;
import clinic.service.AuthService;
import clinic.service.DoctorService;
import clinic.service.MedicalRecordService;
import clinic.service.MedicineService;
import clinic.service.PatientService;
import clinic.web.WebServer;

import java.util.concurrent.CountDownLatch;

public final class Main {
    private Main() {
    }

    public static void main(String[] args) {
        AppConfig config;
        try {
            config = AppConfig.parse(args);
        } catch (IllegalArgumentException ex) {
            System.err.println("[启动失败] " + ex.getMessage());
            System.exit(2);
            return;
        }
        if (config.help) {
            System.out.println(AppConfig.usage());
            return;
        }

        Database db = new Database(config.dbPath);
        try {
            db.initialize();
        } catch (RuntimeException ex) {
            System.err.println("[启动失败] " + ex.getMessage());
            if (ex.getCause() != null) {
                System.err.println("原因: " + ex.getCause().getMessage());
            }
            System.exit(1);
            return;
        }

        AccountRepository accountRepo = new AccountRepository();
        DoctorRepository doctorRepo = new DoctorRepository();
        MedicineRepository medicineRepo = new MedicineRepository();
        PatientRepository patientRepo = new PatientRepository();
        MedicalRecordRepository recordRepo = new MedicalRecordRepository();

        AuthService authService = new AuthService(db, accountRepo);
        DoctorService doctorService = new DoctorService(db, accountRepo, doctorRepo, patientRepo);
        MedicineService medicineService = new MedicineService(db, medicineRepo);
        PatientService patientService = new PatientService(db, patientRepo, recordRepo);
        MedicalRecordService recordService = new MedicalRecordService(db, recordRepo, patientRepo);
        SessionManager sessions = new SessionManager(config.sessionSeconds);

        WebServer server = new WebServer(config.port, authService, doctorService, medicineService,
                patientService, recordService, sessions);
        try {
            server.start();
        } catch (Exception ex) {
            System.err.println("[启动失败] 无法绑定 http://" + AppConfig.DEFAULT_HOST + ":" + config.port
                    + "：" + ex.getMessage());
            System.err.println("请确认端口未被占用，或使用 --port 指定其他端口（例如 --port 18080）。");
            System.exit(1);
            return;
        }

        System.out.println("个人诊所管理系统已启动");
        System.out.println("  访问地址: http://" + AppConfig.DEFAULT_HOST + ":" + config.port);
        System.out.println("  数据库文件: " + db.path());
        System.out.println("  会话有效期: " + config.sessionSeconds + " 秒");
        System.out.println("  演示账号: 管理员 admin / Admin@12345");
        System.out.println("            医生 doctor1 ~ doctor10 / Doctor@12345");
        System.out.println("  按 Ctrl+C 停止服务");

        CountDownLatch stopped = new CountDownLatch(1);
        Runtime.getRuntime().addShutdownHook(new Thread(() -> {
            server.stop();
            stopped.countDown();
        }, "clinic-shutdown"));
        try {
            stopped.await();
        } catch (InterruptedException ex) {
            Thread.currentThread().interrupt();
            server.stop();
        }
    }
}
