package clinic.service;

import clinic.db.DataAccessException;
import clinic.db.Database;
import clinic.model.Medicine;
import clinic.repo.MedicineRepository;
import clinic.util.SqlErrors;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

public final class MedicineService {
    private final Database db;
    private final MedicineRepository medicines;

    public MedicineService(Database db, MedicineRepository medicines) {
        this.db = db;
        this.medicines = medicines;
    }

    public List<Medicine> list(String keyword) {
        String q = keyword == null ? "" : keyword.trim();
        if (q.length() > Validators.MAX_SEARCH_LENGTH) {
            q = q.substring(0, Validators.MAX_SEARCH_LENGTH);
        }
        final String search = q;
        return db.inTransaction(c -> medicines.list(c, search));
    }

    public Medicine get(int id) {
        return db.inTransaction(c -> medicines.findById(c, id))
                .orElseThrow(() -> new NotFoundException("药品不存在或已被删除"));
    }

    public int create(Map<String, String> input) {
        ValidatedMedicine form = validate(input);
        try {
            return db.inTransaction(c -> {
                if (medicines.duplicateExists(c, form.name, form.specification, null)) {
                    throw new ValidationException("name", "已存在同名同规格的药品，请修改名称或规格");
                }
                return medicines.insert(c, form.name, form.category, form.specification, form.unit,
                        form.stock, form.priceCents, form.manufacturer);
            });
        } catch (DataAccessException ex) {
            if (SqlErrors.contains(ex, "medicines.name")) {
                throw new ValidationException("name", "已存在同名同规格的药品，请修改名称或规格");
            }
            throw ex;
        }
    }

    public void update(int id, Map<String, String> input) {
        ValidatedMedicine form = validate(input);
        try {
            db.inTransaction(c -> {
                medicines.findById(c, id)
                        .orElseThrow(() -> new NotFoundException("药品不存在或已被删除"));
                if (medicines.duplicateExists(c, form.name, form.specification, id)) {
                    throw new ValidationException("name", "已存在同名同规格的药品，请修改名称或规格");
                }
                int changed = medicines.update(c, id, form.name, form.category, form.specification, form.unit,
                        form.stock, form.priceCents, form.manufacturer);
                if (changed != 1) {
                    throw new NotFoundException("药品不存在或已被删除");
                }
                return null;
            });
        } catch (DataAccessException ex) {
            if (SqlErrors.contains(ex, "medicines.name")) {
                throw new ValidationException("name", "已存在同名同规格的药品，请修改名称或规格");
            }
            throw ex;
        }
    }

    public void delete(int id) {
        db.inTransaction(c -> {
            int changed = medicines.delete(c, id);
            if (changed != 1) {
                throw new NotFoundException("药品不存在或已被删除");
            }
            return null;
        });
    }

    private ValidatedMedicine validate(Map<String, String> input) {
        Map<String, String> errors = new LinkedHashMap<>();
        ValidatedMedicine form = new ValidatedMedicine();
        form.name = Validators.required(input, "name", "药品名称", 80, errors);
        form.category = Validators.required(input, "category", "药品类别", 40, errors);
        form.specification = Validators.required(input, "specification", "规格", 60, errors);
        form.unit = Validators.required(input, "unit", "单位", 10, errors);
        Integer stock = Validators.integer(input, "stock", "库存数量", 0, 999999, errors);
        Integer priceCents = Validators.priceCents(input, "price", "价格", errors);
        form.manufacturer = Validators.optional(input, "manufacturer", "生产厂家", 100, errors);
        if (!errors.isEmpty()) {
            throw new ValidationException(errors);
        }
        form.stock = stock == null ? 0 : stock;
        form.priceCents = priceCents == null ? 0 : priceCents;
        return form;
    }

    private static final class ValidatedMedicine {
        String name;
        String category;
        String specification;
        String unit;
        String manufacturer;
        int stock;
        int priceCents;
    }
}
