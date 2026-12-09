package clre20.customInvAudit.gui;

import org.bukkit.Material;

import java.util.function.DoubleConsumer;
import java.util.function.DoubleSupplier;
import java.util.function.Supplier;

/**
 * 數值欄位定義。getter 回傳 null 代表目標已失效。
 *
 * @param nameKey  messages 路徑（欄位名稱）
 * @param max      動態上限（例如血量上限 = 目前最大血量）
 * @param defaults 預設值（「恢復預設值」用）；null = 沒有固定預設值，不顯示按鈕
 */
public record NumberField(String nameKey, Material icon, boolean integer, double min, DoubleSupplier max,
                          double small, double big, Supplier<Double> getter, DoubleConsumer setter,
                          DoubleSupplier defaults) {

    public NumberField(String nameKey, Material icon, boolean integer, double min, DoubleSupplier max,
                       double small, double big, Supplier<Double> getter, DoubleConsumer setter) {
        this(nameKey, icon, integer, min, max, small, big, getter, setter, null);
    }

    /** 加上預設值。 */
    public NumberField withDefault(DoubleSupplier value) {
        return new NumberField(nameKey, icon, integer, min, max, small, big, getter, setter, value);
    }

    /** 整數欄位顯示整數；小數欄位最多兩位，去掉多餘的 0（20.00 → 20、0.50 → 0.5）。 */
    public String format(double v) {
        if (integer) return String.valueOf((long) Math.round(v));
        String s = String.format(java.util.Locale.ROOT, "%.2f", v);
        if (s.indexOf('.') >= 0) {
            int end = s.length();
            while (s.charAt(end - 1) == '0') end--;
            if (s.charAt(end - 1) == '.') end--;
            s = s.substring(0, end);
        }
        return s.equals("-0") ? "0" : s;
    }

    public double clamp(double v) {
        double hi = max.getAsDouble();
        if (hi < min) hi = min;
        double c = Math.max(min, Math.min(hi, v));
        return integer ? Math.round(c) : c;
    }
}
