package clre20.customInvAudit.gui;

import clre20.customInvAudit.CustomInvAudit;
import clre20.customInvAudit.offline.OfflineData;
import io.papermc.paper.event.player.AsyncChatEvent;
import net.kyori.adventure.text.serializer.plain.PlainTextComponentSerializer;
import org.bukkit.Bukkit;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.player.PlayerQuitEvent;
import org.bukkit.scheduler.BukkitTask;

import java.util.ArrayList;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

/**
 * 數值的「直接輸入」：關閉介面、在聊天室輸入數字，輸入的訊息不會公開。
 * 每位管理員同時只有一個等待中的輸入；逾時、離線、關插件時自動取消。
 * 離線玩家的資料在輸入期間用一個暫時的佔位 UUID 掛著，避免關閉介面後被卸載。
 */
public final class NumberInput implements Listener {

    private static final int MAX_LENGTH = 32;

    private record Pending(NumberEditorGui gui, BukkitTask timeout, OfflineData data, UUID hold) {
    }

    private final CustomInvAudit plugin;
    private final Map<UUID, Pending> pending = new ConcurrentHashMap<>();

    public NumberInput(CustomInvAudit plugin) {
        this.plugin = plugin;
    }

    /** 主執行緒：開始等待輸入。 */
    public void begin(Player p, NumberEditorGui gui) {
        UUID id = p.getUniqueId();
        finish(pending.remove(id));
        int seconds = plugin.config().inputTimeoutSeconds;
        OfflineData data = gui.offlineData();
        UUID hold = data == null ? null : UUID.randomUUID();
        if (data != null) plugin.offline().attach(data, hold);
        BukkitTask timeout = Bukkit.getScheduler().runTaskLater(plugin, () -> {
            Pending pd = pending.remove(id);
            if (pd == null) return;
            finish(pd);
            Player pl = Bukkit.getPlayer(id);
            if (pl != null) plugin.messages().send(pl, "number.input-timeout");
        }, seconds * 20L);
        pending.put(id, new Pending(gui, timeout, data, hold));
        Bukkit.getScheduler().runTask(plugin, () -> {
            if (p.isOnline() && p.getOpenInventory().getTopInventory().getHolder(false) == gui) p.closeInventory();
        });
        gui.sendPrompt(p, seconds, cancelWord());
    }

    private String cancelWord() {
        return plugin.messages().plain("number.input-cancel-word");
    }

    @EventHandler(priority = EventPriority.LOWEST)
    public void onChat(AsyncChatEvent e) {
        if (pending.isEmpty()) return;
        UUID id = e.getPlayer().getUniqueId();
        Pending pd = pending.remove(id);
        if (pd == null) return;
        e.setCancelled(true);
        String text = PlainTextComponentSerializer.plainText().serialize(e.message()).trim();
        if (text.length() > MAX_LENGTH) text = text.substring(0, MAX_LENGTH);
        String input = text;
        if (!plugin.isEnabled()) return;
        Bukkit.getScheduler().runTask(plugin, () -> {
            Player p = Bukkit.getPlayer(id);
            try {
                if (p != null) pd.gui().fromInput(p, input, input.equalsIgnoreCase(cancelWord()));
            } finally {
                // 介面已重新開啟（掛上檢視者本人）後才放掉佔位，離線資料不會在中間被卸載
                finish(pd);
            }
        });
    }

    @EventHandler
    public void onQuit(PlayerQuitEvent e) {
        finish(pending.remove(e.getPlayer().getUniqueId()));
    }

    /** 關插件時取消全部。 */
    public void shutdown() {
        for (Pending pd : new ArrayList<>(pending.values())) {
            finish(pd);
        }
        pending.clear();
    }

    private void finish(Pending pd) {
        if (pd == null) return;
        pd.timeout().cancel();
        if (pd.data() != null) plugin.offline().detach(pd.data(), pd.hold());
    }
}
