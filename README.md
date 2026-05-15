# NLSMPCoinPlugin

Spigot/Paper plugin with a custom currency called NLSMP Coin.
Players can buy and sell physical coin items in an inventory GUI using Vault economy money.

Coins are real inventory items tagged with plugin data, so players can store, move and trade them.

## Commands

- /coinshop
- /nlsmpcoin balance
- /nlsmpcoin add <player> <amount>
- /nlsmpcoin remove <player> <amount>

## Permissions

- nlsmpcoin.admin

## Coin Item

The coin item is configurable in `config.yml`:

- coin-item.material (default: GOLD_NUGGET)
- coin-item.display-name
- coin-item.lore

Only items tagged by this plugin count as real NLSMP Coins.

## Build

Use Maven to build:

mvn clean package

The jar will be in target/.

## Requirements

- Paper/Spigot 1.20+
- Vault
- Any economy plugin (the same one used by EconomyShopGUI)
