package net.flaronmc.rankshops;

import org.bukkit.Bukkit;
import org.bukkit.ChatColor;
import org.bukkit.Material;
import org.bukkit.NamespacedKey;
import org.bukkit.Registry;
import org.bukkit.block.CreatureSpawner;
import org.bukkit.command.Command;
import org.bukkit.command.CommandSender;
import org.bukkit.configuration.ConfigurationSection;
import org.bukkit.enchantments.Enchantment;
import org.bukkit.entity.EntityType;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.Listener;
import org.bukkit.event.inventory.InventoryClickEvent;
import org.bukkit.event.inventory.InventoryDragEvent;
import org.bukkit.inventory.Inventory;
import org.bukkit.inventory.InventoryHolder;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.meta.BlockStateMeta;
import org.bukkit.inventory.meta.EnchantmentStorageMeta;
import org.bukkit.inventory.meta.ItemMeta;
import org.bukkit.plugin.Plugin;
import org.bukkit.plugin.java.JavaPlugin;

import java.lang.reflect.Method;
import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;

public final class RankShops extends JavaPlugin implements Listener {

    private static final int[] AUTO = {
        10, 11, 12, 13, 14, 15, 16,
        19, 20, 21, 22, 23, 24, 25,
        28, 29, 30, 31, 32, 33, 34,
        37, 38, 39, 40, 41, 42, 43};

    static final class Item {
        ItemStack give;
        boolean giveItem = true;
        double price;
        int slot = -1;
        List<String> baseLore = new ArrayList<>();
        List<String> commands = new ArrayList<>();
    }

    static final class Shop {
        String id;
        String title;
        String permission;
        int rows;
        final List<Item> items = new ArrayList<>();
    }

    static final class ShopH implements InventoryHolder {
        Inventory inv;
        Shop shop;
        final Map<Integer, Item> map = new HashMap<>();
        @Override public Inventory getInventory() { return inv; }
    }

    private final Map<String, Shop> shops = new LinkedHashMap<>();
    private Method getUserMethod;

    /* ============ lifecycle ============ */
    @Override public void onEnable() {
        saveDefaultConfig();
        loadShops();
        getServer().getPluginManager().registerEvents(this, this);
    }

    private void loadShops() {
        reloadConfig();
        shops.clear();
        ConfigurationSection sec = getConfig().getConfigurationSection("shops");
        if (sec == null) { getLogger().warning("No 'shops' section in config.yml"); return; }
        for (String id : sec.getKeys(false)) {
            ConfigurationSection s = sec.getConfigurationSection(id);
            if (s == null) continue;
            Shop sh = new Shop();
            sh.id = id.toLowerCase(Locale.ROOT);
            sh.title = color(s.getString("title", id));
            sh.permission = s.getString("permission", "");
            sh.rows = Math.max(2, Math.min(6, s.getInt("rows", 6)));
            for (Map<?, ?> m : s.getMapList("items")) {
                Item it = parseItem(m, id);
                if (it != null) sh.items.add(it);
            }
            shops.put(sh.id, sh);
            getLogger().info("Shop '" + sh.id + "': " + sh.items.size() + " items");
        }
    }

    /* ============ قراءة الأغراض من الكونفج ============ */
    private Item parseItem(Map<?, ?> m, String shopId) {
        String spawner = str(m, "spawner");
        String matName = str(m, "material");
        if (spawner != null && matName == null) matName = "SPAWNER";
        Material mat = matName == null ? null : Material.matchMaterial(matName);
        if (mat == null) {
            getLogger().warning("[" + shopId + "] skipped item, unknown material: " + matName);
            return null;
        }
        double price = num(m, "price", -1);
        if (price < 0) {
            getLogger().warning("[" + shopId + "] skipped " + mat + ": missing/invalid price");
            return null;
        }
        int amount = (int) Math.max(1, num(m, "amount", 1));

        ItemStack stack = new ItemStack(mat, amount);
        ItemMeta meta = stack.getItemMeta();
        if (meta == null) { getLogger().warning("[" + shopId + "] skipped " + mat + ": no item meta"); return null; }

        if (spawner != null) {
            try {
                EntityType et = EntityType.valueOf(spawner.toUpperCase(Locale.ROOT));
                if (meta instanceof BlockStateMeta bsm && bsm.getBlockState() instanceof CreatureSpawner cs) {
                    cs.setSpawnedType(et);
                    bsm.setBlockState(cs);
                }
            } catch (IllegalArgumentException ex) {
                getLogger().warning("[" + shopId + "] unknown spawner type: " + spawner);
            }
        }

        String name = str(m, "name");
        if (name != null) meta.setDisplayName(color(name));

        Item it = new Item();
        Object lo = m.get("lore");
        if (lo instanceof List<?> ll) for (Object o : ll) it.baseLore.add(color(String.valueOf(o)));

        Object eo = m.get("enchants");
        if (eo instanceof Map<?, ?> em) {
            for (Map.Entry<?, ?> e : em.entrySet()) {
                Enchantment en = enchant(String.valueOf(e.getKey()));
                int lvl = e.getValue() instanceof Number n ? n.intValue() : 1;
                if (en == null) {
                    getLogger().warning("[" + shopId + "] unknown enchantment: " + e.getKey());
                    continue;
                }
                if (meta instanceof EnchantmentStorageMeta esm) esm.addStoredEnchant(en, lvl, true);
                else meta.addEnchant(en, lvl, true);
            }
        }
        stack.setItemMeta(meta);

        it.give = stack;
        it.price = price;
        it.slot = (int) num(m, "slot", -1);
        Object gi = m.get("give-item");
        if (gi instanceof Boolean b) it.giveItem = b;
        Object cm = m.get("commands");
        if (cm instanceof List<?> cl) for (Object o : cl) it.commands.add(String.valueOf(o));
        return it;
    }

    private static String str(Map<?, ?> m, String k) {
        Object o = m.get(k);
        return o == null ? null : String.valueOf(o);
    }

    private static double num(Map<?, ?> m, String k, double def) {
        Object o = m.get(k);
        if (o instanceof Number n) return n.doubleValue();
        if (o != null) {
            try { return Double.parseDouble(String.valueOf(o)); } catch (NumberFormatException ignored) { }
        }
        return def;
    }

    @SuppressWarnings("deprecation")
    private static Enchantment enchant(String name) {
        Enchantment e = Registry.ENCHANTMENT.get(NamespacedKey.minecraft(name.toLowerCase(Locale.ROOT)));
        if (e != null) return e;
        return Enchantment.getByName(name.toUpperCase(Locale.ROOT));
    }

    /* ============ الأوامر ============ */
    @Override public boolean onCommand(CommandSender s, Command c, String label, String[] a) {
        switch (c.getName().toLowerCase(Locale.ROOT)) {
            case "plusshop" -> open(s, "plus");
            case "premiumshop" -> open(s, "premium");
            case "rankshop" -> {
                if (a.length == 0) { s.sendMessage("§eShops: §f" + String.join(", ", shops.keySet())); return true; }
                if (a[0].equalsIgnoreCase("reload")) {
                    if (!s.hasPermission("rankshop.admin")) { s.sendMessage("§cNo permission."); return true; }
                    loadShops();
                    s.sendMessage(msg("reloaded"));
                    return true;
                }
                open(s, a[0].toLowerCase(Locale.ROOT));
            }
            default -> { return false; }
        }
        return true;
    }

    private void open(CommandSender s, String id) {
        if (!(s instanceof Player p)) { s.sendMessage("Players only."); return; }
        Shop sh = shops.get(id);
        if (sh == null) { p.sendMessage(msg("unknown-shop")); return; }
        boolean access = hasAccess(p, sh);
        if (!access && !getConfig().getBoolean("settings.view-without-permission", true)) {
            p.sendMessage(msg("no-permission"));
            return;
        }
        openShop(p, sh, access);
    }

    private boolean hasAccess(Player p, Shop s) {
        return s.permission == null || s.permission.isEmpty() || p.hasPermission(s.permission);
    }

    /* ============ الواجهة ============ */
    private void openShop(Player p, Shop sh, boolean access) {
        ShopH h = new ShopH();
        h.shop = sh;
        int size = sh.rows * 9;
        int closeSlot = size - 5;
        h.inv = Bukkit.createInventory(h, size, sh.title);

        Set<Integer> used = new HashSet<>();
        used.add(closeSlot);
        List<Item> pending = new ArrayList<>();
        for (Item it : sh.items) {
            if (it.slot >= 0 && it.slot < size && !used.contains(it.slot)) {
                place(h, it.slot, it, access);
                used.add(it.slot);
            } else {
                pending.add(it);
            }
        }
        int ai = 0;
        for (Item it : pending) {
            int slot = -1;
            while (ai < AUTO.length) {
                int cand = AUTO[ai++];
                if (cand < size && !used.contains(cand)) { slot = cand; break; }
            }
            if (slot < 0) {
                for (int i = 0; i < size; i++) if (!used.contains(i)) { slot = i; break; }
            }
            if (slot < 0) break;
            place(h, slot, it, access);
            used.add(slot);
        }

        ItemStack close = new ItemStack(Material.BARRIER);
        ItemMeta cm = close.getItemMeta();
        cm.setDisplayName(msg("back-button"));
        close.setItemMeta(cm);
        h.inv.setItem(closeSlot, close);
        p.openInventory(h.inv);
    }

    private void place(ShopH h, int slot, Item it, boolean access) {
        ItemStack icon = it.give.clone();
        icon.setAmount(Math.min(icon.getAmount(), Math.max(1, icon.getMaxStackSize())));
        ItemMeta m = icon.getItemMeta();
        List<String> lore = new ArrayList<>(it.baseLore);
        if (!lore.isEmpty()) lore.add("");
        lore.add(fill(msg("lore-price"), it));
        lore.add(access ? msg("lore-click") : msg("lore-locked"));
        m.setLore(lore);
        icon.setItemMeta(m);
        h.inv.setItem(slot, icon);
        h.map.put(slot, it);
    }

    @EventHandler
    public void onDrag(InventoryDragEvent ev) {
        if (ev.getView().getTopInventory().getHolder() instanceof ShopH) ev.setCancelled(true);
    }

    @EventHandler
    public void onClick(InventoryClickEvent ev) {
        Inventory top = ev.getView().getTopInventory();
        if (!(top.getHolder() instanceof ShopH h)) return;
        ev.setCancelled(true);
        if (!(ev.getWhoClicked() instanceof Player p)) return;
        int slot = ev.getRawSlot();
        if (slot < 0 || slot >= top.getSize()) return;
        if (slot == top.getSize() - 5) { p.closeInventory(); return; }
        Item it = h.map.get(slot);
        if (it != null) buy(p, h.shop, it);
    }

    /* ============ الشراء ============ */
    private void buy(Player p, Shop sh, Item it) {
        if (!hasAccess(p, sh)) { p.sendMessage(msg("no-permission")); return; }
        int st = withdraw(p, it.price);
        if (st == 1) { p.sendMessage(fill(msg("not-enough-money"), it)); return; }
        if (st == 2) { p.sendMessage(msg("economy-error")); return; }

        if (it.giveItem) {
            Map<Integer, ItemStack> left = p.getInventory().addItem(it.give.clone());
            left.values().forEach(x -> p.getWorld().dropItemNaturally(p.getLocation(), x));
        }
        for (String cmd : it.commands)
            Bukkit.dispatchCommand(Bukkit.getConsoleSender(), cmd.replace("{player}", p.getName()));
        p.sendMessage(fill(msg("bought"), it));
    }

    /** 0 = تم، 1 = رصيد ما يكفي، 2 = خطأ اقتصاد */
    private int withdraw(Player p, double amount) {
        try {
            Plugin ess = getServer().getPluginManager().getPlugin("Essentials");
            if (ess == null) return 2;
            if (getUserMethod == null) {
                for (Class<?> pt : new Class<?>[]{Player.class, Object.class}) {
                    try { getUserMethod = ess.getClass().getMethod("getUser", pt); break; } catch (NoSuchMethodException ignored) { }
                }
            }
            if (getUserMethod == null) return 2;
            Object u = getUserMethod.invoke(ess, p);
            if (u == null) return 2;
            BigDecimal bal = (BigDecimal) u.getClass().getMethod("getMoney").invoke(u);
            BigDecimal amt = BigDecimal.valueOf(amount);
            if (bal.compareTo(amt) < 0) return 1;
            u.getClass().getMethod("setMoney", BigDecimal.class).invoke(u, bal.subtract(amt));
            return 0;
        } catch (Throwable t) {
            getLogger().warning("Economy error: " + t);
            getUserMethod = null;
            return 2;
        }
    }

    /* ============ أدوات ============ */
    private String msg(String key) {
        return color(getConfig().getString("messages." + key, key));
    }

    private String fill(String s, Item it) {
        String symbol = getConfig().getString("settings.currency-symbol", "$");
        ItemMeta m = it.give.getItemMeta();
        String name = (m != null && m.hasDisplayName()) ? m.getDisplayName() : pretty(it.give.getType());
        return s.replace("{symbol}", symbol)
            .replace("{price}", fmt(it.price))
            .replace("{amount}", String.valueOf(it.give.getAmount()))
            .replace("{item}", name);
    }

    private static String color(String s) { return ChatColor.translateAlternateColorCodes('&', s); }

    private static String fmt(double d) {
        if (d == Math.floor(d)) return String.format(Locale.US, "%,d", (long) d);
        return String.format(Locale.US, "%,.2f", d);
    }

    private static String pretty(Material m) {
        StringBuilder sb = new StringBuilder();
        for (String w : m.name().toLowerCase(Locale.ROOT).split("_"))
            sb.append(Character.toUpperCase(w.charAt(0))).append(w.substring(1)).append(' ');
        return sb.toString().trim();
    }
                  }
