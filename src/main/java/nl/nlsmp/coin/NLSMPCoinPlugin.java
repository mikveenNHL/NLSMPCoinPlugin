package nl.nlsmp.coin;

import net.milkbowl.vault.economy.Economy;
import net.milkbowl.vault.economy.EconomyResponse;
import org.bukkit.Bukkit;
import org.bukkit.Color;
import org.bukkit.Material;
import org.bukkit.NamespacedKey;
import org.bukkit.command.Command;
import org.bukkit.command.CommandSender;
import org.bukkit.command.PluginCommand;
import org.bukkit.command.TabExecutor;
import org.bukkit.configuration.ConfigurationSection;
import org.bukkit.configuration.file.FileConfiguration;
import org.bukkit.configuration.file.YamlConfiguration;
import org.bukkit.enchantments.Enchantment;
import org.bukkit.entity.EntityType;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.Listener;
import org.bukkit.event.inventory.InventoryClickEvent;
import org.bukkit.event.player.AsyncPlayerChatEvent;
import org.bukkit.inventory.ItemFlag;
import org.bukkit.inventory.Inventory;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.Merchant;
import org.bukkit.inventory.MerchantRecipe;
import org.bukkit.inventory.meta.ItemMeta;
import org.bukkit.inventory.meta.EnchantmentStorageMeta;
import org.bukkit.inventory.meta.PotionMeta;
import org.bukkit.inventory.meta.SpawnEggMeta;
import org.bukkit.persistence.PersistentDataType;
import org.bukkit.plugin.RegisteredServiceProvider;
import org.bukkit.plugin.java.JavaPlugin;
import org.bukkit.potion.PotionEffect;
import org.bukkit.potion.PotionEffectType;

import java.io.File;
import java.util.Arrays;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.UUID;
import java.time.Instant;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;

public final class NLSMPCoinPlugin extends JavaPlugin implements Listener, TabExecutor {
    private static final String NLSMP_COLORED = "§x§f§f§0§0§0§0N§x§f§f§0§0§0§0L§x§f§f§f§f§f§fS§x§f§f§f§f§f§fM§x§2§2§0§0§f§fP";
    private static final String GUI_TITLE = NLSMP_COLORED + "§r Munt Winkel";
    private static final String BUY_TITLE_PREFIX = "Kopen";
    private static final String SELL_TITLE_PREFIX = "Verkopen";
    private static final String CONFIRM_TITLE = "Transactie bevestigen";
    private static final String COLOR_BLOCKS_MENU_TITLE = "§6Color Blocks Categorieen";
    private static final int AMOUNT_CONFIRM_SLOT = 38;
    private static final int AMOUNT_CANCEL_SLOT = 42;
    private static final int MAX_STACK_SIZE = 64;
    private static final int MAX_SALE_TRANSACTIONS = 100;
    private static final int SALES_PER_PAGE = 20;
    private static final String VILLAGER_SHOP_COMMAND = "villagershop";
    private static final String SHOPS_FOLDER = "shops";

    private static final Map<String, String> SHOP_ALIASES = Map.ofEntries(
        Map.entry("gardener", "gardener"),
        Map.entry("librarian", "librarian"),
        Map.entry("wood", "wood"),
        Map.entry("armorer", "armorer"),
        Map.entry("weaponsmith", "weaponsmith"),
        Map.entry("weapon", "weaponsmith"),
        Map.entry("colorblocks", "colorblocks"),
        Map.entry("color", "colorblocks"),
        Map.entry("mystery", "mystery"),
        Map.entry("exotic", "exotic")
    );

    private Economy economy;
    private FileConfiguration config;
    private NamespacedKey coinKey;
    private NamespacedKey transactionKey;
    private double buyPrice;
    private double sellPrice;
    private Material coinMaterial;
    private String coinDisplayName;
    private List<String> coinLore;
    private Map<String, String[]> playerTransactions;
    private Map<String, Integer> playerSelectedAmounts;
    private List<SaleTransaction> coinSales;
    private Map<String, VillagerShop> villagerShops;
    private static final DateTimeFormatter SALE_TIME_FORMAT = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss").withZone(ZoneId.systemDefault());
    private static final String[] DEFAULT_SHOP_FILES = {
        "gardener.yml",
        "librarian.yml",
        "wood.yml",
        "armorer.yml",
        "weaponsmith.yml",
        "mystery.yml",
        "exotic.yml",
        "color_wool.yml",
        "color_terracotta.yml",
        "color_concrete.yml",
        "color_glass.yml",
        "color_carpet.yml",
        "color_concrete_powder.yml"
    };

    @Override
    public void onEnable() {
        saveDefaultConfig();
        ensureShopConfigFiles();

        loadSettings();

        coinKey = new NamespacedKey(this, "nlsmp_coin");
        transactionKey = new NamespacedKey(this, "transaction_data");
        playerTransactions = new HashMap<>();
        playerSelectedAmounts = new HashMap<>();
        coinSales = new ArrayList<>();
        villagerShops = null;

        if (!setupEconomy()) {
            getLogger().severe("Vault economy niet gevonden. Plugin wordt uitgeschakeld.");
            getServer().getPluginManager().disablePlugin(this);
            return;
        }

        getServer().getPluginManager().registerEvents(this, this);

        if (getServer().getPluginManager().getPlugin("PlaceholderAPI") != null) {
            new NLSMPCoinPlaceholderExpansion(this).register();
            getLogger().info("PlaceholderAPI placeholders geregistreerd.");
        }

        Objects.requireNonNull(getCommand("coinshop"), "coinshop command ontbreekt in plugin.yml").setExecutor(this);
        Objects.requireNonNull(getCommand("coinshopopen"), "coinshopopen command ontbreekt in plugin.yml").setExecutor(this);
        Objects.requireNonNull(getCommand("nlsmpcoin"), "nlsmpcoin command ontbreekt in plugin.yml").setExecutor(this);
        Objects.requireNonNull(getCommand("nlsmpreload"), "nlsmpreload command ontbreekt in plugin.yml").setExecutor(this);
        PluginCommand villagerShopCommand = Objects.requireNonNull(getCommand(VILLAGER_SHOP_COMMAND), "villagershop command ontbreekt in plugin.yml");
        villagerShopCommand.setExecutor(this);
        villagerShopCommand.setTabCompleter(this);

        getLogger().info("NLSMPCoinPlugin is ingeschakeld.");
    }

    private void loadSettings() {
        config = getConfig();
        buyPrice = config.getDouble("prices.buy", 100.0);
        sellPrice = config.getDouble("prices.sell", 80.0);

        String materialName = config.getString("coin-item.material", "GOLD_NUGGET");
        coinMaterial = Material.matchMaterial(materialName == null ? "GOLD_NUGGET" : materialName.toUpperCase());
        if (coinMaterial == null || !coinMaterial.isItem()) {
            getLogger().warning("Ongeldige coin-item.material in config. GOLD_NUGGET wordt gebruikt.");
            coinMaterial = Material.GOLD_NUGGET;
        }

        coinDisplayName = config.getString("coin-item.display-name", "§r" + NLSMP_COLORED + " §6Munt");
        coinLore = config.getStringList("coin-item.lore");
        if (coinLore.isEmpty()) {
            coinLore = Collections.singletonList("§oOfficiele NLSMP valuta");
        }
    }

    private void reloadPluginConfiguration() {
        reloadConfig();
        loadSettings();
        ensureShopConfigFiles();
        villagerShops = null;
    }

    private boolean setupEconomy() {
        if (getServer().getPluginManager().getPlugin("Vault") == null) {
            return false;
        }

        RegisteredServiceProvider<Economy> rsp = getServer().getServicesManager().getRegistration(Economy.class);
        if (rsp == null) {
            return false;
        }

        economy = rsp.getProvider();
        return economy != null;
    }

    @Override
    public boolean onCommand(CommandSender sender, Command command, String label, String[] args) {
        String cmd = command.getName().toLowerCase();

        if (cmd.equals("coinshopopen")) {
            if (args.length == 0) {
                if (sender instanceof Player player) {
                    openShop(player);
                    return true;
                }

                sender.sendMessage("Gebruik: /coinshopopen <speler>");
                return true;
            }

            if (!sender.hasPermission("nlsmpcoin.openother")) {
                sender.sendMessage("Geen toestemming.");
                return true;
            }

            Player target = Bukkit.getPlayerExact(args[0]);
            if (target == null) {
                sender.sendMessage("Speler is niet online.");
                return true;
            }

            openShop(target);
            return true;
        }

        if (cmd.equals("coinshop")) {
            if (!(sender instanceof Player player)) {
                sender.sendMessage("Alleen spelers kunnen dit commando gebruiken.");
                return true;
            }

            openShop(player);
            return true;
        }

        if (cmd.equals("nlsmpreload")) {
            if (!sender.hasPermission("nlsmpcoin.admin")) {
                sender.sendMessage("Geen toestemming.");
                return true;
            }

            reloadPluginConfiguration();
            sender.sendMessage("§aNLSMPCoin config en shopbestanden herladen.");
            return true;
        }

        if (cmd.equals("nlsmpcoin")) {
            if (args.length == 0) {
                sender.sendMessage("Gebruik: /nlsmpcoin balance | add <speler> <aantal> | remove <speler> <aantal> | soldlist [pagina] | leaderboard [pagina] | reload");
                return true;
            }

            if (args[0].equalsIgnoreCase("balance")) {
                if (!(sender instanceof Player player)) {
                    sender.sendMessage("Alleen spelers kunnen dit commando gebruiken.");
                    return true;
                }

                sender.sendMessage("NLSMP Munten: " + getCoins(player));
                return true;
            }

            if (args[0].equalsIgnoreCase("soldlist")) {
                if (!sender.hasPermission("nlsmpcoin.admin")) {
                    sender.sendMessage("Geen toestemming.");
                    return true;
                }

                int page = 1;
                if (args.length >= 2) {
                    try {
                        page = Integer.parseInt(args[1]);
                    } catch (NumberFormatException ex) {
                        sender.sendMessage("Gebruik: /nlsmpcoin soldlist [pagina]");
                        return true;
                    }
                }

                sendSoldList(sender, page);
                return true;
            }

            if (args[0].equalsIgnoreCase("leaderboard")) {
                if (!sender.hasPermission("nlsmpcoin.admin")) {
                    sender.sendMessage("Geen toestemming.");
                    return true;
                }

                int page = 1;
                if (args.length >= 2) {
                    try {
                        page = Integer.parseInt(args[1]);
                    } catch (NumberFormatException ex) {
                        sender.sendMessage("Gebruik: /nlsmpcoin leaderboard [pagina]");
                        return true;
                    }
                }

                sendSalesLeaderboard(sender, page);
                return true;
            }

            if (!sender.hasPermission("nlsmpcoin.admin")) {
                sender.sendMessage("Geen toestemming.");
                return true;
            }

            if (args[0].equalsIgnoreCase("reload")) {
                reloadPluginConfiguration();
                sender.sendMessage("§aNLSMPCoin config en shopbestanden herladen.");
                return true;
            }

            if (args.length < 3) {
                sender.sendMessage("Gebruik: /nlsmpcoin add <speler> <aantal> of /nlsmpcoin remove <speler> <aantal>");
                return true;
            }

            Player target = Bukkit.getPlayerExact(args[1]);
            if (target == null) {
                sender.sendMessage("Speler is niet online.");
                return true;
            }

            int amount;
            try {
                amount = Integer.parseInt(args[2]);
            } catch (NumberFormatException ex) {
                sender.sendMessage("Aantal moet een getal zijn.");
                return true;
            }

            if (amount <= 0) {
                sender.sendMessage("Aantal moet groter zijn dan 0.");
                return true;
            }

            if (args[0].equalsIgnoreCase("add")) {
                giveCoins(target, amount);
                sender.sendMessage(amount + " NLSMP Munten toegevoegd aan " + target.getName() + ".");
                target.sendMessage("Je hebt " + amount + " NLSMP Munten ontvangen.");
                return true;
            }

            if (args[0].equalsIgnoreCase("remove")) {
                int removed = removeCoins(target, amount);
                sender.sendMessage(amount + " NLSMP Munten verwijderd van " + target.getName() + ".");
                target.sendMessage(removed + " NLSMP Munten zijn verwijderd van je saldo.");
                return true;
            }
        }

        if (cmd.equals(VILLAGER_SHOP_COMMAND)) {
            if (!(sender instanceof Player player)) {
                sender.sendMessage("Alleen spelers kunnen dit commando gebruiken.");
                return true;
            }

            if (args.length != 1) {
                player.sendMessage("Gebruik: /villagershop <gardener|librarian|wood|armorer|weaponsmith|colorblocks|mystery|exotic>");
                return true;
            }

            String alias = args[0].toLowerCase();
            String key = SHOP_ALIASES.get(alias);
            if (key == null) {
                player.sendMessage("§cOnbekende shop. Geldig: gardener, librarian, wood, armorer, weaponsmith, colorblocks, mystery, exotic.");
                return true;
            }

            if ("colorblocks".equals(key)) {
                openColorBlocksCategoryMenu(player);
                return true;
            }

            ensureVillagerShopsLoaded();
            VillagerShop shop = villagerShops.get(key);
            if (shop == null) {
                player.sendMessage("§cDeze shop is momenteel niet beschikbaar.");
                return true;
            }

            openVillagerShop(player, shop);
            return true;
        }

        return false;
    }

    @Override
    public List<String> onTabComplete(CommandSender sender, Command command, String alias, String[] args) {
        if (!command.getName().equalsIgnoreCase("nlsmpcoin")) {
            if (command.getName().equalsIgnoreCase(VILLAGER_SHOP_COMMAND)) {
                if (args.length == 1) {
                    return Arrays.asList("gardener", "librarian", "wood", "armorer", "weaponsmith", "colorblocks", "mystery", "exotic");
                }
                return Collections.emptyList();
            }
            return Collections.emptyList();
        }

        if (args.length == 1) {
            return Arrays.asList("balance", "add", "remove", "soldlist", "leaderboard", "reload");
        }

        if (args.length == 2 && (args[0].equalsIgnoreCase("soldlist") || args[0].equalsIgnoreCase("leaderboard"))) {
            return null;
        }

        if (args.length == 2 && (args[0].equalsIgnoreCase("add") || args[0].equalsIgnoreCase("remove"))) {
            return null;
        }

        return Collections.emptyList();
    }

    private void openShop(Player player) {
        Inventory inv = Bukkit.createInventory(null, 27, GUI_TITLE);

        ItemStack buyItem = new ItemStack(Material.EMERALD);
        ItemMeta buyMeta = buyItem.getItemMeta();
        buyMeta.setDisplayName("§rMunten kopen");
        buyMeta.setLore(Collections.singletonList("Klik om munten te kopen"));
        buyItem.setItemMeta(buyMeta);

        ItemStack sellItem = new ItemStack(Material.REDSTONE);
        ItemMeta sellMeta = sellItem.getItemMeta();
        sellMeta.setDisplayName("§rMunten verkopen");
        sellMeta.setLore(Collections.singletonList("Klik om munten te verkopen"));
        sellItem.setItemMeta(sellMeta);

        ItemStack infoItem = new ItemStack(Material.SUNFLOWER);
        ItemMeta infoMeta = infoItem.getItemMeta();
        infoMeta.setDisplayName("§rJouw saldo");
        infoMeta.setLore(Arrays.asList(
            "NLSMP Munten: " + getCoins(player),
            "Geld: $" + String.format("%.2f", economy.getBalance(player))
        ));
        infoItem.setItemMeta(infoMeta);

        inv.setItem(11, buyItem);
        inv.setItem(13, infoItem);
        inv.setItem(15, sellItem);

        player.openInventory(inv);
    }

    private void openBuyAmountMenu(Player player) {
        String uuid = player.getUniqueId().toString();
        playerSelectedAmounts.putIfAbsent(uuid, 0);
        int selected = playerSelectedAmounts.get(uuid);
        selected = Math.max(0, Math.min(64, selected)); // Clamp between 0-64
        playerSelectedAmounts.put(uuid, selected);

        Inventory inv = Bukkit.createInventory(null, 54, BUY_TITLE_PREFIX + " > " + NLSMP_COLORED + "§r Munt");

        // Centered controls row: -32, -16, -1, [display], +1, +16, +32
        ItemStack btn32Minus = new ItemStack(Material.RED_TERRACOTTA);
        ItemMeta btn32MinusMeta = btn32Minus.getItemMeta();
        btn32MinusMeta.setDisplayName("§c-32");
        btn32MinusMeta.setLore(Collections.singletonList("Verlaag met 32"));
        btn32Minus.setItemMeta(btn32MinusMeta);
        inv.setItem(19, btn32Minus);

        ItemStack btn16Minus = new ItemStack(Material.RED_TERRACOTTA);
        ItemMeta btn16MinusMeta = btn16Minus.getItemMeta();
        btn16MinusMeta.setDisplayName("§c-16");
        btn16MinusMeta.setLore(Collections.singletonList("Verlaag met 16"));
        btn16Minus.setItemMeta(btn16MinusMeta);
        inv.setItem(20, btn16Minus);

        ItemStack btn1Minus = new ItemStack(Material.RED_TERRACOTTA);
        ItemMeta btn1MinusMeta = btn1Minus.getItemMeta();
        btn1MinusMeta.setDisplayName("§c-1");
        btn1MinusMeta.setLore(Collections.singletonList("Verlaag met 1"));
        btn1Minus.setItemMeta(btn1MinusMeta);
        inv.setItem(21, btn1Minus);

        ItemStack displayItem = new ItemStack(Material.YELLOW_TERRACOTTA, Math.max(1, selected == 0 ? 1 : selected));
        ItemMeta displayMeta = displayItem.getItemMeta();
        displayMeta.setDisplayName("§6Aantal: §e" + selected);
        displayMeta.setLore(Arrays.asList(
            "§7Klik om een aangepast aantal te typen",
            "§7Kosten: §f$" + String.format("%.2f", buyPrice * selected),
                "",
            "§7Max: 64 munten"
        ));
        displayItem.setItemMeta(displayMeta);
        inv.setItem(22, displayItem);

        ItemStack btn1Plus = new ItemStack(Material.GREEN_TERRACOTTA);
        ItemMeta btn1PlusMeta = btn1Plus.getItemMeta();
        btn1PlusMeta.setDisplayName("§a+1");
        btn1PlusMeta.setLore(Collections.singletonList("Verhoog met 1"));
        btn1Plus.setItemMeta(btn1PlusMeta);
        inv.setItem(23, btn1Plus);

        ItemStack btn16Plus = new ItemStack(Material.GREEN_TERRACOTTA);
        ItemMeta btn16PlusMeta = btn16Plus.getItemMeta();
        btn16PlusMeta.setDisplayName("§a+16");
        btn16PlusMeta.setLore(Collections.singletonList("Verhoog met 16"));
        btn16Plus.setItemMeta(btn16PlusMeta);
        inv.setItem(24, btn16Plus);

        ItemStack btn32Plus = new ItemStack(Material.GREEN_TERRACOTTA);
        ItemMeta btn32PlusMeta = btn32Plus.getItemMeta();
        btn32PlusMeta.setDisplayName("§a+32");
        btn32PlusMeta.setLore(Collections.singletonList("Verhoog met 32"));
        btn32Plus.setItemMeta(btn32PlusMeta);
        inv.setItem(25, btn32Plus);

        // Confirm/Cancel
        ItemStack confirmItem = new ItemStack(Material.GREEN_CONCRETE);
        ItemMeta confirmMeta = confirmItem.getItemMeta();
        confirmMeta.setDisplayName("§a✓ Bevestigen");
        confirmItem.setItemMeta(confirmMeta);
        inv.setItem(AMOUNT_CONFIRM_SLOT, confirmItem);

        ItemStack cancelItem = new ItemStack(Material.RED_CONCRETE);
        ItemMeta cancelMeta = cancelItem.getItemMeta();
        cancelMeta.setDisplayName("§c✗ Annuleren");
        cancelItem.setItemMeta(cancelMeta);
        inv.setItem(AMOUNT_CANCEL_SLOT, cancelItem);

        player.openInventory(inv);
    }

    private void openSellAmountMenu(Player player) {
        String uuid = player.getUniqueId().toString();
        playerSelectedAmounts.putIfAbsent(uuid, 0);
        int selected = playerSelectedAmounts.get(uuid);
        selected = Math.max(0, Math.min(64, selected)); // Clamp between 0-64
        playerSelectedAmounts.put(uuid, selected);

        Inventory inv = Bukkit.createInventory(null, 54, SELL_TITLE_PREFIX + " > " + NLSMP_COLORED + "§r Munt");

        // Centered controls row: -32, -16, -1, [display], +1, +16, +32
        ItemStack btn32Minus = new ItemStack(Material.RED_TERRACOTTA);
        ItemMeta btn32MinusMeta = btn32Minus.getItemMeta();
        btn32MinusMeta.setDisplayName("§c-32");
        btn32MinusMeta.setLore(Collections.singletonList("Verlaag met 32"));
        btn32Minus.setItemMeta(btn32MinusMeta);
        inv.setItem(19, btn32Minus);

        ItemStack btn16Minus = new ItemStack(Material.RED_TERRACOTTA);
        ItemMeta btn16MinusMeta = btn16Minus.getItemMeta();
        btn16MinusMeta.setDisplayName("§c-16");
        btn16MinusMeta.setLore(Collections.singletonList("Verlaag met 16"));
        btn16Minus.setItemMeta(btn16MinusMeta);
        inv.setItem(20, btn16Minus);

        ItemStack btn1Minus = new ItemStack(Material.RED_TERRACOTTA);
        ItemMeta btn1MinusMeta = btn1Minus.getItemMeta();
        btn1MinusMeta.setDisplayName("§c-1");
        btn1MinusMeta.setLore(Collections.singletonList("Verlaag met 1"));
        btn1Minus.setItemMeta(btn1MinusMeta);
        inv.setItem(21, btn1Minus);

        ItemStack displayItem = new ItemStack(Material.YELLOW_TERRACOTTA, Math.max(1, selected == 0 ? 1 : selected));
        ItemMeta displayMeta = displayItem.getItemMeta();
        displayMeta.setDisplayName("§6Aantal: §e" + selected);
        displayMeta.setLore(Arrays.asList(
            "§7Klik om een aangepast aantal te typen",
            "§7Opbrengst: §f$" + String.format("%.2f", sellPrice * selected),
                "",
            "§7Max: 64 munten"
        ));
        displayItem.setItemMeta(displayMeta);
        inv.setItem(22, displayItem);

        ItemStack btn1Plus = new ItemStack(Material.GREEN_TERRACOTTA);
        ItemMeta btn1PlusMeta = btn1Plus.getItemMeta();
        btn1PlusMeta.setDisplayName("§a+1");
        btn1PlusMeta.setLore(Collections.singletonList("Verhoog met 1"));
        btn1Plus.setItemMeta(btn1PlusMeta);
        inv.setItem(23, btn1Plus);

        ItemStack btn16Plus = new ItemStack(Material.GREEN_TERRACOTTA);
        ItemMeta btn16PlusMeta = btn16Plus.getItemMeta();
        btn16PlusMeta.setDisplayName("§a+16");
        btn16PlusMeta.setLore(Collections.singletonList("Verhoog met 16"));
        btn16Plus.setItemMeta(btn16PlusMeta);
        inv.setItem(24, btn16Plus);

        ItemStack btn32Plus = new ItemStack(Material.GREEN_TERRACOTTA);
        ItemMeta btn32PlusMeta = btn32Plus.getItemMeta();
        btn32PlusMeta.setDisplayName("§a+32");
        btn32PlusMeta.setLore(Collections.singletonList("Verhoog met 32"));
        btn32Plus.setItemMeta(btn32PlusMeta);
        inv.setItem(25, btn32Plus);

        // Confirm/Cancel
        ItemStack confirmItem = new ItemStack(Material.GREEN_CONCRETE);
        ItemMeta confirmMeta = confirmItem.getItemMeta();
        confirmMeta.setDisplayName("§a✓ Bevestigen");
        confirmItem.setItemMeta(confirmMeta);
        inv.setItem(AMOUNT_CONFIRM_SLOT, confirmItem);

        ItemStack cancelItem = new ItemStack(Material.RED_CONCRETE);
        ItemMeta cancelMeta = cancelItem.getItemMeta();
        cancelMeta.setDisplayName("§c✗ Annuleren");
        cancelItem.setItemMeta(cancelMeta);
        inv.setItem(AMOUNT_CANCEL_SLOT, cancelItem);

        player.openInventory(inv);
    }

    private void openConfirmMenu(Player player, String type, int amount) {
        Inventory inv = Bukkit.createInventory(null, 54, CONFIRM_TITLE);

        // Info display
        ItemStack infoItem = new ItemStack(Material.PAPER);
        ItemMeta infoMeta = infoItem.getItemMeta();
        
        if ("buy".equals(type)) {
            infoMeta.setDisplayName("§6Kopen: " + amount + " NLSMP Munten");
            double totalPrice = buyPrice * amount;
            infoMeta.setLore(Arrays.asList(
                "§7Prijs per stuk: §f$" + String.format("%.2f", buyPrice),
                "§7Totale kosten: §c$" + String.format("%.2f", totalPrice),
                    "",
                "§7Jouw geld: §f$" + String.format("%.2f", economy.getBalance(player))
            ));
        } else {
            infoMeta.setDisplayName("§6Verkopen: " + amount + " NLSMP Munten");
            double totalGain = sellPrice * amount;
            infoMeta.setLore(Arrays.asList(
                "§7Prijs per stuk: §f$" + String.format("%.2f", sellPrice),
                "§7Totale opbrengst: §a$" + String.format("%.2f", totalGain),
                    "",
                "§7Jouw munten: §f" + getCoins(player)
            ));
        }
        infoItem.setItemMeta(infoMeta);
        inv.setItem(22, infoItem);

        // Confirm button
        ItemStack confirmItem = new ItemStack(Material.GREEN_CONCRETE);
        ItemMeta confirmMeta = confirmItem.getItemMeta();
        confirmMeta.setDisplayName("§a✓ Bevestigen");
        confirmItem.setItemMeta(confirmMeta);
        inv.setItem(AMOUNT_CONFIRM_SLOT, confirmItem);

        // Cancel button
        ItemStack cancelItem = new ItemStack(Material.RED_CONCRETE);
        ItemMeta cancelMeta = cancelItem.getItemMeta();
        cancelMeta.setDisplayName("§c✗ Annuleren");
        cancelItem.setItemMeta(cancelMeta);
        inv.setItem(AMOUNT_CANCEL_SLOT, cancelItem);

        player.openInventory(inv);
    }

    @EventHandler
    public void onInventoryClick(InventoryClickEvent event) {
        String title = event.getView().getTitle();

        if (!GUI_TITLE.equals(title) && !title.startsWith(BUY_TITLE_PREFIX) && !title.startsWith(SELL_TITLE_PREFIX) && !CONFIRM_TITLE.equals(title) && !COLOR_BLOCKS_MENU_TITLE.equals(title)) {
            return;
        }

        event.setCancelled(true);

        if (!(event.getWhoClicked() instanceof Player player)) {
            return;
        }

        ItemStack clicked = event.getCurrentItem();
        if (clicked == null || clicked.getType() == Material.AIR) {
            return;
        }

        if (COLOR_BLOCKS_MENU_TITLE.equals(title)) {
            handleColorBlocksMenuClick(player, clicked);
            return;
        }

        // Main shop menu
        if (GUI_TITLE.equals(title)) {
            if (clicked.getType() == Material.EMERALD) {
                openBuyAmountMenu(player);
            } else if (clicked.getType() == Material.REDSTONE) {
                openSellAmountMenu(player);
            }
            return;
        }

        // Buy amount menu
        if (title.startsWith(BUY_TITLE_PREFIX)) {
            handleAmountMenuClick(player, "buy", clicked, title);
            return;
        }

        // Sell amount menu
        if (title.startsWith(SELL_TITLE_PREFIX)) {
            handleAmountMenuClick(player, "sell", clicked, title);
            return;
        }

        // Confirm menu
        if (CONFIRM_TITLE.equals(title)) {
            int slot = event.getRawSlot();
            if (slot == AMOUNT_CONFIRM_SLOT) {
                String[] trans = retrieveTransactionData(player);
                if (trans != null) {
                    if ("buy".equals(trans[0])) {
                        executeMultiBuy(player, Integer.parseInt(trans[1]));
                    } else {
                        executeMultiSell(player, Integer.parseInt(trans[1]));
                    }
                }
                clearTransactionData(player);
            } else if (slot == AMOUNT_CANCEL_SLOT) {
                clearTransactionData(player);
                openShop(player);
            }
        }
    }

    private void handleAmountMenuClick(Player player, String type, ItemStack clicked, String title) {
        String uuid = player.getUniqueId().toString();
        int slot = player.getOpenInventory().getTopInventory().first(clicked);

        // Decrease buttons: -32 (19), -16 (20), -1 (21)
        if (slot == 19 || slot == 20 || slot == 21) {
            int current = playerSelectedAmounts.getOrDefault(uuid, 0);
            int delta = slot == 19 ? 32 : (slot == 20 ? 16 : 1);
            playerSelectedAmounts.put(uuid, Math.max(0, current - delta));
            if (type.equals("buy")) {
                openBuyAmountMenu(player);
            } else {
                openSellAmountMenu(player);
            }
            return;
        }

        // Display item (slot 22): Custom input
        if (slot == 22) {
            player.closeInventory();
            player.sendMessage("§7Typ een getal in de chat (0-64) of typ 'annuleer':");
            playerTransactions.put(uuid, new String[]{type, "awaiting_input"});
            return;
        }

        // Increase buttons: +1 (23), +16 (24), +32 (25)
        if (slot == 23 || slot == 24 || slot == 25) {
            int current = playerSelectedAmounts.getOrDefault(uuid, 0);
            int delta = slot == 23 ? 1 : (slot == 24 ? 16 : 32);
            playerSelectedAmounts.put(uuid, Math.min(64, current + delta));
            if (type.equals("buy")) {
                openBuyAmountMenu(player);
            } else {
                openSellAmountMenu(player);
            }
            return;
        }

        // Confirm button
        if (slot == AMOUNT_CONFIRM_SLOT) {
            int amount = playerSelectedAmounts.getOrDefault(uuid, 0);
            if (amount <= 0) {
                player.sendMessage("§cJe moet een aantal groter dan 0 kiezen.");
                return;
            }
            storeTransactionData(player, type, amount);
            openConfirmMenu(player, type, amount);
            return;
        }

        // Cancel button
        if (slot == AMOUNT_CANCEL_SLOT) {
            playerSelectedAmounts.remove(uuid);
            openShop(player);
        }
    }

    private void executeMultiBuy(Player player, int amount) {
        double totalCost = buyPrice * amount;

        if (!economy.has(player, totalCost)) {
            player.sendMessage("Je hebt niet genoeg geld. Nodig: $" + String.format("%.2f", totalCost));
            openShop(player);
            return;
        }

        if (!canFitCoins(player, amount)) {
            player.sendMessage("Je inventaris heeft niet genoeg ruimte voor " + amount + " munten.");
            openShop(player);
            return;
        }

        EconomyResponse response = economy.withdrawPlayer(player, totalCost);
        if (!response.transactionSuccess()) {
            player.sendMessage("Transactie mislukt: " + response.errorMessage);
            openShop(player);
            return;
        }

        giveCoins(player, amount);
        player.sendMessage("§aJe hebt " + amount + " NLSMP Munten gekocht voor $" + String.format("%.2f", totalCost));
        openShop(player);
    }

    private void executeMultiSell(Player player, int amount) {
        int current = getCoins(player);

        if (current < amount) {
            player.sendMessage("Je hebt maar " + current + " NLSMP Munten om te verkopen.");
            openShop(player);
            return;
        }

        int removed = removeCoins(player, amount);
        if (removed < amount) {
            player.sendMessage("Kon niet genoeg munten uit je inventaris verwijderen.");
            giveCoins(player, removed);
            openShop(player);
            return;
        }

        double totalGain = sellPrice * amount;
        EconomyResponse response = economy.depositPlayer(player, totalGain);
        if (!response.transactionSuccess()) {
            giveCoins(player, amount);
            player.sendMessage("Transactie mislukt: " + response.errorMessage);
            openShop(player);
            return;
        }

        coinSales.add(new SaleTransaction(
            player.getUniqueId(),
            player.getName(),
            amount,
            totalGain,
            Instant.now()
        ));

        if (coinSales.size() > MAX_SALE_TRANSACTIONS) {
            coinSales.remove(0);
        }

        player.sendMessage("§aJe hebt " + amount + " NLSMP Munten verkocht voor $" + String.format("%.2f", totalGain));
        openShop(player);
    }

    private void storeTransactionData(Player player, String type, int amount) {
        playerTransactions.put(player.getUniqueId().toString(), new String[]{type, String.valueOf(amount)});
    }

    private String[] retrieveTransactionData(Player player) {
        return playerTransactions.get(player.getUniqueId().toString());
    }

    private void clearTransactionData(Player player) {
        playerTransactions.remove(player.getUniqueId().toString());
    }

    private void sendSoldList(CommandSender sender, int page) {
        if (coinSales.isEmpty()) {
            sender.sendMessage("Er zijn nog geen munten verkocht.");
            return;
        }

        List<SaleTransaction> entries = new ArrayList<>(coinSales);
        entries.sort(Comparator.comparing(SaleTransaction::timestamp).reversed());

        int totalPages = Math.max(1, (int) Math.ceil(entries.size() / (double) SALES_PER_PAGE));
        int currentPage = Math.max(1, Math.min(page, totalPages));
        int fromIndex = (currentPage - 1) * SALES_PER_PAGE;
        int toIndex = Math.min(fromIndex + SALES_PER_PAGE, entries.size());

        sender.sendMessage("§6Verkochte transacties pagina " + currentPage + "/" + totalPages + " (§e" + entries.size() + "§6 totaal):");
        for (SaleTransaction entry : entries.subList(fromIndex, toIndex)) {
            sender.sendMessage("§7- §f" + Objects.requireNonNullElse(entry.playerName(), entry.playerId().toString())
                + "§7: §e" + entry.amount()
                + " §7coins, §a$" + String.format("%.2f", entry.totalGain())
                + " §7op " + SALE_TIME_FORMAT.format(entry.timestamp()));
        }

        if (totalPages > 1) {
            sender.sendMessage("§8Gebruik /nlsmpcoin soldlist <pagina> om andere pagina's te zien.");
        }
    }

    private void sendSalesLeaderboard(CommandSender sender, int page) {
        List<PlayerSales> leaderboard = buildInventoryLeaderboard();
        if (leaderboard.isEmpty()) {
            sender.sendMessage("Er zijn geen online spelers met NLSMP munten.");
            return;
        }

        int totalPages = Math.max(1, (int) Math.ceil(leaderboard.size() / (double) SALES_PER_PAGE));
        int currentPage = Math.max(1, Math.min(page, totalPages));
        int fromIndex = (currentPage - 1) * SALES_PER_PAGE;
        int toIndex = Math.min(fromIndex + SALES_PER_PAGE, leaderboard.size());

        sender.sendMessage("§6Coin inventory leaderboard pagina " + currentPage + "/" + totalPages + ":");
        for (int i = fromIndex; i < toIndex; i++) {
            PlayerSales entry = leaderboard.get(i);
            sender.sendMessage("§e#" + (i + 1) + " §f" + entry.playerName() + " §7- §a" + entry.totalSold() + " coins in inventory");
        }

        if (totalPages > 1) {
            sender.sendMessage("§8Gebruik /nlsmpcoin leaderboard <pagina> om andere pagina's te zien.");
        }
    }

    private List<PlayerSales> buildInventoryLeaderboard() {
        List<PlayerSales> leaderboard = new ArrayList<>();
        for (Player onlinePlayer : Bukkit.getOnlinePlayers()) {
            int totalCoins = getCoins(onlinePlayer);
            if (totalCoins <= 0) {
                continue;
            }

            leaderboard.add(new PlayerSales(onlinePlayer.getUniqueId(), onlinePlayer.getName(), totalCoins));
        }

        leaderboard.sort(Comparator.comparing(PlayerSales::totalSold).reversed());
        return leaderboard;
    }

    private record SaleTransaction(UUID playerId, String playerName, int amount, double totalGain, Instant timestamp) {
    }

    private record PlayerSales(UUID playerId, String playerName, int totalSold) {
    }

    @EventHandler
    public void onPlayerChat(AsyncPlayerChatEvent event) {
        Player player = event.getPlayer();
        String uuid = player.getUniqueId().toString();
        String[] trans = playerTransactions.get(uuid);

        if (trans == null || !"awaiting_input".equals(trans[1])) {
            return;
        }

        event.setCancelled(true);

        String input = event.getMessage().toLowerCase();
        if (input.equals("cancel") || input.equals("annuleer")) {
            String type = trans[0];
            player.sendMessage("§cGeannuleerd.");
            getServer().getScheduler().runTask(this, () -> {
                if (type.equals("buy")) {
                    openBuyAmountMenu(player);
                } else {
                    openSellAmountMenu(player);
                }
            });
            playerTransactions.remove(uuid);
            return;
        }

        try {
            int amount = Integer.parseInt(input);
            if (amount < 0) {
                player.sendMessage("§cAantal moet positief zijn.");
                return;
            }
            if (amount > 64) {
                player.sendMessage("§cMaximum aantal is 64.");
                return;
            }

            playerSelectedAmounts.put(uuid, amount);
            String type = trans[0];
            player.sendMessage("§aAantal ingesteld op " + amount + ".");
            
            getServer().getScheduler().runTask(this, () -> {
                if (type.equals("buy")) {
                    openBuyAmountMenu(player);
                } else {
                    openSellAmountMenu(player);
                }
            });
            playerTransactions.remove(uuid);
        } catch (NumberFormatException ex) {
            player.sendMessage("§cOngeldige invoer. Vul een getal in.");
        }
    }

    private int getCoins(Player player) {
        int total = 0;
        for (ItemStack item : player.getInventory().getContents()) {
            if (isCoinItem(item)) {
                total += item.getAmount();
            }
        }
        return total;
    }

    public int getCoinBalance(Player player) {
        return getCoins(player);
    }

    public double getEconomyBalance(Player player) {
        return economy.getBalance(player);
    }

    public int getSoldTransactionsCount() {
        return coinSales.size();
    }

    public int getLastSaleAmount(UUID playerId) {
        for (int i = coinSales.size() - 1; i >= 0; i--) {
            SaleTransaction sale = coinSales.get(i);
            if (sale.playerId().equals(playerId)) {
                return sale.amount();
            }
        }
        return 0;
    }

    public String getLeaderboardPlayerName(int position) {
        List<PlayerSales> leaderboard = buildInventoryLeaderboard();
        int index = position - 1;
        if (index < 0 || index >= leaderboard.size()) {
            return "-";
        }
        return leaderboard.get(index).playerName();
    }

    public int getLeaderboardPlayerSoldCoins(int position) {
        List<PlayerSales> leaderboard = buildInventoryLeaderboard();
        int index = position - 1;
        if (index < 0 || index >= leaderboard.size()) {
            return 0;
        }
        return leaderboard.get(index).totalSold();
    }

    private boolean canFitCoins(Player player, int amount) {
        int needed = Math.max(0, amount);
        if (needed == 0) {
            return true;
        }

        int capacity = 0;
        for (ItemStack item : player.getInventory().getStorageContents()) {
            if (item == null || item.getType() == Material.AIR) {
                capacity += MAX_STACK_SIZE;
                continue;
            }

            if (isCoinItem(item) && item.getAmount() < MAX_STACK_SIZE) {
                capacity += (MAX_STACK_SIZE - item.getAmount());
            }

            if (capacity >= needed) {
                return true;
            }
        }

        return capacity >= needed;
    }

    private void giveCoins(Player player, int amount) {
        int left = Math.max(0, amount);
        while (left > 0) {
            int batch = Math.min(MAX_STACK_SIZE, left);
            player.getInventory().addItem(createCoinItem(batch));
            left -= batch;
        }
    }

    private int removeCoins(Player player, int amount) {
        int remaining = Math.max(0, amount);
        ItemStack[] contents = player.getInventory().getContents();

        for (int slot = 0; slot < contents.length && remaining > 0; slot++) {
            ItemStack item = contents[slot];
            if (!isCoinItem(item)) {
                continue;
            }

            int stackAmount = item.getAmount();
            if (stackAmount <= remaining) {
                remaining -= stackAmount;
                player.getInventory().setItem(slot, null);
            } else {
                item.setAmount(stackAmount - remaining);
                player.getInventory().setItem(slot, item);
                remaining = 0;
            }
        }

        player.updateInventory();
        return amount - remaining;
    }

    private ItemStack createCoinItem(int amount) {
        ItemStack coin = new ItemStack(coinMaterial, Math.max(1, amount));
        ItemMeta meta = coin.getItemMeta();
        meta.setDisplayName(coinDisplayName);
        meta.setLore(coinLore);
        meta.getPersistentDataContainer().set(coinKey, PersistentDataType.BYTE, (byte) 1);
        coin.setItemMeta(meta);
        return coin;
    }

    private boolean isCoinItem(ItemStack item) {
        if (item == null || item.getType() == Material.AIR || item.getType() != coinMaterial) {
            return false;
        }

        ItemMeta meta = item.getItemMeta();
        if (meta == null) {
            return false;
        }

        Byte marker = meta.getPersistentDataContainer().get(coinKey, PersistentDataType.BYTE);
        return marker != null && marker == (byte) 1;
    }

    private void openVillagerShop(Player player, VillagerShop shop) {
        Merchant merchant = Bukkit.createMerchant("§6" + shop.displayName());
        merchant.setRecipes(shop.recipes());
        player.openMerchant(merchant, true);
    }

    private void ensureVillagerShopsLoaded() {
        if (villagerShops != null) {
            return;
        }

        try {
            villagerShops = createVillagerShops();
        } catch (Throwable ex) {
            getLogger().severe("Kon villager shops niet laden: " + ex.getMessage());
            villagerShops = new HashMap<>();
        }
    }

    private Map<String, VillagerShop> createVillagerShops() {
        Map<String, VillagerShop> shops = new HashMap<>();
        addConfiguredShop(shops, "gardener", "Gardener", "gardener.yml");
        addConfiguredShop(shops, "librarian", "Librarian", "librarian.yml");
        addConfiguredShop(shops, "wood", "Wood", "wood.yml");
        addConfiguredShop(shops, "armorer", "Armorer", "armorer.yml");
        addConfiguredShop(shops, "weaponsmith", "Weapon Smith", "weaponsmith.yml");
        addConfiguredShop(shops, "mystery", "Mystery Shop", "mystery.yml");
        addConfiguredShop(shops, "exotic", "Exotic Blocks", "exotic.yml");
        addConfiguredShop(shops, "color_wool", "Color Blocks - Wool", "color_wool.yml");
        addConfiguredShop(shops, "color_terracotta", "Color Blocks - Terracotta", "color_terracotta.yml");
        addConfiguredShop(shops, "color_concrete", "Color Blocks - Concrete", "color_concrete.yml");
        addConfiguredShop(shops, "color_glass", "Color Blocks - Stained Glass", "color_glass.yml");
        addConfiguredShop(shops, "color_carpet", "Color Blocks - Carpet", "color_carpet.yml");
        addConfiguredShop(shops, "color_concrete_powder", "Color Blocks - Concrete Powder", "color_concrete_powder.yml");
        return shops;
    }

    private void addConfiguredShop(Map<String, VillagerShop> shops, String key, String defaultDisplayName, String fileName) {
        File shopFile = new File(new File(getDataFolder(), SHOPS_FOLDER), fileName);
        FileConfiguration fileConfig = YamlConfiguration.loadConfiguration(shopFile);
        String displayName = fileConfig.getString("display-name", defaultDisplayName);
        List<MerchantRecipe> recipes = loadRecipesFromConfig(fileConfig, fileName);
        shops.put(key, new VillagerShop(displayName, recipes));
    }

    private List<MerchantRecipe> loadRecipesFromConfig(FileConfiguration fileConfig, String fileName) {
        List<MerchantRecipe> recipes = new ArrayList<>();
        List<Map<?, ?>> entries = fileConfig.getMapList("items");

        for (Map<?, ?> entry : entries) {
            int coinCost = getIntValue(entry.get("coin-cost"), 1);
            ItemStack result = createShopItemFromConfig(entry);
            if (result == null) {
                getLogger().warning("Ongeldige shop item in " + fileName + ": " + entry);
                continue;
            }

            addRecipe(recipes, result, coinCost);
        }

        return recipes;
    }

    private void openColorBlocksCategoryMenu(Player player) {
        Inventory inv = Bukkit.createInventory(null, 27, COLOR_BLOCKS_MENU_TITLE);

        inv.setItem(10, createNamedItem(Material.WHITE_WOOL, 1, "§fWool", Collections.singletonList("§7Open wol blokken")));
        inv.setItem(11, createNamedItem(Material.TERRACOTTA, 1, "§6Terracotta", Collections.singletonList("§7Open terracotta blokken")));
        inv.setItem(12, createNamedItem(Material.WHITE_CONCRETE, 1, "§fConcrete", Collections.singletonList("§7Open concrete blokken")));
        inv.setItem(14, createNamedItem(Material.WHITE_STAINED_GLASS, 1, "§bStained Glass", Collections.singletonList("§7Open stained glass blokken")));
        inv.setItem(15, createNamedItem(Material.WHITE_CARPET, 1, "§fCarpet", Collections.singletonList("§7Open carpet blokken")));
        inv.setItem(16, createNamedItem(Material.WHITE_CONCRETE_POWDER, 1, "§7Concrete Powder", Collections.singletonList("§7Open concrete powder blokken")));

        player.openInventory(inv);
    }

    private void handleColorBlocksMenuClick(Player player, ItemStack clicked) {
        String key = null;
        Material type = clicked.getType();

        if (type == Material.WHITE_WOOL) {
            key = "color_wool";
        } else if (type == Material.TERRACOTTA) {
            key = "color_terracotta";
        } else if (type == Material.WHITE_CONCRETE) {
            key = "color_concrete";
        } else if (type == Material.WHITE_STAINED_GLASS) {
            key = "color_glass";
        } else if (type == Material.WHITE_CARPET) {
            key = "color_carpet";
        } else if (type == Material.WHITE_CONCRETE_POWDER) {
            key = "color_concrete_powder";
        }

        if (key == null) {
            return;
        }

        ensureVillagerShopsLoaded();
        VillagerShop shop = villagerShops.get(key);
        if (shop != null) {
            openVillagerShop(player, shop);
        } else {
            player.sendMessage("§cDeze color-categorie is niet beschikbaar.");
        }
    }

    private ItemStack createShopItemFromConfig(Map<?, ?> entry) {
        String type = getStringValue(entry.get("type"), "material").toLowerCase();

        if ("material".equals(type)) {
            String materialName = getStringValue(entry.get("material"), "");
            Material material = Material.matchMaterial(materialName);
            if (material == null || !material.isItem()) {
                return null;
            }

            int amount = getIntValue(entry.get("amount"), 1);
            return new ItemStack(material, Math.max(1, amount));
        }

        if (!"custom".equals(type)) {
            return null;
        }

        String customType = getStringValue(entry.get("custom-type"), "").toLowerCase();
        switch (customType) {
            case "enchanted-book" -> {
                String displayName = getStringValue(entry.get("display-name"), "Book");
                String enchantmentName = getStringValue(entry.get("enchantment"), "");
                Enchantment enchantment = resolveEnchantment(enchantmentName);
                if (enchantment == null) {
                    return null;
                }
                int level = getIntValue(entry.get("level"), 1);
                return createEnchantedBook(displayName, enchantment, level);
            }
            case "spawn-egg" -> {
                String preferredMaterial = getStringValue(entry.get("preferred-material"), "ZOMBIE_SPAWN_EGG");
                String entityName = getStringValue(entry.get("entity-type"), "ZOMBIE");
                int amount = getIntValue(entry.get("amount"), 1);
                EntityType entityType;
                try {
                    entityType = EntityType.valueOf(entityName.toUpperCase());
                } catch (IllegalArgumentException ex) {
                    return null;
                }
                return createCustomSpawnEgg(preferredMaterial, entityType, amount);
            }
            case "turtle-potion" -> {
                return createTurtlePotion();
            }
            case "legendary-sword" -> {
                return createLegendarySword();
            }
            case "mace" -> {
                return createMace();
            }
            case "spear" -> {
                return createSpear();
            }
            case "bow" -> {
                return createBow();
            }
            case "trident" -> {
                return createTrident();
            }
            case "bad-omen-v" -> {
                return createBadOmenV();
            }
            case "bolt-trim" -> {
                return createBoltTrim();
            }
            case "zweep" -> {
                return createZweep();
            }
            default -> {
                return null;
            }
        }
    }

    private Enchantment resolveEnchantment(String enchantmentName) {
        if (enchantmentName == null || enchantmentName.isBlank()) {
            return null;
        }

        Enchantment enchantment = Enchantment.getByName(enchantmentName.toUpperCase());
        if (enchantment != null) {
            return enchantment;
        }

        return Enchantment.getByKey(NamespacedKey.minecraft(enchantmentName.toLowerCase()));
    }

    private String getStringValue(Object rawValue, String fallback) {
        if (rawValue == null) {
            return fallback;
        }
        return String.valueOf(rawValue);
    }

    private int getIntValue(Object rawValue, int fallback) {
        if (rawValue == null) {
            return fallback;
        }
        if (rawValue instanceof Number number) {
            return number.intValue();
        }

        try {
            return Integer.parseInt(String.valueOf(rawValue));
        } catch (NumberFormatException ex) {
            return fallback;
        }
    }

    private void ensureShopConfigFiles() {
        File shopsDir = new File(getDataFolder(), SHOPS_FOLDER);
        if (!shopsDir.exists() && !shopsDir.mkdirs()) {
            getLogger().warning("Kon shops map niet maken: " + shopsDir.getAbsolutePath());
        }

        for (String fileName : DEFAULT_SHOP_FILES) {
            String resourcePath = SHOPS_FOLDER + "/" + fileName;
            File targetFile = new File(shopsDir, fileName);
            if (!targetFile.exists()) {
                saveResource(resourcePath, false);
            }
        }
    }

    private void addRecipe(List<MerchantRecipe> recipes, String materialName, int amount, int coinCost) {
        Material material = Material.matchMaterial(materialName);
        if (material == null || !material.isItem()) {
            getLogger().warning("Item niet gevonden voor shop recipe: " + materialName + ". Recipe wordt overgeslagen.");
            return;
        }

        addRecipe(recipes, new ItemStack(material, Math.max(1, amount)), coinCost);
    }

    private void addRecipe(List<MerchantRecipe> recipes, ItemStack result, int coinCost) {
        ItemStack payment = createCoinItem(Math.max(1, coinCost));
        MerchantRecipe recipe = new MerchantRecipe(result, Integer.MAX_VALUE);
        recipe.setExperienceReward(false);
        recipe.addIngredient(payment);
        recipes.add(recipe);
    }

    private ItemStack createCustomSpawnEgg(String preferredMaterial, EntityType fallbackEntityType) {
        return createCustomSpawnEgg(preferredMaterial, fallbackEntityType, 1);
    }

    private ItemStack createCustomSpawnEgg(String preferredMaterial, EntityType fallbackEntityType, int amount) {
        Material chosen = Material.matchMaterial(preferredMaterial);
        ItemStack egg;
        if (chosen != null && chosen.isItem()) {
            egg = new ItemStack(chosen, Math.max(1, amount));
        } else {
            egg = new ItemStack(Material.ZOMBIE_SPAWN_EGG, Math.max(1, amount));
            ItemMeta meta = egg.getItemMeta();
            if (meta instanceof SpawnEggMeta spawnEggMeta) {
                spawnEggMeta.setSpawnedType(fallbackEntityType);
                egg.setItemMeta(spawnEggMeta);
            }
        }
        return egg;
    }

    private ItemStack createTurtlePotion() {
        ItemStack potion = new ItemStack(Material.POTION);
        ItemMeta meta = potion.getItemMeta();
        if (meta instanceof PotionMeta potionMeta) {
            potionMeta.setDisplayName("§aTurtle Potion");
            potionMeta.addCustomEffect(new PotionEffect(PotionEffectType.RESISTANCE, 20 * 90, 1), true);
            potionMeta.setColor(Color.fromRGB(128, 128, 0));
            potion.setItemMeta(potionMeta);
            return potion;
        }

        meta.setDisplayName("§aTurtle Potion");
        potion.setItemMeta(meta);
        return potion;
    }

    private ItemStack createLegendarySword() {
        ItemStack sword = new ItemStack(Material.NETHERITE_SWORD);
        ItemMeta meta = sword.getItemMeta();
        meta.setDisplayName("§cSword");
        meta.addEnchant(Enchantment.SHARPNESS, 5, true);
        meta.addEnchant(Enchantment.UNBREAKING, 3, true);
        meta.addEnchant(Enchantment.MENDING, 1, true);
        meta.addItemFlags(ItemFlag.HIDE_ENCHANTS);
        sword.setItemMeta(meta);
        return sword;
    }

    private ItemStack createMace() {
        Material mace = Material.matchMaterial("MACE");
        if (mace == null) {
            return createNamedItem(Material.IRON_AXE, 1, "§6Mace", Arrays.asList("§7Fallback item voor oudere versies"));
        }

        ItemStack item = new ItemStack(mace);
        ItemMeta meta = item.getItemMeta();
        meta.setDisplayName("§6Mace");
        meta.addEnchant(Enchantment.SHARPNESS, 5, true);
        meta.addEnchant(Enchantment.SMITE, 5, true);
        meta.addItemFlags(ItemFlag.HIDE_ENCHANTS);
        item.setItemMeta(meta);
        return item;
    }

    private ItemStack createSpear() {
        ItemStack spear = new ItemStack(Material.TRIDENT);
        ItemMeta meta = spear.getItemMeta();
        meta.setDisplayName("§bSpear");
        meta.addEnchant(Enchantment.IMPALING, 5, true);
        meta.addEnchant(Enchantment.LOYALTY, 3, true);
        meta.addItemFlags(ItemFlag.HIDE_ENCHANTS);
        spear.setItemMeta(meta);
        return spear;
    }

    private ItemStack createBow() {
        ItemStack bow = new ItemStack(Material.BOW);
        ItemMeta meta = bow.getItemMeta();
        meta.setDisplayName("§dBow");
        meta.addEnchant(Enchantment.POWER, 5, true);
        meta.addEnchant(Enchantment.INFINITY, 1, true);
        meta.addEnchant(Enchantment.UNBREAKING, 3, true);
        meta.addItemFlags(ItemFlag.HIDE_ENCHANTS);
        bow.setItemMeta(meta);
        return bow;
    }

    private ItemStack createTrident() {
        ItemStack trident = new ItemStack(Material.TRIDENT);
        ItemMeta meta = trident.getItemMeta();
        meta.setDisplayName("§3Trident");
        meta.addEnchant(Enchantment.IMPALING, 5, true);
        meta.addEnchant(Enchantment.RIPTIDE, 3, true);
        meta.addEnchant(Enchantment.UNBREAKING, 3, true);
        meta.addItemFlags(ItemFlag.HIDE_ENCHANTS);
        trident.setItemMeta(meta);
        return trident;
    }

    private ItemStack createBadOmenV() {
        Material bottle = Material.matchMaterial("OMINOUS_BOTTLE");
        ItemStack item;
        if (bottle != null) {
            item = new ItemStack(bottle);
        } else {
            item = new ItemStack(Material.POTION);
        }

        ItemMeta meta = item.getItemMeta();
        meta.setDisplayName("§5Bad Omen V");
        meta.setLore(Collections.singletonList("§7Sterkte: V"));
        item.setItemMeta(meta);
        return item;
    }

    private ItemStack createBoltTrim() {
        ItemStack template = new ItemStack(Material.NETHERITE_UPGRADE_SMITHING_TEMPLATE);
        ItemMeta meta = template.getItemMeta();
        meta.setDisplayName("§eBolt Armor Trim");
        meta.setLore(Collections.singletonList("§7Custom trim voucher"));
        template.setItemMeta(meta);
        return template;
    }

    private ItemStack createZweep() {
        ItemStack whip = new ItemStack(Material.LEAD);
        ItemMeta meta = whip.getItemMeta();
        meta.setDisplayName("§6Zweep");
        meta.addEnchant(Enchantment.KNOCKBACK, 2, true);
        meta.addEnchant(Enchantment.UNBREAKING, 3, true);
        meta.addItemFlags(ItemFlag.HIDE_ENCHANTS);
        whip.setItemMeta(meta);
        return whip;
    }

    private ItemStack createEnchantedBook(String displayName, Enchantment enchantment, int level) {
        ItemStack book = new ItemStack(Material.ENCHANTED_BOOK);
        ItemMeta baseMeta = book.getItemMeta();
        if (!(baseMeta instanceof EnchantmentStorageMeta meta)) {
            return book;
        }

        meta.setDisplayName("§b" + displayName);
        meta.addStoredEnchant(enchantment, level, true);
        meta.addItemFlags(ItemFlag.HIDE_ENCHANTS);
        book.setItemMeta(meta);
        return book;
    }

    private ItemStack createNamedItem(Material material, int amount, String displayName, List<String> lore) {
        ItemStack item = new ItemStack(material, Math.max(1, amount));
        ItemMeta meta = item.getItemMeta();
        meta.setDisplayName(displayName);
        if (lore != null && !lore.isEmpty()) {
            meta.setLore(lore);
        }
        item.setItemMeta(meta);
        return item;
    }

    private record VillagerShop(String displayName, List<MerchantRecipe> recipes) {
    }
}
