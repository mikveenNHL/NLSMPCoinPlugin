package nl.nlsmp.coin;

import me.clip.placeholderapi.expansion.PlaceholderExpansion;
import org.bukkit.OfflinePlayer;
import org.bukkit.entity.Player;

import java.util.Locale;
import java.util.UUID;

public final class NLSMPCoinPlaceholderExpansion extends PlaceholderExpansion {
    private final NLSMPCoinPlugin plugin;

    public NLSMPCoinPlaceholderExpansion(NLSMPCoinPlugin plugin) {
        this.plugin = plugin;
    }

    @Override
    public String getIdentifier() {
        return "nlsmpcoin";
    }

    @Override
    public String getAuthor() {
        return "NLSMP";
    }

    @Override
    public String getVersion() {
        return plugin.getDescription().getVersion();
    }

    @Override
    public boolean persist() {
        return true;
    }

    @Override
    public String onRequest(OfflinePlayer player, String params) {
        String key = params.toLowerCase(Locale.ROOT);

        if (key.startsWith("top_")) {
            String[] parts = key.split("_");
            if (parts.length == 3) {
                int position;
                try {
                    position = Integer.parseInt(parts[1]);
                } catch (NumberFormatException ex) {
                    return null;
                }

                if (parts[2].equals("name")) {
                    return plugin.getLeaderboardPlayerName(position);
                }

                if (parts[2].equals("coins")) {
                    return String.valueOf(plugin.getLeaderboardPlayerSoldCoins(position));
                }
            }
        }

        if (key.equals("sold_transactions")) {
            return String.valueOf(plugin.getSoldTransactionsCount());
        }

        if (player == null || !player.isOnline()) {
            return "0";
        }

        Player onlinePlayer = player.getPlayer();
        if (onlinePlayer == null) {
            return "0";
        }

        if (key.equals("balance")) {
            return String.valueOf(plugin.getCoinBalance(onlinePlayer));
        }

        if (key.equals("money")) {
            return String.format("%.2f", plugin.getEconomyBalance(onlinePlayer));
        }

        if (key.equals("last_sale_amount")) {
            UUID playerId = player.getUniqueId();
            return String.valueOf(plugin.getLastSaleAmount(playerId));
        }

        return null;
    }
}
