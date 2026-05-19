package nl.nlsmp.coin;

import net.milkbowl.vault.economy.Economy;
import net.milkbowl.vault.economy.EconomyResponse;
import org.bukkit.Bukkit;
import org.bukkit.Material;
import org.bukkit.NamespacedKey;
import org.bukkit.command.Command;
import org.bukkit.command.CommandSender;
import org.bukkit.command.TabExecutor;
import org.bukkit.configuration.file.FileConfiguration;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.Listener;
import org.bukkit.event.inventory.InventoryClickEvent;
import org.bukkit.event.player.AsyncPlayerChatEvent;
import org.bukkit.inventory.Inventory;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.meta.ItemMeta;
import org.bukkit.persistence.PersistentDataType;
import org.bukkit.plugin.RegisteredServiceProvider;
import org.bukkit.plugin.java.JavaPlugin;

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
    private static final int AMOUNT_CONFIRM_SLOT = 38;
    private static final int AMOUNT_CANCEL_SLOT = 42;
    private static final int MAX_STACK_SIZE = 64;
    private static final int MAX_SALE_TRANSACTIONS = 100;
    private static final int SALES_PER_PAGE = 20;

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
    private static final DateTimeFormatter SALE_TIME_FORMAT = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss").withZone(ZoneId.systemDefault());

    @Override
    public void onEnable() {
        saveDefaultConfig();

        loadSettings();

        coinKey = new NamespacedKey(this, "nlsmp_coin");
        transactionKey = new NamespacedKey(this, "transaction_data");
        playerTransactions = new HashMap<>();
        playerSelectedAmounts = new HashMap<>();
        coinSales = new ArrayList<>();

        if (!setupEconomy()) {
            getLogger().severe("Vault economy niet gevonden. Plugin wordt uitgeschakeld.");
            getServer().getPluginManager().disablePlugin(this);
            return;
        }

        getServer().getPluginManager().registerEvents(this, this);

        Objects.requireNonNull(getCommand("coinshop"), "coinshop command ontbreekt in plugin.yml").setExecutor(this);
        Objects.requireNonNull(getCommand("coinshopopen"), "coinshopopen command ontbreekt in plugin.yml").setExecutor(this);
        Objects.requireNonNull(getCommand("nlsmpcoin"), "nlsmpcoin command ontbreekt in plugin.yml").setExecutor(this);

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

        if (cmd.equals("nlsmpcoin")) {
            if (args.length == 0) {
                sender.sendMessage("Gebruik: /nlsmpcoin balance | add <speler> <aantal> | remove <speler> <aantal> | soldlist");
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

            if (!sender.hasPermission("nlsmpcoin.admin")) {
                sender.sendMessage("Geen toestemming.");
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

        return false;
    }

    @Override
    public List<String> onTabComplete(CommandSender sender, Command command, String alias, String[] args) {
        if (!command.getName().equalsIgnoreCase("nlsmpcoin")) {
            return Collections.emptyList();
        }

        if (args.length == 1) {
            return Arrays.asList("balance", "add", "remove", "soldlist");
        }

        if (args.length == 2 && args[0].equalsIgnoreCase("soldlist")) {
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

        if (!GUI_TITLE.equals(title) && !title.startsWith(BUY_TITLE_PREFIX) && !title.startsWith(SELL_TITLE_PREFIX) && !CONFIRM_TITLE.equals(title)) {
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

    private record SaleTransaction(UUID playerId, String playerName, int amount, double totalGain, Instant timestamp) {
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
}
