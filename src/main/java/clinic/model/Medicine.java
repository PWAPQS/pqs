package clinic.model;

import java.math.BigDecimal;

public final class Medicine {
    public final int id;
    public final String name;
    public final String category;
    public final String specification;
    public final String unit;
    public final int stock;
    public final int priceCents;
    public final String manufacturer;

    public Medicine(int id, String name, String category, String specification, String unit,
                    int stock, int priceCents, String manufacturer) {
        this.id = id;
        this.name = name;
        this.category = category;
        this.specification = specification;
        this.unit = unit;
        this.stock = stock;
        this.priceCents = priceCents;
        this.manufacturer = manufacturer;
    }

    /** 供表单回填使用的十进制金额文本，不使用浮点运算。 */
    public String priceInput() {
        return BigDecimal.valueOf(priceCents, 2).toPlainString();
    }

    public String priceDisplay() {
        return "¥" + priceInput();
    }
}
