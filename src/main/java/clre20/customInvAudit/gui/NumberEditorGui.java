package clre20.customInvAudit.gui;

import clre20.customInvAudit.CustomInvAudit;
import clre20.customInvAudit.config.Messages;
import clre20.customInvAudit.util.Items;
import net.kyori.adventure.text.Component;
import org.bukkit.Material;
import org.bukkit.entity.Player;

import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import java.util.function.Predicate;

/**
 * 數值修改子選單（只吃左鍵）：
 * 第 2 列：-大（混凝土）、-小（玻璃片）、目前值、+小（玻璃片）、+大（混凝土），每顆都預覽「目前 → 套用後」；
 * 第 3 列：返回、設為最小、直接輸入、設為最大、恢復預設值。
 */
public final class NumberEditorGui extends SubGui {

    private final NumberField field;
    private final Predicate<Player> canEdit;
    private final String targetLabel;

    public NumberEditorGui(CustomInvAudit plugin, UUID viewer, GuiHolder parent, NumberField field,
                           Predicate<Player> canEdit, String targetLabel, String targetName) {
        super(plugin, viewer, parent, () -> field.getter().get() != null);
        this.field = field;
        this.canEdit = canEdit;
        this.targetLabel = targetLabel;
        create(3, plugin.messages().text("number.title-target", "name", plugin.messages().text(field.nameKey()),
                "target", targetName));
    }

    @Override
    public void render() {
        Double cur = field.getter().get();
        if (cur == null) return;
        String name = Messages.toPlain(msg.text(field.nameKey()));
        String min = field.format(field.min());
        String max = field.format(field.max().getAsDouble());
        List<Component> displayLore = new ArrayList<>(msg.lore("number.display-lore", "min", min, "max", max));
        if (field.defaults() != null) {
            displayLore.addAll(msg.lore("number.display-default-lore",
                    "value", field.format(field.clamp(field.defaults().getAsDouble()))));
        }
        button(13, Items.make(field.icon(), msg.text("number.display", "name", name, "value", field.format(cur)),
                displayLore), null);
        stepButton(10, cur, -field.big(), true);
        stepButton(11, cur, -field.small(), false);
        stepButton(15, cur, field.small(), false);
        stepButton(16, cur, field.big(), true);
        button(20, item(Material.REDSTONE, "number.set-min", "number.apply-lore", "value", min),
                p -> apply(p, field.min()));
        button(22, item(Material.WRITABLE_BOOK, "number.input-name", "number.input-lore", "min", min, "max", max), p -> {
            if (!canEdit.test(p)) {
                msg.send(p, "gui.no-permission-modify");
                return;
            }
            plugin.numberInput().begin(p, this);
        });
        button(24, item(Material.GLOWSTONE_DUST, "number.set-max", "number.apply-lore", "value", max),
                p -> apply(p, field.max().getAsDouble()));
        if (field.defaults() != null) {
            String def = field.format(field.clamp(field.defaults().getAsDouble()));
            button(26, item(Material.NETHER_STAR, "number.reset-name", "number.reset-lore", "value", def),
                    p -> apply(p, field.defaults().getAsDouble()));
        } else {
            inventory.setItem(26, null);
        }
        backButton(18);
        fillEmpty(0, inventory.getSize());
    }

    /** 直接輸入的提示訊息。 */
    void sendPrompt(Player p, int seconds, String cancelWord) {
        msg.send(p, "number.input-prompt", "name", Messages.toPlain(msg.text(field.nameKey())),
                "min", field.format(field.min()), "max", field.format(field.max().getAsDouble()),
                "seconds", seconds, "cancel", cancelWord);
    }

    /** 主執行緒：收到聊天室輸入的值，套用後重新開啟這個介面。 */
    void fromInput(Player p, String text, boolean cancelled) {
        if (field.getter().get() == null || !valid.getAsBoolean()) {
            msg.send(p, "gui.target-gone");
            return;
        }
        if (!cancelled) {
            Double v = parse(text);
            if (v == null) {
                msg.send(p, "number.input-invalid", "input", text);
            } else {
                double c = field.clamp(v);
                if (c != v) msg.send(p, "number.input-clamped", "input", text, "value", field.format(c));
                apply(p, c);
            }
        }
        plugin.guis().open(p, this);
    }

    private static Double parse(String text) {
        String t = text.replace(",", "").replace("，", "").trim();
        if (t.isEmpty() || t.length() > 32) return null;
        try {
            double v = Double.parseDouble(t);
            return Double.isFinite(v) ? v : null;
        } catch (NumberFormatException e) {
            return null;
        }
    }

    /** 加減按鈕：大步用混凝土、小步用玻璃片，Lore 預覽「目前 → 套用後」（已夾在範圍內）。 */
    private void stepButton(int slot, double shown, double step, boolean big) {
        boolean plus = step > 0;
        Material m = plus ? (big ? Material.LIME_CONCRETE : Material.LIME_STAINED_GLASS_PANE)
                : (big ? Material.RED_CONCRETE : Material.RED_STAINED_GLASS_PANE);
        String text = field.format(Math.abs(step));
        button(slot, item(m, plus ? "number.increase" : "number.decrease", "number.step-lore", "step", text,
                "current", field.format(shown), "after", field.format(field.clamp(shown + step))), p -> {
            Double cur = field.getter().get();
            if (cur != null) apply(p, cur + step);
        });
    }

    private void apply(Player p, double value) {
        if (!canEdit.test(p)) {
            msg.send(p, "gui.no-permission-modify");
            return;
        }
        Double before = field.getter().get();
        if (before == null) return;
        double v = field.clamp(value);
        if (v == before) return;
        field.setter().accept(v);
        Double after = field.getter().get();
        plugin.audit().valueChange(p, targetLabel, Messages.toPlain(msg.text(field.nameKey())),
                field.format(before), field.format(after == null ? v : after));
        render();
    }
}
