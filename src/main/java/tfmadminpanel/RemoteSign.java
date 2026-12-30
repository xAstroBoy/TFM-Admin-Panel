package tfmadminpanel;

import com.mojang.brigadier.exceptions.CommandSyntaxException;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.core.BlockPos;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.NbtOps;
import net.minecraft.nbt.Tag;
import net.minecraft.nbt.TagParser;
import net.minecraft.network.chat.ClickEvent;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.ComponentSerialization;
import net.minecraft.network.chat.Style;
import net.minecraft.network.chat.contents.TranslatableContents;
import net.minecraft.resources.RegistryOps;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.entity.SignBlockEntity;
import net.minecraft.world.level.block.entity.SignText;
import net.minecraft.world.level.block.entity.SignTextSlot;
import net.minecraft.world.level.chunk.LevelChunk;
import net.minecraft.world.level.chunk.status.ChunkStatus;
import org.jspecify.annotations.Nullable;
import tfmadminpanel.SignBookSpyStore.Entry;
import tfmadminpanel.SignBookViews.SignView;
import tfmadminpanel.ui.SignScreen;

import java.util.ArrayList;
import java.util.List;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Changes a sign from any distance. The spy message doesn't say where the sign is, so it's looked for in the loaded chunks and
 * then in CoreProtect's log. Its text is read and written with /data, as the game only lets players edit signs within reach.
 */
public final class RemoteSign {
    /**
     * @param world    the world's name, as CoreProtect calls it or from the dimension
     * @param teleport the command that goes there
     */
    public record Place(String world, BlockPos pos, String teleport) {
    }

    private enum Phase {IDLE, LOOKUP, READ, WRITE, TRAVEL}

    private record Found(Place place, String text) {
    }

    private static final Pattern LOCATION = Pattern.compile("^\\^\\s*\\(x(-?\\d+)/y(-?\\d+)/z(-?\\d+)/([^)]+)\\).*");
    private static final Pattern ROW = Pattern.compile("^\\d+(?:[.,]\\d+)?/[a-z]+ ago\\b.*");
    private static final Pattern PAGE = Pattern.compile("^\\W*Page \\d+/\\d+.*");
    private static final Pattern FORMAT = Pattern.compile("%\\d+\\$[a-zA-Z]");

    private static Phase phase = Phase.IDLE;
    private static @Nullable SignScreen screen;
    private static @Nullable Entry entry;
    /** When to give up, and when CoreProtect's last line came. */
    private static long until, lastLine;
    private static final List<Found> FOUND = new ArrayList<>();
    private static String row = "";
    /** Set after going there, so another name for the same world doesn't matter. */
    private static boolean arrived;

    private RemoteSign() {
    }

    // ---------------------------------------------------------------- finding

    /** Finds the sign and gives its current text to the screen. */
    public static void load(SignScreen to, Entry of) {
        screen = to;
        entry = of;
        if (of.where == null) of.where = findLoaded(of);
        if (of.where != null) read();
        else lookup();
    }

    /** The sign of this entry in the loaded chunks, or null if it isn't there or several could be it. */
    static @Nullable Place findLoaded(Entry entry) {
        Minecraft mc = Minecraft.getInstance();
        ClientLevel level = mc.level;
        LocalPlayer self = mc.player;
        if (level == null || self == null || !(SignBookViews.latest(entry) instanceof SignView view)) return null;
        List<String> front = lines(view.front()), back = lines(view.back());
        if (String.join("", front).isBlank() && String.join("", back).isBlank()) return null;
        boolean complete = SignBookViews.complete(entry);
        List<BlockPos> matches = new ArrayList<>();
        int radius = mc.options.getEffectiveRenderDistance() + 1;
        int cx = self.blockPosition().getX() >> 4, cz = self.blockPosition().getZ() >> 4;
        for (int x = cx - radius; x <= cx + radius; x++) {
            for (int z = cz - radius; z <= cz + radius; z++) {
                if (!(level.getChunkSource().getChunk(x, z, ChunkStatus.FULL, false) instanceof LevelChunk chunk)) continue;
                for (BlockEntity block : chunk.getBlockEntities().values()) {
                    if (!(block instanceof SignBlockEntity sign)) continue;
                    List<String> f = lines(sign.getText(SignTextSlot.FRONT)), b = lines(sign.getText(SignTextSlot.BACK));
                    List<String> added = front.stream().filter(line -> !line.isBlank()).toList();
                    if (complete ? f.equals(front) && b.equals(back) : f.containsAll(added) || b.containsAll(added)) matches.add(sign.getBlockPos().immutable());
                }
            }
        }
        BlockPos pos = matches.size() == 1 ? matches.getFirst() : null;
        if (matches.size() > 1) {
            for (Player player : level.players()) {
                if (!player.getScoreboardName().equalsIgnoreCase(entry.player)) continue;
                pos = matches.stream().min((a, b) -> Double.compare(a.distSqr(player.blockPosition()), b.distSqr(player.blockPosition()))).orElseThrow();
                if (!pos.closerThan(player.blockPosition(), 16)) pos = null;
            }
        }
        if (pos == null) return null;
        String world = switch (level.dimension().identifier().getPath()) {
            // As /tps lists them.
            case "the_nether" -> "overworld_nether";
            case "the_end" -> "overworld_the_end";
            case String other -> other;
        };
        return new Place(world, pos, teleport(world, pos));
    }

    private static String teleport(String world, BlockPos pos) {
        return "co teleport " + world + " " + pos.getX() + " " + pos.getY() + " " + pos.getZ();
    }

    private static List<String> lines(SignText text) {
        return text.getMessages(false).stream().map(line -> line.getString().strip()).toList();
    }

    private static void lookup() {
        long age = (System.currentTimeMillis() - entry.updatedMs) / 1000;
        // Around the time of the message, as a busy player writes many signs.
        String time = age <= 20 ? (age + 20) + "s" : (age - 20) + "s-" + (age + 20) + "s";
        FOUND.clear();
        row = "";
        lastLine = 0;
        start(Phase.LOOKUP, 12_000);
        tell("Looking for the sign with CoreProtect", true);
        send("co lookup u:" + entry.player + " t:" + time + " a:sign");
    }

    private static void lookupDone() {
        phase = Phase.IDLE;
        if (FOUND.isEmpty()) {
            tell("CoreProtect has no such sign. Use TPO to go to " + entry.player, false);
            return;
        }
        List<String> words = SignBookViews.latest(entry) instanceof SignView view
                ? java.util.stream.Stream.concat(lines(view.front()).stream(), lines(view.back()).stream()).filter(line -> !line.isBlank()).toList() : List.of();
        Found best = FOUND.getFirst();
        for (Found found : FOUND) {
            if (words.stream().allMatch(found.text()::contains)) {
                best = found;
                break;
            }
        }
        entry.where = best.place();
        read();
    }

    // ---------------------------------------------------------------- reading and writing

    private static void read() {
        Place place = entry.where;
        if (!arrived && !inWorld(place.world())) {
            phase = Phase.IDLE;
            if (screen != null) screen.elsewhere(place);
            return;
        }
        start(Phase.READ, 6_000);
        tell("Reading the sign", true);
        // Without "minecraft:", as TotalFreedom refuses every command with a prefix.
        send("data get block " + at(place));
    }

    private static String at(Place place) {
        return place.pos().getX() + " " + place.pos().getY() + " " + place.pos().getZ();
    }

    private static boolean inWorld(String name) {
        ClientLevel level = Minecraft.getInstance().level;
        if (level == null) return false;
        String path = level.dimension().identifier().getPath();
        return path.equalsIgnoreCase(name) || switch (name) {
            case "world" -> path.equals("overworld");
            case "world_nether", "overworld_nether" -> path.equals("the_nether");
            case "world_the_end", "overworld_the_end" -> path.equals("the_end");
            default -> false;
        };
    }

    /**
     * Writes the lines that changed.
     *
     * @param tag     the sign as it was read
     * @param front   the four new lines, and the same for the back
     * @param warning the front's look if a warning was put there, which is also waxed so that its writer can't change it back
     */
    public static void save(SignScreen from, Entry of, CompoundTag tag, List<String> front, List<String> back, @Nullable SignText warning) {
        if (of.where == null) return;
        CompoundTag changes = changes(tag, front, back);
        if (warning != null) {
            CompoundTag text = (CompoundTag) SignText.CODEC.encodeStart(ops(), warning).getOrThrow();
            if (tag.getCompoundOrEmpty("front_text").contains("filtered_messages")) text.put("filtered_messages", text.get("messages").copy());
            changes.put("front_text", text);
            changes.putBoolean("is_waxed", true);
        }
        if (changes.isEmpty()) {
            from.saved();
            return;
        }
        screen = from;
        entry = of;
        String command = "data merge block " + at(of.where) + " " + changes;
        String refused = refusal(command);
        if (refused != null) {
            tell(refused, false);
            return;
        }
        start(Phase.WRITE, 6_000);
        tell("Saving", true);
        send(command);
    }

    /** Why TotalFreedom would refuse this /data command, or null. The same limits as in its EntityNameValidator, which counts the slash. */
    static @Nullable String refusal(String command) {
        if (command.length() + 1 > 16384) return "The sign's text is too long for the server";
        int depth = 0, deepest = 0;
        for (char c : command.toCharArray()) {
            if (c == '{' || c == '[') deepest = Math.max(deepest, ++depth);
            else if (c == '}' || c == ']') depth--;
        }
        if (deepest > 8) return "The sign's colors are too complex for the server. Retype the colored lines";
        return FORMAT.matcher(command).find() ? "The server doesn't allow text like %1$s" : null;
    }

    private static RegistryOps<Tag> ops() {
        return Minecraft.getInstance().getConnection().registryAccess().createSerializationContext(NbtOps.INSTANCE);
    }

    private static CompoundTag changes(CompoundTag tag, List<String> front, List<String> back) {
        CompoundTag changes = new CompoundTag();
        side(changes, tag, "front_text", front);
        side(changes, tag, "back_text", back);
        return changes;
    }

    private static void side(CompoundTag changes, CompoundTag tag, String name, List<String> lines) {
        SignText old = SignBookViews.text(tag, name);
        List<Component> before = old.getMessages(false);
        if (before.stream().map(Component::getString).toList().equals(lines)) return;
        RegistryOps<Tag> ops = ops();
        ListTag messages = new ListTag();
        for (int i = 0; i < SignText.LINES; i++) {
            String line = lines.get(i);
            // Colors stay. What a click on the line did goes, as it belonged to the old text.
            Component component = line.equals(before.get(i).getString()) ? before.get(i)
                    : Component.literal(line).setStyle(line.isEmpty() ? Style.EMPTY : before.get(i).getStyle().withClickEvent(null).withHoverEvent(null));
            messages.add(ComponentSerialization.CODEC.encodeStart(ops, component).getOrThrow());
        }
        CompoundTag text = new CompoundTag();
        text.put("messages", messages);
        // Otherwise players with the text filter on would still see the old text.
        if (tag.getCompoundOrEmpty(name).contains("filtered_messages")) text.put("filtered_messages", messages.copy());
        changes.put(name, text);
    }

    /** Goes to the sign and then opens it for editing. */
    public static void travel(Entry of) {
        if (of.where == null) return;
        entry = of;
        screen = null;
        start(Phase.TRAVEL, 20_000);
        Minecraft.getInstance().gui.setScreen(null);
        send(of.where.teleport());
    }

    /** The screen was closed, so nothing is waited for anymore. */
    public static void cancel(SignScreen closed) {
        if (screen != closed) return;
        screen = null;
        // Answers that are still on their way are kept out of chat.
        if (phase == Phase.READ || phase == Phase.WRITE || phase == Phase.LOOKUP) until = Math.min(until, System.currentTimeMillis() + 2_000);
    }

    private static void start(Phase next, long ms) {
        phase = next;
        until = System.currentTimeMillis() + ms;
    }

    private static void tell(String text, boolean ok) {
        if (screen != null) screen.status(text, ok);
    }

    private static void send(String command) {
        if (Minecraft.getInstance().getConnection() != null) Minecraft.getInstance().getConnection().sendCommand(command);
    }

    static void tick(Minecraft mc) {
        if (phase == Phase.IDLE) return;
        long now = System.currentTimeMillis();
        if (mc.getConnection() == null || mc.player == null) {
            if (phase != Phase.TRAVEL || now > until) phase = Phase.IDLE;
            return;
        }
        if (phase == Phase.LOOKUP && lastLine > 0 && now - lastLine > 700) {
            if (screen == null) phase = Phase.IDLE;
            else lookupDone();
            return;
        }
        if (phase == Phase.TRAVEL && entry.where != null && mc.level != null && mc.gui.screen() == null
                && SignBookViews.near(entry.where.pos(), mc.player, 48) && mc.level.hasChunkAt(entry.where.pos())) {
            phase = Phase.IDLE;
            SignScreen opened = new SignScreen(null, entry, entry.actions.isEmpty() ? null : entry.actions.getLast());
            mc.gui.setScreen(opened);
            arrived = true;
            try {
                opened.edit();
            } finally {
                arrived = false;
            }
            return;
        }
        if (now <= until) return;
        Phase failed = phase;
        phase = Phase.IDLE;
        switch (failed) {
            case LOOKUP -> tell("CoreProtect didn't answer. Try again in a moment", false);
            case READ, WRITE -> tell("The server didn't answer /data. Try again in a moment", false);
            case TRAVEL -> mc.player.sendOverlayMessage(Component.literal("Couldn't get to the sign"));
            default -> {
            }
        }
    }

    // ---------------------------------------------------------------- answers

    /** Every line of the server, before any mod sees it. True keeps it out of chat, as it answers a question from here. */
    public static boolean onMessage(Component message) {
        return switch (phase) {
            case LOOKUP -> onLookup(message);
            case READ -> onRefused(message) || onRead(message);
            case WRITE -> onRefused(message) || onWrite(message);
            default -> false;
        };
    }

    /** The server's answer when it doesn't run /data at all. */
    private static boolean onRefused(Component message) {
        String line = message.getString().replaceAll("§.", "").strip();
        if (find(message, "command.unknown.command") != null || line.startsWith("Unknown or incomplete command")) {
            line = "The server doesn't let you use /data. You need to be op for this";
        } else if (!line.equals("Plugin specific commands are disabled.") && !line.startsWith("Your command was rejected;")
                && !line.startsWith("That command contains an illegal number")) {
            return false;
        }
        phase = Phase.IDLE;
        tell(line, false);
        return true;
    }

    private static boolean onLookup(Component message) {
        String line = message.getString().replaceAll("§.", "").strip();
        Matcher at = LOCATION.matcher(line);
        if (at.matches()) {
            BlockPos pos = new BlockPos(Integer.parseInt(at.group(1)), Integer.parseInt(at.group(2)), Integer.parseInt(at.group(3)));
            String command = teleportIn(message);
            FOUND.add(new Found(new Place(at.group(4), pos, command != null ? command : teleport(at.group(4), pos)), row));
        } else if (ROW.matcher(line).matches()) {
            row = line;
        } else if (line.startsWith("CoreProtect - ")) {
            if (line.contains("earch")) {
                // "Lookup searching. Please wait..."
                return true;
            }
            if (!line.contains("No results") && !line.contains("No data")) {
                phase = Phase.IDLE;
                tell(line, false);
                return true;
            }
        } else if (!line.startsWith("-----") && !PAGE.matcher(line).matches()) {
            return false;
        }
        lastLine = System.currentTimeMillis();
        return true;
    }

    private static @Nullable String teleportIn(Component message) {
        if (message.getStyle().getClickEvent() instanceof ClickEvent.RunCommand(String command) && command.startsWith("/co teleport ")) return command.substring(1);
        for (Component part : message.getSiblings()) {
            String command = teleportIn(part);
            if (command != null) return command;
        }
        return null;
    }

    private static boolean onRead(Component message) {
        TranslatableContents query = find(message, "commands.data.block.query");
        if (query != null) {
            phase = Phase.IDLE;
            String text = message.getString();
            try {
                CompoundTag tag = TagParser.parseCompoundFully(text.substring(Math.max(0, text.indexOf('{'))));
                if (!tag.contains("front_text")) tell("The sign is gone. Another block is there now", false);
                else if (screen != null) screen.loaded(tag, SignBookViews.text(tag, "front_text"), SignBookViews.text(tag, "back_text"));
            } catch (CommandSyntaxException | RuntimeException e) {
                TfmAdminPanel.LOGGER.warn("Could not read a sign: {}", text, e);
                tell("Couldn't read the sign", false);
            }
            return true;
        }
        if (find(message, "commands.data.block.invalid") != null) {
            phase = Phase.IDLE;
            tell("The sign is gone", false);
            return true;
        }
        if (find(message, "argument.pos.unloaded") != null) {
            phase = Phase.IDLE;
            if (screen != null) screen.elsewhere(entry.where);
            return true;
        }
        return false;
    }

    private static boolean onWrite(Component message) {
        if (find(message, "commands.data.block.modified") != null || find(message, "commands.data.merge.failed") != null) {
            phase = Phase.IDLE;
            if (screen != null) screen.saved();
            return true;
        }
        if (find(message, "commands.data.block.invalid") != null) {
            phase = Phase.IDLE;
            tell("The sign is gone", false);
            return true;
        }
        if (find(message, "argument.pos.unloaded") != null) {
            phase = Phase.IDLE;
            tell("Nobody is near the sign anymore, so the server unloaded it", false);
            return true;
        }
        return false;
    }

    private static @Nullable TranslatableContents find(Component message, String key) {
        if (message.getContents() instanceof TranslatableContents contents && contents.getKey().equals(key)) return contents;
        for (Component part : message.getSiblings()) {
            TranslatableContents contents = find(part, key);
            if (contents != null) return contents;
        }
        return null;
    }
}
