
package cats.surroundPatch;

import dev.jorel.commandapi.CommandAPICommand;
import dev.jorel.commandapi.CommandPermission;
import dev.jorel.commandapi.arguments.BooleanArgument;
import dev.jorel.commandapi.arguments.IntegerArgument;
import dev.jorel.commandapi.arguments.MultiLiteralArgument;
import dev.jorel.commandapi.arguments.StringArgument;
import dev.jorel.commandapi.executors.CommandExecutor;
import org.bukkit.Bukkit;
import org.bukkit.Material;
import org.bukkit.block.Block;
import org.bukkit.command.CommandSender;
import org.bukkit.configuration.file.FileConfiguration;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.block.BlockBreakEvent;
import org.bukkit.event.block.BlockPlaceEvent;
import org.bukkit.event.player.PlayerQuitEvent;
import org.bukkit.plugin.java.JavaPlugin;
import org.bukkit.util.BoundingBox;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.UUID;

public final class SurroundPatch extends JavaPlugin implements Listener {
    private final Map<UUID, Integer> lastAttempt = new HashMap<>();
    private final Map<BlockKey, BrokenBlock> brokenBlocks = new HashMap<>();

    private record BlockKey(UUID world, int x, int y, int z) {}
    private record BrokenBlock(Material material, int unlockTick) {}

    @Override
    public void onEnable() {
        setupConfig();
        Bukkit.getPluginManager().registerEvents(this, this);
        registerCommands();
        getLogger().info("SurroundPatch enabled.");
    }

    @Override
    public void onDisable() {
        lastAttempt.clear();
        brokenBlocks.clear();
    }

    private void setupConfig() {
        FileConfiguration config = getConfig();
        setDefault(config, "surround.enabled", true);
        setDefault(config, "surround.delay-ticks", 10);
        setDefault(config, "surround.strict", false);
        setDefault(config, "surround.filter-mode", "ALL");
        setDefault(config, "surround.blocks", defaultBlocks());
        setDefault(config, "replace.enabled", true);
        setDefault(config, "replace.delay-ticks", 10);
        setDefault(config, "replace.strict", false);
        setDefault(config, "replace.filter-mode", "ALL");
        setDefault(config, "replace.blocks", defaultBlocks());
        config.options().copyDefaults(true);
        saveConfig();
    }

    private void setDefault(FileConfiguration config, String path, Object value) {
        if (!config.contains(path)) config.addDefault(path, value);
    }

    private List<String> defaultBlocks() {
        return List.of(
                "OBSIDIAN",
                "ENDER_CHEST",
                "CRYING_OBSIDIAN",
                "RESPAWN_ANCHOR",
                "BEDROCK",
                "END_PORTAL_FRAME",
                "REINFORCED_DEEPSLATE",
                "ANCIENT_DEBRIS",
                "NETHERITE_BLOCK",
                "BARRIER",
                "COMMAND_BLOCK",
                "CHAIN_COMMAND_BLOCK",
                "REPEATING_COMMAND_BLOCK",
                "STRUCTURE_BLOCK",
                "JIGSAW",
                "END_GATEWAY",
                "END_PORTAL"
        );
    }

    @EventHandler(priority = EventPriority.HIGHEST, ignoreCancelled = true)
    public void onBlockPlace(BlockPlaceEvent event) {
        Player player = event.getPlayer();
        Block block = event.getBlockPlaced();

        if (!isSurroundPosition(player, block)) return;

        int now = Bukkit.getCurrentTick();
        boolean cancel = false;
        Material placedMaterial = block.getType();

        if (getConfig().getBoolean("surround.enabled")
                && passesFilter("surround", placedMaterial)) {
            UUID uuid = player.getUniqueId();
            Integer previous = lastAttempt.get(uuid);
            int delay = getConfig().getInt("surround.delay-ticks", 10);

            if (previous != null && now - previous < delay) {
                cancel = true;
                if (getConfig().getBoolean("surround.strict")) {
                    lastAttempt.put(uuid, now);
                }
            } else {
                lastAttempt.put(uuid, now);
            }
        }

        BlockKey key = getKey(block);

        if (getConfig().getBoolean("replace.enabled")) {
            BrokenBlock broken = brokenBlocks.get(key);

            if (broken != null) {
                if (passesFilter("replace", broken.material())) {
                    int delay = getConfig().getInt("replace.delay-ticks", 10);

                    if (now - broken.unlockTick() < 0) {
                        cancel = true;
                        if (getConfig().getBoolean("replace.strict")) {
                            brokenBlocks.put(key, new BrokenBlock(broken.material(), now + delay));
                        }
                    } else {
                        brokenBlocks.remove(key);
                    }
                } else {
                    brokenBlocks.remove(key);
                }
            }
        }

        if (cancel) event.setCancelled(true);
    }

    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void onBlockBreak(BlockBreakEvent event) {
        if (!getConfig().getBoolean("replace.enabled")) return;

        Player player = event.getPlayer();
        Block block = event.getBlock();

        if (!isSurroundPosition(player, block)) return;

        Material material = block.getType();

        if (!passesFilter("replace", material)) return;

        int now = Bukkit.getCurrentTick();

        brokenBlocks.entrySet().removeIf(
                entry -> now - entry.getValue().unlockTick() >= 0
        );

        int delay = getConfig().getInt("replace.delay-ticks", 10);

        brokenBlocks.put(
                getKey(block),
                new BrokenBlock(material, now + delay)
        );
    }

    @EventHandler
    public void onQuit(PlayerQuitEvent event) {
        lastAttempt.remove(event.getPlayer().getUniqueId());
    }

    private boolean isSurroundPosition(Player player, Block block) {
        if (!player.getWorld().equals(block.getWorld())) return false;
        BoundingBox box = player.getBoundingBox();
        int minX = (int) Math.floor(box.getMinX() + 0.0000001);
        int maxX = (int) Math.floor(box.getMaxX() - 0.0000001);
        int minZ = (int) Math.floor(box.getMinZ() + 0.0000001);
        int maxZ = (int) Math.floor(box.getMaxZ() - 0.0000001);
        double y = player.getY();
        int baseY = (int) Math.floor(y);
        if (y - baseY > 0.8) baseY++;
        int x = block.getX();
        int by = block.getY();
        int z = block.getZ();
        boolean inside = x >= minX - 1 && x <= maxX + 1 &&
                z >= minZ - 1 && z <= maxZ + 1;
        boolean perimeter = x == minX - 1 || x == maxX + 1 ||
                z == minZ - 1 || z == maxZ + 1;
        return inside && perimeter && (by == baseY || by == baseY - 1);
    }

    private BlockKey getKey(Block block) {
        return new BlockKey(
                block.getWorld().getUID(),
                block.getX(),
                block.getY(),
                block.getZ()
        );
    }

    private boolean passesFilter(String section, Material material) {
        String mode = getConfig()
                .getString(section + ".filter-mode", "ALL")
                .toUpperCase(Locale.ROOT);

        List<String> blocks = getConfig().getStringList(section + ".blocks");

        boolean contains = blocks.stream()
                .anyMatch(name -> name.equalsIgnoreCase(material.name()));

        return switch (mode) {
            case "WHITELIST" -> contains;
            case "BLACKLIST" -> !contains;
            default -> true;
        };
    }

    private void registerCommands() {
        CommandAPICommand surroundBlocks = new CommandAPICommand("blocks")
                .withSubcommand(blockCommand("add", "surround", true))
                .withSubcommand(blockCommand("remove", "surround", false))
                .withSubcommand(simpleCommand("list", (sender, args) -> listBlocks(sender, "surround")))
                .withSubcommand(simpleCommand("clear", (sender, args) -> clearBlocks(sender, "surround")));

        CommandAPICommand replaceBlocks = new CommandAPICommand("blocks")
                .withSubcommand(blockCommand("add", "replace", true))
                .withSubcommand(blockCommand("remove", "replace", false))
                .withSubcommand(simpleCommand("list", (sender, args) -> listBlocks(sender, "replace")))
                .withSubcommand(simpleCommand("clear", (sender, args) -> clearBlocks(sender, "replace")));

        CommandAPICommand surround = new CommandAPICommand("surround")
                .withSubcommand(booleanCommand("enabled", "surround.enabled"))
                .withSubcommand(integerCommand("delay", "surround.delay-ticks"))
                .withSubcommand(booleanCommand("strict", "surround.strict"))
                .withSubcommand(filterCommand("surround"))
                .withSubcommand(surroundBlocks);

        CommandAPICommand replace = new CommandAPICommand("replace")
                .withSubcommand(booleanCommand("enabled", "replace.enabled"))
                .withSubcommand(integerCommand("delay", "replace.delay-ticks"))
                .withSubcommand(booleanCommand("strict", "replace.strict"))
                .withSubcommand(filterCommand("replace"))
                .withSubcommand(replaceBlocks);

        new CommandAPICommand("surroundpatch")
                .withAliases("sp")
                .withPermission(CommandPermission.OP)
                .withSubcommand(surround)
                .withSubcommand(replace)
                .withSubcommand(simpleCommand("list", (sender, args) -> listSettings(sender)))
                .withSubcommand(simpleCommand("reload", (sender, args) -> reloadSettings(sender)))
                .executes((CommandExecutor) (sender, args) -> showHelp(sender))
                .register();
    }

    private CommandAPICommand simpleCommand(String name, CommandExecutor executor) {
        return new CommandAPICommand(name).executes(executor);
    }

    private CommandAPICommand booleanCommand(String name, String path) {
        CommandExecutor executor = (sender, args) ->
                setBoolean(sender, path, (Boolean) args.get("value"));

        return new CommandAPICommand(name)
                .withArguments(new BooleanArgument("value"))
                .executes(executor);
    }

    private CommandAPICommand integerCommand(String name, String path) {
        CommandExecutor executor = (sender, args) ->
                setInteger(sender, path, (Integer) args.get("ticks"));

        return new CommandAPICommand(name)
                .withArguments(new IntegerArgument("ticks", 0))
                .executes(executor);
    }

    private CommandAPICommand filterCommand(String section) {
        CommandExecutor executor = (sender, args) ->
                setFilter(sender, section, (String) args.get("mode"));

        return new CommandAPICommand("filter")
                .withArguments(new MultiLiteralArgument(
                        "mode",
                        "ALL",
                        "WHITELIST",
                        "BLACKLIST"
                ))
                .executes(executor);
    }

    private CommandAPICommand blockCommand(String name, String section, boolean add) {
        CommandExecutor executor = (sender, args) -> {
            String material = (String) args.get("material");

            if (add) {
                addBlock(sender, material, section);
            } else {
                removeBlock(sender, material, section);
            }
        };

        return new CommandAPICommand(name)
                .withArguments(new StringArgument("material"))
                .executes(executor);
    }

    private void setBoolean(CommandSender sender, String path, boolean value) {
        getConfig().set(path, value);

        if (!value && path.equals("surround.enabled")) {
            lastAttempt.clear();
        }

        if (!value && path.equals("replace.enabled")) {
            brokenBlocks.clear();
        }

        saveConfig();
        sender.sendMessage("§a" + path + " set to " + value + ".");
    }

    private void setInteger(CommandSender sender, String path, int value) {
        getConfig().set(path, value);
        saveConfig();
        sender.sendMessage("§a" + path + " set to " + value + " ticks.");
    }

    private void setFilter(CommandSender sender, String section, String mode) {
        getConfig().set(section + ".filter-mode", mode);
        saveConfig();
        sender.sendMessage("§a" + section + " filter mode set to " + mode + ".");
    }

    private void listSettings(CommandSender sender) {
        sender.sendMessage("?6SurroundPatch settings:");

        for (String section : List.of("surround", "replace")) {
            sender.sendMessage("?e" + section + ":");
            sender.sendMessage("?7  enabled: ?f" + getConfig().getBoolean(section + ".enabled"));
            sender.sendMessage("?7  delay-ticks: ?f" + getConfig().getInt(section + ".delay-ticks"));
            sender.sendMessage("?7  strict: ?f" + getConfig().getBoolean(section + ".strict"));
            sender.sendMessage("?7  filter-mode: ?f" + getConfig().getString(section + ".filter-mode"));
            sender.sendMessage("?7  blocks: ?f" + String.join(", ", getConfig().getStringList(section + ".blocks")));
        }
    }

    private void reloadSettings(CommandSender sender) {
        reloadConfig();
        setupConfig();
        lastAttempt.clear();
        brokenBlocks.clear();
        sender.sendMessage("§aConfiguration reloaded.");
    }

    private void addBlock(CommandSender sender, String blockName, String section) {
        Material material = Material.matchMaterial(blockName.toUpperCase(Locale.ROOT));

        if (material == null || !material.isBlock()) {
            sender.sendMessage("§cInvalid block: " + blockName);
            return;
        }

        List<String> blocks = new ArrayList<>(getConfig().getStringList(section + ".blocks"));

        if (blocks.stream().anyMatch(name -> name.equalsIgnoreCase(material.name()))) {
            sender.sendMessage("§cBlock is already in the list.");
            return;
        }

        blocks.add(material.name());
        getConfig().set(section + ".blocks", blocks);
        saveConfig();
        sender.sendMessage("§aAdded " + material.name() + " to " + section + ".");
    }

    private void removeBlock(CommandSender sender, String blockName, String section) {
        Material material = Material.matchMaterial(blockName.toUpperCase(Locale.ROOT));

        if (material == null || !material.isBlock()) {
            sender.sendMessage("§cInvalid block: " + blockName);
            return;
        }

        List<String> blocks = new ArrayList<>(getConfig().getStringList(section + ".blocks"));

        boolean removed = blocks.removeIf(name -> name.equalsIgnoreCase(material.name()));

        if (!removed) {
            sender.sendMessage("§cBlock is not in the list.");
            return;
        }

        getConfig().set(section + ".blocks", blocks);
        saveConfig();
        sender.sendMessage("§aRemoved " + material.name() + " from " + section + ".");
    }

    private void listBlocks(CommandSender sender, String section) {
        List<String> blocks = getConfig().getStringList(section + ".blocks");

        sender.sendMessage("§6" + section + " block list:");

        if (blocks.isEmpty()) {
            sender.sendMessage("§7The list is empty.");
            return;
        }

        sender.sendMessage("§f" + String.join("§7, §f", blocks));
    }

    private void clearBlocks(CommandSender sender, String section) {
        getConfig().set(section + ".blocks", new ArrayList<>());
        saveConfig();
        sender.sendMessage("§aCleared the " + section + " block list.");
    }

    private void showHelp(CommandSender sender) {
        sender.sendMessage("?6SurroundPatch commands:");
        sender.sendMessage("?e/surroundpatch list ?7- List all settings and block lists");
        sender.sendMessage("?e/surroundpatch reload ?7- Reload configuration");
        sender.sendMessage("?e/surroundpatch surround enabled <true|false>");
        sender.sendMessage("?e/surroundpatch surround delay <ticks>");
        sender.sendMessage("?e/surroundpatch surround strict <true|false>");
        sender.sendMessage("?e/surroundpatch surround filter <ALL|WHITELIST|BLACKLIST>");
        sender.sendMessage("?e/surroundpatch surround blocks add <material>");
        sender.sendMessage("?e/surroundpatch surround blocks remove <material>");
        sender.sendMessage("?e/surroundpatch surround blocks list");
        sender.sendMessage("?e/surroundpatch surround blocks clear");
        sender.sendMessage("?e/surroundpatch replace enabled <true|false>");
        sender.sendMessage("?e/surroundpatch replace delay <ticks>");
        sender.sendMessage("?e/surroundpatch replace strict <true|false>");
        sender.sendMessage("?e/surroundpatch replace filter <ALL|WHITELIST|BLACKLIST>");
        sender.sendMessage("?e/surroundpatch replace blocks add <material>");
        sender.sendMessage("?e/surroundpatch replace blocks remove <material>");
        sender.sendMessage("?e/surroundpatch replace blocks list");
        sender.sendMessage("?e/surroundpatch replace blocks clear");
    }
}
