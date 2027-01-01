package tfmadminpanel.toolkit;

import net.minecraft.ChatFormatting;
import net.minecraft.core.component.DataComponents;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.StringTag;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.Identifier;
import net.minecraft.util.Unit;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.component.CustomData;
import net.minecraft.world.item.component.ItemContainerContents;
import net.minecraft.world.item.component.ItemLore;
import tfmadminpanel.AdminPresets;
import tfmadminpanel.BanUndo;
import tfmadminpanel.ItemBinds;
import tfmadminpanel.TfmAdminPanel;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.function.BiConsumer;
import java.util.function.Consumer;

/**
 * The TF Admin Toolkit tab: items that run TotalFreedom commands when used, in sections, plus shulker boxes with sets
 * of them. {@link ItemBinds} does the running, from what's in the item's custom_data.
 *
 * <p>The commands follow the syntax in CommandArgs. Those that hit the whole server need Shift.
 */
final class TfToolkit {
    /** What a tool does on one kind of click. */
    record Does(String how, List<String> on, String sneak, boolean fill, List<String> actions) {
        Does shift() {
            return new Does("Shift + " + how.toLowerCase(java.util.Locale.ROOT), on, "yes", fill, actions);
        }

        Does noShift() {
            return new Does(how, on, "no", fill, actions);
        }
    }

    interface Entry {
        String name();

        ItemStack stack(int color);
    }

    record Tool(String item, String name, String about, List<Does> does) implements Entry {
        /** The binds as {@link ItemBinds} reads them, marked to stay on the item so it can be shared. */
        CompoundTag data() {
            ListTag binds = new ListTag();
            for (Does what : does) {
                for (String on : what.on()) {
                    CompoundTag bind = new CompoundTag();
                    bind.putString("on", on);
                    ListTag actions = new ListTag();
                    for (String action : what.actions()) actions.add(StringTag.valueOf(action));
                    bind.put("do", actions);
                    bind.putString("mode", what.fill() ? "fill" : "run");
                    bind.putString("sneak", what.sneak());
                    bind.putBoolean("normal", false);
                    // Holding right click repeats it, so those wait longer.
                    bind.putInt("cooldown", on.startsWith("use_") ? 1500 : 600);
                    binds.add(bind);
                }
            }
            CompoundTag root = new CompoundTag();
            root.put("tfm_binds", binds);
            root.putBoolean("tfm_item", true);
            return root;
        }

        @Override
        public ItemStack stack(int color) {
            List<Component> lore = new ArrayList<>();
            lore.add(line(about, ChatFormatting.GRAY));
            for (Does what : does) {
                List<String> shown = what.actions().stream().filter(action -> !action.startsWith("wait ")).map(TfToolkit::readable).toList();
                lore.add(line(what.how() + ": " + shown.getFirst() + (what.fill() ? " (finish it in chat)" : ""), ChatFormatting.DARK_GRAY));
                for (String more : shown.subList(1, shown.size())) lore.add(line("  then " + more, ChatFormatting.DARK_GRAY));
            }
            does.stream().flatMap(what -> what.actions().stream()).map(BanUndo::hint).filter(Objects::nonNull).findFirst().ifPresent(undo -> lore.add(undoLine(undo)));
            return made(item, String.format("&#%06X&l%s", color, name), data(), lore);
        }
    }

    /** One of the first tools, which hold a single command. Dropping one deletes its bind. */
    record OldTool(String item, String name, String cmd, String trigger, List<String> about) implements Entry {
        @Override
        public ItemStack stack(int color) {
            CompoundTag tool = new CompoundTag();
            tool.putString("cmd", cmd);
            tool.putString("mode", "run");
            tool.putString("trigger", trigger);
            tool.putString("label", name.replaceAll("&.", ""));
            CompoundTag root = new CompoundTag();
            root.put("tfm_tool", tool);
            List<Component> lore = new ArrayList<>();
            for (String text : about) lore.add(line(text, ChatFormatting.GRAY));
            String undo = BanUndo.hint(cmd);
            if (undo != null) lore.add(undoLine(undo));
            lore.add(line("NBT: custom_data.tfm_tool.cmd = \"" + cmd + "\"", ChatFormatting.DARK_GRAY));
            return made(item, name, root, lore);
        }
    }

    /**
     * @param box the color of its shulker box, as in the item's id
     */
    record Section(String title, int color, String box, List<Entry> tools) {
    }

    /** A shulker box for one situation, with tools from any section. */
    record Kit(String name, int color, String box, String about, List<String> tools) {
    }

    // ---------------------------------------------------------------- the first tools

    private static final Map<String, OldTool> OLD = new LinkedHashMap<>();

    static {
        String flip = "Shift+Whack: prefill in chat | Drop: deletes bind", drop = "Drop: deletes bind";
        first("mace", "&c&lTF Ban Hammer", "gtfo {player}", "attack", "Whack player: /gtfo <player> (public ban + rollback)", flip);
        first("mace", "&4&lTF Silent Ban Hammer", "gtfo -s {player}", "attack", "Whack player: /gtfo -s <player> (silent/shadow ban)", flip);
        first("mace", "&6&lTF No-RB Ban Hammer", "gtfo -nrb {player}", "attack", "Whack player: /gtfo -nrb <player> (ban, no rollback)", flip);
        first("netherite_axe", "&c&lTF BanIP Axe", "banip {player}", "attack", "Whack player: /banip <player> (24h IP ban)", flip);
        first("diamond_axe", "&c&lTF BanIP /24 Range Axe", "banip {range24}", "attack", "Whack player: /banip <range24> (24h /24 range IP ban)", flip);
        first("bedrock", "&4&lTF PermBan IP Hammer", "permban ip {ip}", "attack", "Whack player: /permban ip <ip> (permanent IP ban)", flip);
        first("blaze_rod", "&6TF Noob Stick (Default Banish)", "noob -rb {player}", "attack", "Whack player: /noob -rb <player> (default banish + rollback)", flip);
        first("blaze_rod", "&6TF Noob Stick (1h Banish)", "noob -rb {player} 1h", "attack", "Whack player: /noob -rb <player> 1h (banish + rollback)", flip);
        first("breeze_rod", "&cTF KickBan Stick (Default)", "noob -rb -b {player}", "attack", "Whack player: /noob -rb -b <player> (kick-ban without banish + rollback)", flip);
        first("breeze_rod", "&cTF KickBan Stick (1h)", "noob -rb -b {player} 1h", "attack", "Whack player: /noob -rb -b <player> 1h (kick-ban without banish + rollback)", flip);
        first("stone_sword", "&cTF KickBan Stick (No RB)", "noob -b {player}", "attack", "Whack player: /noob -b <player> (kick-ban without banish, no rollback)", flip);
        first("leather_boots", "&eTF Kick Boot", "kick {player}", "attack", "Whack player: /kick <player>", flip);
        first("trident", "&eTF Smite Trident", "smite {player}", "attack", "Whack player: /smite <player>", flip);
        first("packed_ice", "&bTF Freeze Wand", "freeze {player}", "attack", "Whack player: /freeze <player>", flip);
        first("iron_bars", "&7TF Cage Wand", "cage {player}", "attack", "Whack player: /cage <player>", flip);
        first("sculk_sensor", "&5TF Mute Wand (/stfu)", "stfu {player}", "attack", "Whack player: /stfu <player>", flip);
        first("tripwire_hook", "&4TF Lockup Wand (24h)", "lockup {player}", "attack", "Whack player: /lockup <player>", flip);
        first("emerald", "&aTF Unban Wand", "unban {player}", "attack", "Whack player: /unban <player>", flip);
        first("emerald_block", "&aTF Unban -r Wand", "unban -r {player}", "attack", "Whack player: /unban -r <player> (unban + restore builds)", flip);
        first("enchanted_book", "&bTF Smart PH Book", "@smartph", "both", "Whack / Right-click player: Smart PH (User + All IPs)", drop);
        first("player_head", "&bTF Smart Alts Head", "@smartalts", "both", "Whack / Right-click player: Smart Alts (User + All IPs)", drop);
        first("ender_eye", "&bTF IP Lookup Eye", "@iplookup", "both", "Whack / Right-click player: IP Lookup (ISP/Org/VPN)", drop);
        first("golden_sword", "&6TF Creative Kill Sword", "@ck", "both", "Whack / Right-click player: Check Creative Kill (/whois)", drop);
        first("chest", "&aTF InvSee Chest", "openinv {player}", "both", "Whack / Right-click player: /openinv <player>", drop);
        first("ender_chest", "&5TF EnderSee Chest", "openender {player}", "both", "Whack / Right-click player: /openender <player>", drop);
    }

    private static void first(String item, String name, String cmd, String trigger, String... about) {
        OLD.put(cmd, new OldTool(item, name, cmd, trigger, List.of(about)));
    }

    private static OldTool old(String cmd) {
        return OLD.get(cmd);
    }

    // ---------------------------------------------------------------- the sections

    /** Near you is WorldEdit's command, as the server can't undo /ro. */
    private static final String REMOVER = "Near you (//undo brings it back), or near everyone (can't be undone)";

    static final List<Section> SECTIONS = withSigns(
            section("Bans", 0xE53935, "red",
                    old("gtfo {player}"), old("gtfo -s {player}"), old("gtfo -nrb {player}"),
                    old("banip {player}"), old("banip {range24}"), old("permban ip {ip}"),
                    old("noob -rb {player}"), old("noob -rb {player} 1h"), old("noob -rb -b {player}"), old("noob -rb -b {player} 1h"), old("noob -b {player}"),
                    tool("netherite_sword", "Ban With a Reason", "Puts the ban in chat, you type why", type("/gtfo {player}")),
                    tool("golden_axe", "Panel Reason Ban", "Bans with the reason set in the TFM panel", hit("/gtfo {player} {reason}")),
                    tool("name_tag", "Name Ban", "Bans the username, not the IP", hit("/banname {player}")),
                    tool("clock", "Noob Dial", "Short or long, both with rollback", hit("/noob -rb {player} 5m").noShift(), hit("/noob -rb {player} 24h").shift()),
                    tool("spyglass", "Silent Noob Stick", "Banish and rollback without telling chat", hit("/noob -s -rb {player}")),
                    tool("writable_book", "Ban by Name", "For someone who already left", clickType("/gtfo")),
                    tool("paper", "Ban List", "Who's banned right now", click("/banlist").noShift(), click("/permbanlist").shift())),

            section("Unban & release", 0x43A047, "lime",
                    old("unban {player}"), old("unban -r {player}"),
                    tool("totem_of_undying", "Undo Last Ban", "Your last ban, whatever you made it with", click("@undoban")),
                    tool("map", "Unban by Name", "Puts the command in chat", clickType("/unban").noShift(), clickType("/unban -r").shift()),
                    tool("shears", "Cut Loose", "Out of lockup, cage and freeze at once", hit("/lockup off {player}", "/cage -s {player}", "/freeze {player} off")),
                    tool("honey_bottle", "Clean Slate", "Clears their strikes", hit("/strikes clear {player}")),
                    tool("lead", "Let Go", "Frees someone held by a gravity gun", hit("/gravitygun release {player}")),
                    tool("nether_star", "Op Again", "Gives op back", hit("/op {player}")),
                    tool("sea_lantern", "Unfreeze Everyone", "Thaws the whole server", click("/freeze off")),
                    tool("note_block", "Unmute Everyone", "Lifts every mute", click("/stfu purge").shift()),
                    tool("lever", "Commands Back for Everyone", "Lifts every command block", click("/blockcmd purge").shift()),
                    tool("iron_door", "Open Every Cage", "Lets everyone out", click("/cage purge").shift())),

            section("Kick, mute & restrain", 0xFB8C00, "orange",
                    old("kick {player}"), old("smite {player}"), old("freeze {player}"), old("cage {player}"), old("stfu {player}"), old("lockup {player}"),
                    tool("yellow_banner", "Warning", "You type what for", type("/warn {player}")),
                    tool("golden_boots", "Kick With a Reason", "You type why", type("/kick {player}")),
                    tool("wooden_sword", "Strike", "Adds a strike, or takes one back", hit("/strikes add {player}").noShift(), hit("/strikes remove {player}").shift()),
                    tool("barrier", "No Commands", "Blocks their commands, hit again to allow them", hit("/blockcmd {player}")),
                    tool("wooden_shovel", "Deop Shovel", "Takes op away", hit("/deop {player}")),
                    tool("apple", "Adventure Time", "Puts them in adventure mode", hit("/gma {player}")),
                    tool("sculk", "Shush", "Hides their chat from everyone but them, hit again to stop", hit("/shush {player}")),
                    tool("bedrock", "Bedrock Cage", "No digging out of this one", hit("/cage {player} bedrock air")),
                    tool("pink_stained_glass", "Pink Cage", "A prettier kind of jail", hit("/cage {player} pink_stained_glass air")),
                    tool("jack_o_lantern", "Spooky Cage", "Pumpkins outside, cobwebs inside", hit("/cage {player} jack_o_lantern cobweb")),
                    tool("carved_pumpkin", "Mask Off", "Removes their disguise", hit("/undisguiseplayer {player}")),
                    tool("bucket", "Empty Pockets", "Toggles clearing their inventory each time they join", hit("/autoclear {player}")),
                    tool("blue_ice", "Freeze Everyone", "For raids", click("/freeze on").shift()),
                    tool("jukebox", "Mute Everyone", "For raids", click("/stfu all").shift()),
                    tool("structure_void", "No Commands for Everyone", "For raids", click("/blockcmd -a").shift())),

            section("Look into a player", 0x1E88E5, "light_blue",
                    old("@smartph"), old("@smartalts"), old("@iplookup"), old("@ck"), old("openinv {player}"), old("openender {player}"),
                    tool("knowledge_book", "Full Background Check", "Who they are, their IPs, premium or not, then their history",
                            touch("/whois {player}", "wait 1s", "/findip {player}", "wait 1s", "/premium {player}", "wait 1s", "/ph {player}")),
                    tool("book", "Punishment History", "Opens the book", touch("/ph {player}")),
                    tool("goat_horn", "Who's This?", "Real name, IP, place and status", touch("/whois {player}")),
                    tool("recovery_compass", "Last Seen", "When, how long they played, and their IP", touch("/seen {player}")),
                    tool("filled_map", "All Their IPs", "Every IP they joined from", touch("/findip {player}")),
                    tool("diamond", "Premium Check", "If the account is a paid one", touch("/premium {player}")),
                    tool("ink_sac", "Copy Name", "To your clipboard, or their UUID", touch("@copy {player}").noShift(), touch("@copy {uuid}").shift()),
                    tool("glow_ink_sac", "Copy IP", "To your clipboard, or their /24 range", touch("@copy {ip}").noShift(), touch("@copy {range24}").shift()),
                    tool("compass", "Random Patrol", "Teleports you to someone, so you can look around", click("/tpo {random}")),
                    tool("tnt", "Who Has TNT?", "Lists everyone carrying some", click("/whohas tnt")),
                    tool("hopper", "Who Has...?", "You type the item", clickType("/whohas")),
                    tool("bell", "Open Reports", "What's waiting for an admin", click("/report list")),
                    tool("lime_dye", "Report Handled", "Closes the reports about them", hit("/report handle {player}")),
                    tool("phantom_membrane", "Who's Invisible?", "Lists them, or makes them visible", click("/invis").noShift(), click("/invis clear").shift()),
                    tool("player_head", "Impostor List", "People using a staff member's name", click("/list -i"))),

            section("Grief & rollback", 0x8D6E63, "brown",
                    tool("magma_cream", "Inspector", "CoreProtect's inspector, on or off", click("/co i")),
                    tool("amethyst_shard", "What Happened Here?", "Everything changed right around you", click("/co near")),
                    tool("wind_charge", "Roll Back Player", "Their last hour near you. Check it, then press Enter.", type("/co rb u:{player} t:1h r:50")),
                    tool("fire_charge", "Roll Back Player Everywhere", "Their last day in every world. Check it, then press Enter.", type("/co rb u:{player} t:24h r:#global")),
                    tool("ender_pearl", "Roll Back Last Target", "For the last player you used a tool on, even if they left", clickType("/co rb u:{target} t:1h r:50")),
                    tool("snowball", "Roll Back This Area", "Everyone's last 30 minutes around you", clickType("/co rb t:30m r:20")),
                    tool("slime_ball", "Put It Back", "Undoes a rollback", type("/co rs u:{player} t:1h r:50")),
                    tool("flint_and_steel", "TNT Remover", REMOVER, click("//removenear tnt 50").noShift(), click("/ro tnt 50").shift()),
                    tool("lava_bucket", "Lava Remover", REMOVER, click("//removenear lava 50").noShift(), click("/ro lava 50").shift()),
                    tool("water_bucket", "Water Remover", REMOVER, click("//removenear water 50").noShift(), click("/ro water 50").shift()),
                    tool("campfire", "Fire Extinguisher", REMOVER, click("//removenear fire 50").noShift(), click("/ro fire 50").shift()),
                    tool("observer", "Remove Any Block", REMOVER, clickType("//removenear").noShift(), clickType("/ro").shift()),
                    tool("wooden_axe", "WorldEdit Undo", "Your last edit, or redo it", click("//undo").noShift(), click("//redo").shift()),
                    tool("sponge", "Drain", "Takes away the water or lava you're in", click("//drain 30")),
                    tool("redstone", "Redstone Switch", "On or off for the whole server", click("/settings toggle redstone").shift()),
                    tool("creeper_head", "Explosives Switch", "On or off for the whole server", click("/settings toggle explosives").shift()),
                    tool("blaze_powder", "Fire Spread Switch", "On or off for the whole server", click("/settings toggle firespread").shift()),
                    tool("prismarine_shard", "Fluid Spread Switch", "On or off for the whole server", click("/settings toggle fluidspread").shift()),
                    tool("shield", "Protected Areas", "Lists them", click("/protect list"))),

            section("Lag & mobs", 0x7CB342, "green",
                    tool("brush", "Entity Broom", "Sweeps up items, minecarts and boats", click("/ew")),
                    tool("iron_sword", "Mob Purge", "Every mob in every world", click("/mp").shift()),
                    tool("dragon_breath", "Cloud Remover", "Lingering potion clouds", click("/aeclear")),
                    tool("bone_meal", "Lag Spike Cleanup", "Entities, mobs and clouds, one after the other", click("/ew", "wait 1s", "/mp", "wait 1s", "/aeclear").shift()),
                    tool("end_crystal", "Purge Everything", "Entities, but also mutes, freezes, lockups and cages", click("/purgeall").shift()),
                    tool("stick", "Mob Zapper", "Removes the mob you hit, however much health it has", mob("/kill {uuid}")),
                    tool("spawner", "Mob Bouncer", "Stops the kind of mob you hit from spawning, or allows it again",
                            mob("/moblimiter block {entity}").noShift(), mob("/moblimiter allow {entity}").shift()),
                    tool("comparator", "Mob Limits", "Shows them", click("/moblimiter")),
                    tool("armor_stand", "Disguises Off", "For everyone", click("/undisguiseall").shift())),

            section("Getting around & yourself", 0x00ACC1, "cyan",
                    tool("chorus_fruit", "Teleport To...", "You type the player", clickType("/tpo")),
                    tool("fishing_rod", "Bring Here...", "You type the player", clickType("/s")),
                    tool("popped_chorus_fruit", "Back to Last Target", "Teleports you to the last player you used a tool on", click("/tpo {target}")),
                    tool("echo_shard", "Back", "Where you were before the last teleport", click("/back")),
                    tool("rabbit_foot", "Random Place", "Teleports you anywhere", click("/tpr")),
                    tool("ladder", "To the Top", "The highest block above you", click("/top")),
                    tool("red_bed", "Spawn", "Teleports you there", click("/spawn")),
                    tool("golden_apple", "Heal & Feed", "All better", click("/heal", "/feed")),
                    tool("feather", "Flight", "On or off", click("/fly")),
                    tool("enchanted_golden_apple", "God Mode", "On or off", click("/god")),
                    tool("glass_bottle", "Vanish", "With a fake leave message, or silently", click("/vanish").noShift(), click("/vanish -s").shift()),
                    tool("crafting_table", "Creative or Spectator", "Changes your game mode", click("/gmc").noShift(), click("/gmsp").shift()),
                    tool("sugar", "Speed", "Fast, or normal again", click("/speed 5").noShift(), click("/speed 1").shift()),
                    tool("sunflower", "Your Own Time", "Day or night, only for you", click("/ptime day").noShift(), click("/ptime midnight").shift()),
                    tool("lightning_rod", "Your Own Weather", "Always sunny, or the real weather", click("/pweather sun").noShift(), click("/pweather reset").shift()),
                    tool("target", "Radar", "Who's nearby", click("/radar"))),

            section("Chat & spying", 0x8E24AA, "purple",
                    tool("copper_ingot", "Admin Chat", "You type the message", clickType("/o")),
                    tool("dragon_head", "Announcement", "You type the message", clickType("/announce")),
                    tool("command_block", "Say as Console", "You type the message", clickType("/say")),
                    tool("feather", "Private Message", "You type the message", type("/msg {player}")),
                    tool("arrow", "Reply", "To the last private message", clickType("/r")),
                    tool("wet_sponge", "Clear Chat", "For everyone", click("/cleanchat").shift()),
                    tool("sculk_shrieker", "Spy on Everything", "Commands, signs, books and potions of ops",
                            click("/cmdspy ops", "/signspy ops", "/bookspy ops", "/potionspy ops").noShift(),
                            click("/cmdspy off", "/signspy off", "/bookspy off", "/potionspy off").shift()),
                    tool("repeater", "Command Spy", "On for ops, or off", click("/cmdspy ops").noShift(), click("/cmdspy off").shift()),
                    tool("oak_sign", "Sign Spy", "On for ops, or off", click("/signspy ops").noShift(), click("/signspy off").shift()),
                    tool("bookshelf", "Book Spy", "On for ops, or off", click("/bookspy ops").noShift(), click("/bookspy off").shift()),
                    tool("brewing_stand", "Potion Spy", "On for ops, or off", click("/potionspy ops").noShift(), click("/potionspy off").shift()),
                    tool("target", "Countdown", "3, 2, 1, go, in chat",
                            click("chat: 3", "wait 1s", "chat: 2", "wait 1s", "chat: 1", "wait 1s", "chat: Go!")),
                    tool("poppy", "Welcome", "Says hi in chat", hit("chat: Welcome, {player}!"))),

            section("Pickpocket", 0xFFB300, "yellow",
                    pickpocket("iron_nugget", "1"), pickpocket("gold_nugget", "10"), pickpocket("gold_ingot", "25"), pickpocket("gold_block", "100"),
                    pickpocket("bundle", "all")),

            section("Fun", 0xD81B60, "pink",
                    tool("diamond_sword", "Instakill Sword", "One hit, whatever they wear", hit("/kill {player}")),
                    tool("firework_rocket", "To the Moon", "Launches them, hit again to let them down", hit("/orbit {player}")),
                    tool("piston", "Personal Space", "Pushes everyone near you away", click("/expel 20 5").noShift(), click("/expel 50 100").shift()),
                    tool("pink_petals", "Rainbow Trail", "On or off", click("/trail")),
                    tool("cake", "Cake for Everyone", "It's not a lie", click("/cake")),
                    tool("cookie", "Cookies for Everyone", "For those who have no friends", click("/cookie")),
                    tool("gold_nugget", "Coin Flip", "10 coins on heads, or on tails", click("/coinflip heads 10").noShift(), click("/coinflip tails 10").shift()),
                    tool("stone_pressure_plate", "Landmine", "Right where you stand", click("/landmine")),
                    tool("crossbow", "MP44", "Draw it, or put it away", click("/mp44 draw").noShift(), click("/mp44 sling").shift()),
                    tool("green_dye", "Hacker", "You're in", click("/hack")),
                    tool("rabbit_hide", "High Five", "Says it in chat", hit("chat: *high fives {player}*")),
                    tool("cod", "Slap With a Fish", "Says it in chat", hit("chat: *slaps {player} around a bit with a large cod*")),
                    tool("egg", "Spawn a Mob", "You type which one", clickType("/spawnmob"))));

    static final List<Kit> KITS = List.of(
            new Kit("New Admin Kit", 0xFDD835, "yellow", "The basics, for someone who just got admin", List.of("Warning", "TF Kick Boot", "TF Noob Stick (Default Banish)",
                    "TF Ban Hammer", "TF Freeze Wand", "TF Mute Wand (/stfu)", "Cut Loose", "Undo Last Ban", "TF Smart PH Book", "Who's This?", "Inspector",
                    "Roll Back Player", "Random Patrol", "Vanish", "Admin Chat", "Open Reports")),
            new Kit("Raid Kit", 0xB71C1C, "black", "When a lot of them join at once", List.of("Freeze Everyone", "Unfreeze Everyone", "Mute Everyone", "Unmute Everyone",
                    "No Commands for Everyone", "Commands Back for Everyone", "TF Ban Hammer", "TF Silent Ban Hammer", "TF BanIP /24 Range Axe", "TF Smart Alts Head",
                    "Explosives Switch", "Redstone Switch", "TNT Remover", "Lava Remover", "Fire Extinguisher", "Lag Spike Cleanup", "Clear Chat", "Announcement", "Undo Last Ban")),
            new Kit("Grief Patrol Kit", 0xA1887F, "white", "Find it, undo it, ban whoever did it", List.of("Random Patrol", "Creative or Spectator", "Vanish", "Back", "Inspector",
                    "What Happened Here?", "Roll Back Player", "Roll Back Last Target", "Roll Back This Area", "Put It Back", "TF Freeze Wand", "TF Ban Hammer",
                    "TF Noob Stick (1h Banish)", "TNT Remover", "Lava Remover", "Drain", "Protected Areas")),
            new Kit("Suspicious Player Kit", 0x42A5F5, "blue", "Alts, evaders and people hiding something", List.of("Full Background Check", "TF Smart PH Book", "TF Smart Alts Head",
                    "TF IP Lookup Eye", "All Their IPs", "Premium Check", "Last Seen", "TF InvSee Chest", "TF EnderSee Chest", "Copy Name", "Copy IP", "Impostor List",
                    "Who's Invisible?", "Mask Off", "Spy on Everything", "Vanish", "TF Freeze Wand", "TF BanIP Axe")),
            new Kit("Chat Moderator Kit", 0xAB47BC, "magenta", "Spam, insults and arguments", List.of("Warning", "Strike", "TF Mute Wand (/stfu)", "Shush", "Punishment History",
                    "Clear Chat", "Mute Everyone", "Unmute Everyone", "Admin Chat", "Private Message", "Kick With a Reason", "Sign Spy", "Book Spy", "Command Spy")),
            new Kit("PvP Referee Kit", 0xFF7043, "gray", "Keep a fight fair", List.of("TF Creative Kill Sword", "TF InvSee Chest", "Countdown", "Warning", "TF Freeze Wand", "Strike",
                    "Kick With a Reason", "TF Noob Stick (1h Banish)", "Heal & Feed", "Creative or Spectator", "Vanish", "Mob Zapper")),
            new Kit("Event Host Kit", 0xEC407A, "light_gray", "For parties, contests and shows", List.of("Announcement", "Countdown", "Bring Here...", "Freeze Everyone", "Unfreeze Everyone",
                    "Cake for Everyone", "Cookies for Everyone", "Personal Space", "Rainbow Trail", "To the Moon", "High Five", "Welcome", "Entity Broom", "Warning", "Pink Cage",
                    "Cut Loose", "Heal & Feed")),
            new Kit("Builder Kit", 0x26A69A, "shulker_box", "Handy while building", List.of("WorldEdit Undo", "Drain", "TNT Remover", "To the Top", "Speed", "Flight",
                    "Your Own Time", "Your Own Weather", "Creative or Spectator", "Back", "Inspector", "Mob Zapper")));

    // ---------------------------------------------------------------- the words above

    /** The sign walls, the sections with tools, then those with written signs. */
    private static List<Section> withSigns(Section... tools) {
        List<Section> all = new ArrayList<>();
        all.add(SafetySigns.walls());
        all.addAll(List.of(tools));
        for (SafetySigns.Group group : SafetySigns.GROUPS) all.add(group.section());
        return List.copyOf(all);
    }

    private static Section section(String title, int color, String box, Entry... tools) {
        return new Section(title, color, box, List.of(tools));
    }

    private static Tool tool(String item, String name, String about, Does... does) {
        return new Tool(item, name, about, List.of(does));
    }

    /** Takes coins from a player's wallet into yours. */
    private static Tool pickpocket(String item, String coins) {
        boolean all = coins.equals("all");
        return tool(item, "Pickpocket " + coins.toUpperCase(java.util.Locale.ROOT), all ? "Their whole wallet goes into yours" : "From their wallet into yours, or what's left if they have less",
                touch("@pickpocket " + coins + " {player}"));
    }

    private static Does hit(String... actions) {
        return new Does("Hit a player", List.of("hit_player"), "any", false, List.of(actions));
    }

    /** Hitting or right-clicking a player. */
    private static Does touch(String... actions) {
        return new Does("Hit or right-click a player", List.of("hit_player", "use_player"), "any", false, List.of(actions));
    }

    private static Does mob(String... actions) {
        return new Does("Hit a mob", List.of("hit_entity"), "any", false, List.of(actions));
    }

    /** Right-clicking anything or nothing. */
    private static Does click(String... actions) {
        return new Does("Right-click", List.of("use_air", "use_block"), "any", false, List.of(actions));
    }

    /** Hitting a player puts the command in chat to finish. */
    private static Does type(String command) {
        return new Does("Hit a player", List.of("hit_player"), "any", true, List.of(command));
    }

    private static Does clickType(String command) {
        return new Does("Right-click", List.of("use_air", "use_block"), "any", true, List.of(command));
    }

    // ---------------------------------------------------------------- building

    private static Component line(String text, ChatFormatting color) {
        return Component.literal(text).withStyle(style -> style.withItalic(false).withColor(color));
    }

    /** Ban tools do this without a bind for it, see {@link BanUndo}. */
    private static Component undoLine(String commands) {
        return line("Shift + right-click: undo its last ban (" + commands + ")", ChatFormatting.GREEN);
    }

    /** An action as the tooltip shows it. */
    private static String readable(String action) {
        if (action.equals("@undoban")) return "undo it, again for the one before";
        String text = action.replace("{player}", "<player>").replace("{self}", "<you>").replace("{target}", "<last target>").replace("{random}", "<someone random>")
                .replace("{reason}", "<reason>").replace("{entity}", "<mob>").replace("{ip}", "<their IP>").replace("{range24}", "<their /24 range>")
                .replace("{uuid}", "<UUID>");
        if (text.startsWith("@pickpocket ")) return text.contains(" all ") ? "take all coins in their wallet" : "take " + text.split(" ")[1] + (text.contains(" 1 ") ? " coin" : " coins");
        if (text.startsWith("@copy ")) return "copy " + text.substring(6);
        return text.startsWith("chat: ") ? "say \"" + text.substring(6) + "\"" : text;
    }

    /** The game's item with this id, or another one in a version that doesn't have it. */
    static Item item(String id, Item otherwise) {
        return BuiltInRegistries.ITEM.getOptional(Identifier.withDefaultNamespace(id)).orElse(otherwise);
    }

    private static ItemStack made(String item, String name, CompoundTag data, List<Component> lore) {
        ItemStack stack = new ItemStack(item(item, Items.STICK));
        Toolkit.name(stack, name);
        stack.set(DataComponents.UNBREAKABLE, Unit.INSTANCE);
        stack.set(DataComponents.ENCHANTMENT_GLINT_OVERRIDE, true);
        stack.set(DataComponents.CUSTOM_DATA, CustomData.of(data));
        stack.set(DataComponents.LORE, new ItemLore(lore));
        return stack;
    }

    private static ItemStack box(String color, String name, List<ItemStack> tools, String... about) {
        String id = color.equals("shulker_box") ? color : color + "_shulker_box";
        ItemStack box = new ItemStack(item(id, Items.SHULKER_BOX));
        Toolkit.name(box, name);
        List<Component> lore = new ArrayList<>();
        for (String text : about) lore.add(line(text, ChatFormatting.GRAY));
        box.set(DataComponents.LORE, new ItemLore(lore));
        box.set(DataComponents.CONTAINER, ItemContainerContents.fromItems(tools));
        return box;
    }

    /** The sections without single signs, except the two everyone needs. */
    private static List<Section> withoutSingleSigns() {
        List<Section> sections = new ArrayList<>(SECTIONS);
        for (SafetySigns.Group group : SafetySigns.GROUPS) sections.removeIf(section -> section.title().equals(group.title()));
        sections.add(SafetySigns.essentials());
        return sections;
    }

    /**
     * Fills the tab.
     *
     * @param divider starts a section, with its title and color
     * @param out     adds an item
     */
    static void add(BiConsumer<String, Integer> divider, Consumer<ItemStack> out) {
        String signs = AdminPresets.get().singleSigns;
        List<Section> sections = "hidden".equals(signs) ? withoutSingleSigns() : SECTIONS;
        Map<String, ItemStack> byName = new LinkedHashMap<>();
        Map<Section, List<ItemStack>> stacks = new LinkedHashMap<>();
        for (Section section : sections) {
            List<ItemStack> list = new ArrayList<>();
            for (Entry tool : section.tools()) {
                ItemStack stack = tool.stack(section.color());
                if ("front".equals(signs) && tool instanceof SafetySigns.Sign) stack.remove(DataComponents.SIGN_TEXT_BACK);
                list.add(stack);
                byName.put(stack.getHoverName().getString(), stack);
            }
            stacks.put(section, list);
        }

        // The sign walls come first in the tab, before the kits.
        for (Section section : sections) {
            divider.accept(section.title(), section.color());
            stacks.get(section).forEach(out);
            if (section == sections.getFirst() && AdminPresets.get().toolkitKits) addKits(divider, out, sections, stacks, byName);
        }
    }

    /** The shulker boxes: the first tools, the kits, and one for each section. */
    private static void addKits(BiConsumer<String, Integer> divider, Consumer<ItemStack> out, List<Section> sections, Map<Section, List<ItemStack>> stacks,
                                Map<String, ItemStack> byName) {
        divider.accept("Kits", 0xFDD835);
        out.accept(box("red", "&c&lTF Admin Toolkit", OLD.values().stream().map(tool -> tool.stack(0)).toList(),
                "Contains 25 TFM Ban Hammers, BanIP Axes & Admin Wands", "Change what a tool does with Bind Command in the item editor",
                "Dropping any of these deletes its bind"));
        for (Kit kit : KITS) {
            List<ItemStack> tools = new ArrayList<>();
            for (String name : kit.tools()) {
                ItemStack tool = byName.get(name);
                if (tool == null) TfmAdminPanel.LOGGER.warn("{} has no tool called {}", kit.name(), name);
                else tools.add(tool.copy());
            }
            out.accept(box(kit.box(), String.format("&#%06X&l%s", kit.color(), kit.name()), tools, kit.about(), tools.size() + " tools"));
        }
        for (Section section : sections) {
            List<ItemStack> tools = stacks.get(section);
            out.accept(box(section.box(), String.format("&#%06X&lAll of %s", section.color(), section.title()), tools, "Everything in this section", tools.size() + " tools"));
        }
    }

    /** These tools are fine to run without asking first. */
    static void allow() {
        for (Section section : SECTIONS) {
            for (Entry entry : section.tools()) if (entry instanceof Tool tool) ItemBinds.addReadyMade(tool.data());
        }
        // Tools as they were before, for those who still carry them.
        before(clickType("/unban -r {target}"));
        for (String block : List.of("tnt", "lava", "water", "fire")) before(click("/ro " + block + " 50 {self}").noShift(), click("/ro " + block + " 50").shift());
        before(clickType("/ro"));
        before(click("//removenear tnt 30"));
        before(mob("/minecraft:kill {uuid}"));
    }

    private static void before(Does... does) {
        ItemBinds.addReadyMade(tool("", "", "", does).data());
    }

    private TfToolkit() {
    }
}
