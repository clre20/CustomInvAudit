package clre20.customInvAudit.gui;

import clre20.customInvAudit.CustomInvAudit;
import clre20.customInvAudit.source.SlotSource;
import clre20.customInvAudit.util.Items;
import org.bukkit.Bukkit;
import org.bukkit.entity.Player;
import org.bukkit.event.inventory.ClickType;
import org.bukkit.event.inventory.InventoryAction;
import org.bukkit.event.inventory.InventoryClickEvent;
import org.bukkit.event.inventory.InventoryDragEvent;
import org.bukkit.inventory.ItemStack;

import java.util.HashMap;
import java.util.Map;
import java.util.UUID;

/**
 * 物品格會鏡像到目標（背包/終界箱/生物）的介面。
 * - 物品格：照原版拿放（含拖拉、Shift），下一 tick 只把「有變動的格子」寫回目標
 * - 每次點擊前先從目標拉一次最新內容，降低與目標同時操作造成的衝突
 * - 功能按鈕：只吃左鍵
 * - 提示格：空的格子可以顯示本插件的提示物品（{@link #placeholder}），點它時由這裡模擬放入，提示物品不會被拿走。
 *   模擬放入在 MONITOR 才執行，而且只在其他插件（例如 Item-lock）沒有取消這次點擊時才放入。
 */
public abstract class MirrorGui extends GuiHolder {

    protected final SlotSource source;
    /** 來源索引 → 介面格子（-1 = 不顯示）。 */
    protected final int[] slotOf;
    private final Map<Integer, Integer> indexOf = new HashMap<>();
    private final ItemStack[] snapshot;
    private boolean pushScheduled;
    /** 等到 MONITOR 才處理的提示格點擊（介面格子編號，-1 = 沒有）。 */
    private int pendingPlaceholderClick = -1;

    protected MirrorGui(CustomInvAudit plugin, UUID viewer, SlotSource source, int[] slotOf) {
        super(plugin, viewer);
        this.source = source;
        this.slotOf = slotOf;
        this.snapshot = new ItemStack[source.size()];
        for (int i = 0; i < slotOf.length; i++) {
            if (slotOf[i] >= 0) indexOf.put(slotOf[i], i);
        }
    }

    /** 操作者此刻能否修改物品格（每次點擊都重新檢查權限）。 */
    protected abstract boolean canModify(Player p);

    /** 紀錄檔用的目標描述。 */
    protected abstract String targetLabel();

    /** 重畫按鈕（不含物品格）。 */
    protected abstract void renderButtons();

    /** 來源格子是空的時顯示的提示物品（回傳複本）；null = 不顯示。 */
    protected ItemStack placeholder(int index) {
        return null;
    }

    /** 本插件的介面物品（提示格）；目標身上的物品不會有這個標籤。 */
    private static boolean isGuiItem(ItemStack item) {
        return !Items.isEmpty(item) && item.hasItemMeta()
                && item.getItemMeta().getPersistentDataContainer().has(Items.guiKey());
    }

    /** 介面格子實際代表的物品（提示格視為空）。 */
    private ItemStack shown(int slot) {
        ItemStack raw = inventory.getItem(slot);
        return isGuiItem(raw) ? null : raw;
    }

    private ItemStack display(int index, ItemStack item) {
        return Items.isEmpty(item) ? placeholder(index) : item;
    }

    @Override
    public final void render() {
        renderButtons();
        if (!pushScheduled) pull();
    }

    @Override
    public boolean tick() {
        if (!source.valid()) return false;
        render();
        return true;
    }

    /** 目標 → 介面。只更新有變動的格子。 */
    protected void pull() {
        for (int i = 0; i < slotOf.length; i++) {
            int slot = slotOf[i];
            if (slot < 0) continue;
            ItemStack cur = source.get(i);
            ItemStack raw = inventory.getItem(slot);
            boolean placeholderMissing = Items.isEmpty(cur) && Items.isEmpty(raw) && placeholder(i) != null;
            if (!Items.same(cur, snapshot[i]) || !Items.same(shown(slot), snapshot[i]) || placeholderMissing) {
                ItemStack c = Items.copy(cur);
                inventory.setItem(slot, display(i, c));
                snapshot[i] = Items.copy(c);
            }
        }
    }

    /** 介面 → 目標。只寫回操作者改過的格子。 */
    protected void push(Player actor) {
        pushScheduled = false;
        if (!source.valid()) return;
        if (actor == null || !canModify(actor)) {
            pull();
            return;
        }
        for (int i = 0; i < slotOf.length; i++) {
            int slot = slotOf[i];
            if (slot < 0) continue;
            ItemStack now = shown(slot);
            if (Items.same(now, snapshot[i])) continue;
            ItemStack before = snapshot[i];
            ItemStack leftover = source.set(i, Items.copy(now));
            ItemStack actual = Items.copy(source.get(i));
            inventory.setItem(slot, display(i, Items.copy(actual)));
            snapshot[i] = actual;
            if (leftover != null && !leftover.isEmpty()) giveBack(actor, leftover);
            plugin.audit().itemChange(actor, targetLabel(), source.slotName(i), before, actual);
        }
    }

    private void giveBack(Player p, ItemStack item) {
        for (ItemStack rest : p.getInventory().addItem(item).values()) {
            p.getWorld().dropItem(p.getLocation(), rest);
        }
        msg.send(p, "gui.slot-rejected");
    }

    private void schedulePush(Player p) {
        if (pushScheduled) return;
        pushScheduled = true;
        UUID id = p.getUniqueId();
        Bukkit.getScheduler().runTask(plugin, () -> push(Bukkit.getPlayer(id)));
    }

    public boolean isPushPending() {
        return pushScheduled;
    }

    /** 另一位管理員對同一目標的修改還沒寫回時，先擋下這次點擊，避免兩人同時拿到同一個物品。 */
    private boolean blockedByOther() {
        return plugin.guis().otherPendingPush(this);
    }

    protected boolean isMirrorSlot(int raw) {
        return indexOf.containsKey(raw);
    }

    /** 物品格被左鍵點擊時的額外處理（例如丟出模式）；回傳 true 表示已處理並取消事件。 */
    protected boolean interceptItemClick(InventoryClickEvent e, Player p, int index) {
        return false;
    }

    @Override
    public void onClick(InventoryClickEvent e, Player p) {
        InventoryAction action = e.getAction();
        if (action == InventoryAction.COLLECT_TO_CURSOR || action == InventoryAction.UNKNOWN) {
            e.setCancelled(true);
            return;
        }
        boolean top = e.getClickedInventory() == inventory;
        if (top && isMirrorSlot(e.getRawSlot())) {
            if (interceptItemClick(e, p, indexOf.get(e.getRawSlot()))) {
                e.setCancelled(true);
                return;
            }
            if (!canModify(p) || !source.valid() || blockedByOther()) {
                e.setCancelled(true);
                return;
            }
            if (!pushScheduled) pull();
            if (isGuiItem(inventory.getItem(e.getRawSlot()))) {
                // 先不取消：讓其他插件看到這次「放入」並決定是否阻擋，MONITOR 再模擬
                pendingPlaceholderClick = e.getRawSlot();
                return;
            }
            schedulePush(p);
            return;
        }
        if (top) {
            super.onClick(e, p);
            return;
        }
        // 操作者自己的背包
        if (action == InventoryAction.MOVE_TO_OTHER_INVENTORY) {
            if (!canModify(p) || !source.valid() || blockedByOther()) {
                e.setCancelled(true);
                return;
            }
            if (!pushScheduled) pull();
            schedulePush(p);
        }
    }

    /** MONITOR：處理提示格點擊。一律取消原版動作（提示物品不能被拿走），沒被其他插件擋下才模擬放入。 */
    @Override
    public void onClickMonitor(InventoryClickEvent e, Player p) {
        int slot = pendingPlaceholderClick;
        pendingPlaceholderClick = -1;
        if (slot < 0 || slot != e.getRawSlot() || e.getClickedInventory() != inventory) return;
        boolean blocked = e.isCancelled();
        e.setCancelled(true);
        if (blocked || !canModify(p) || !source.valid() || !isGuiItem(inventory.getItem(slot))) return;
        if (placeIntoEmpty(e, p)) schedulePush(p);
    }

    /**
     * 點在提示格上：模擬原版放入（左鍵整組、右鍵一個、數字鍵放入快捷欄的物品）。其他操作一律忽略。
     *
     * @return 是否有放入物品
     */
    private boolean placeIntoEmpty(InventoryClickEvent e, Player p) {
        int raw = e.getRawSlot();
        ItemStack placed = null;
        ClickType click = e.getClick();
        if (click == ClickType.LEFT || click == ClickType.RIGHT) {
            ItemStack cursor = e.getView().getCursor();
            if (Items.isEmpty(cursor)) return false;
            if (click == ClickType.LEFT) {
                placed = cursor.clone();
                e.getView().setCursor(null);
            } else {
                placed = cursor.asOne();
                ItemStack rest = cursor.clone();
                rest.setAmount(cursor.getAmount() - 1);
                e.getView().setCursor(rest.getAmount() > 0 ? rest : null);
            }
        } else if (click == ClickType.NUMBER_KEY) {
            int button = e.getHotbarButton();
            ItemStack hb = button < 0 ? null : p.getInventory().getItem(button);
            if (Items.isEmpty(hb)) return false;
            placed = hb.clone();
            p.getInventory().setItem(button, null);
        }
        if (placed == null) return false;
        inventory.setItem(raw, placed);
        return true;
    }

    @Override
    public void onDrag(InventoryDragEvent e, Player p) {
        boolean touchesTop = false;
        for (int raw : e.getRawSlots()) {
            if (raw >= inventory.getSize()) continue;
            touchesTop = true;
            if (!isMirrorSlot(raw) || isGuiItem(inventory.getItem(raw))) {
                e.setCancelled(true);
                return;
            }
        }
        if (!touchesTop) return;
        if (!canModify(p) || !source.valid() || blockedByOther()) {
            e.setCancelled(true);
            return;
        }
        schedulePush(p);
    }

    @Override
    public void onClose(Player p) {
        if (pushScheduled) push(p);
    }
}
