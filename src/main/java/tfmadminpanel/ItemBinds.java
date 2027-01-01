package tfmadminpanel;

import net.minecraft.ChatFormatting;
import net.minecraft.client.Minecraft;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.component.DataComponents;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.StringTag;
import net.minecraft.network.chat.ClickEvent;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.HoverEvent;
import net.minecraft.network.chat.MutableComponent;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.entity.vehicle.VehicleEntity;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.component.CustomData;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.BedBlock;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.ButtonBlock;
import net.minecraft.world.level.block.DoorBlock;
import net.minecraft.world.level.block.EnderChestBlock;
import net.minecraft.world.level.block.FenceGateBlock;
import net.minecraft.world.level.block.LeverBlock;
import net.minecraft.world.level.block.TrapDoorBlock;
import net.minecraft.world.level.block.state.BlockState;
import org.jspecify.annotations.Nullable;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Deque;
import java.util.HashMap;
import java.util.HashSet;
import java.util.HexFormat;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ThreadLocalRandom;
import java.util.function.Consumer;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Actions bound to an item: hitting, using, placing or breaking with the item in the main hand runs commands.
 * The binds are either on the item itself, in its custom_data, so they go wherever it goes and work for everyone with
 * this mod, or saved on this computer (see {@link BindStore}) and found by an id on the item or by its type and name.
 *
 * <p>Anyone can hand you an item with binds and they'd run as you, so those of others only work once allowed; see
 * {@link #mayRun}.
 */
public final class ItemBinds {
    public static final String TAG = "tfm_binds";
    /** Marks binds that were put on the item to stay there: they go first, and dropping the item keeps them. */
    public static final String TAG_ON_ITEM = "tfm_item";
    /** A random id in an item's custom_data. It holds no commands; binds saved for it on this computer run for that item alone. */
    public static final String ID_TAG = "tfm_bind_id";
    public static final int MAX_ACTIONS = 16;
    private static final int MAX_WAITING_STEPS = 20;
    private static final Pattern VARIABLE = Pattern.compile("\\{([a-z0-9]+)}");
    private static final Pattern WAIT = Pattern.compile("wait\\s+(\\d{1,5})\\s*(ms|s)?", Pattern.CASE_INSENSITIVE);

    public enum Trigger {
        HIT_PLAYER("hit_player", "Hit player", true, true, false, true),
        USE_PLAYER("use_player", "Use on player", true, true, false, true),
        HIT_ENTITY("hit_entity", "Hit mob", false, true, false, true),
        USE_ENTITY("use_entity", "Use on mob", false, true, false, true),
        HIT_AIR("hit_air", "Swing at air", false, false, false, false),
        PLACE_BLOCK("place_block", "Place block", false, false, true, false),
        BREAK_BLOCK("break_block", "Break block", false, false, true, false),
        HIT_BLOCK("hit_block", "Punch block", false, false, true, true),
        USE_BLOCK("use_block", "Use on block", false, false, true, true),
        USE_AIR("use_air", "Use in air", false, false, false, true);

        public final String id;
        public final String label;
        public final boolean player;
        public final boolean entity;
        public final boolean block;
        /** If the normal action can be stopped. Placing and breaking have already happened. */
        public final boolean stoppable;
        /** If it's a click of the use button. */
        final boolean use;

        Trigger(String id, String label, boolean player, boolean entity, boolean block, boolean stoppable) {
            this.id = id;
            this.label = label;
            this.player = player;
            this.entity = entity;
            this.block = block;
            this.stoppable = stoppable;
            this.use = id.startsWith("use_");
        }

        static @Nullable Trigger byId(String id) {
            for (Trigger t : values()) if (t.id.equals(id)) return t;
            return null;
        }
    }

    public enum Needs {NOTHING, PLAYER, ENTITY, BLOCK}

    public record Variable(String name, Needs needs, String help) {
        public boolean worksWith(Trigger t) {
            return switch (needs) {
                case NOTHING -> true;
                case PLAYER -> t.player;
                case ENTITY -> t.entity;
                case BLOCK -> t.block;
            };
        }
    }

    public static final List<Variable> VARIABLES = List.of(
            new Variable("player", Needs.PLAYER, "The player you hit or used it on"),
            new Variable("ip", Needs.PLAYER, "Their last known IP, or their name if unknown"),
            new Variable("range24", Needs.PLAYER, "Their /24 IP range, or their name if unknown. TFM's ban commands don't take ranges"),
            new Variable("uuid", Needs.ENTITY, "UUID of the player or mob"),
            new Variable("entity", Needs.ENTITY, "Its type, such as minecraft:pig"),
            new Variable("ex", Needs.ENTITY, "Its X"),
            new Variable("ey", Needs.ENTITY, "Its Y"),
            new Variable("ez", Needs.ENTITY, "Its Z"),
            new Variable("block", Needs.BLOCK, "The block, such as minecraft:stone"),
            new Variable("bx", Needs.BLOCK, "The block's X"),
            new Variable("by", Needs.BLOCK, "The block's Y"),
            new Variable("bz", Needs.BLOCK, "The block's Z"),
            new Variable("face", Needs.BLOCK, "The side you clicked, such as north"),
            new Variable("self", Needs.NOTHING, "Your name"),
            new Variable("x", Needs.NOTHING, "Your X"),
            new Variable("y", Needs.NOTHING, "Your Y"),
            new Variable("z", Needs.NOTHING, "Your Z"),
            new Variable("world", Needs.NOTHING, "Your dimension, such as minecraft:overworld"),
            new Variable("item", Needs.NOTHING, "The held item, such as minecraft:stick"),
            new Variable("nearest", Needs.NOTHING, "The closest other player"),
            new Variable("random", Needs.NOTHING, "A random other player online"),
            new Variable("target", Needs.NOTHING, "The TFM panel's current target"),
            new Variable("reason", Needs.NOTHING, "The TFM panel's reason"),
            new Variable("duration", Needs.NOTHING, "The TFM panel's duration"),
            new Variable("clip", Needs.NOTHING, "Text on your clipboard"));

    /** One trigger and what it does. */
    public static final class Bind {
        public Trigger trigger = Trigger.HIT_PLAYER;
        public final List<String> actions = new ArrayList<>();
        /** Puts the first command or message in chat to finish by hand, instead of running anything. */
        public boolean fill;
        /** "any", "yes" or "no". */
        public String sneak = "any";
        /** If hitting, using and so on still does what it normally does. */
        public boolean normal;
        public int cooldownMs = 600;
        /** Read from an older tool's tag. Those always ran without asking, so they still do. */
        private transient boolean old;

        public Bind copy() {
            return fromTag(toTag());
        }

        public static Bind of(Trigger trigger, String... actions) {
            Bind bind = new Bind();
            bind.trigger = trigger;
            bind.actions.addAll(List.of(actions));
            return bind;
        }

        CompoundTag toTag() {
            CompoundTag tag = new CompoundTag();
            tag.putString("on", trigger.id);
            ListTag list = new ListTag();
            for (String action : actions) if (!action.isBlank()) list.add(StringTag.valueOf(action.trim()));
            tag.put("do", list);
            tag.putString("mode", fill ? "fill" : "run");
            tag.putString("sneak", sneak);
            tag.putBoolean("normal", normal);
            tag.putInt("cooldown", cooldownMs);
            return tag;
        }

        static @Nullable Bind fromTag(CompoundTag tag) {
            Trigger trigger = Trigger.byId(tag.getStringOr("on", ""));
            if (trigger == null) return null;
            Bind bind = new Bind();
            bind.trigger = trigger;
            ListTag list = tag.getListOrEmpty("do");
            for (int i = 0; i < list.size() && bind.actions.size() < MAX_ACTIONS; i++) {
                // Control characters separate the parts of the fingerprint.
                String action = list.getStringOr(i, "").replaceAll("\\p{Cntrl}+", " ").trim();
                if (!action.isEmpty()) bind.actions.add(action);
            }
            bind.fill = tag.getStringOr("mode", "run").equals("fill");
            String sneak = tag.getStringOr("sneak", "any");
            bind.sneak = sneak.equals("yes") || sneak.equals("no") ? sneak : "any";
            bind.normal = tag.getBooleanOr("normal", false);
            bind.cooldownMs = Math.clamp(tag.getIntOr("cooldown", 600), 0, 60_000);
            return bind;
        }

        String fingerprint() {
            return trigger.id + "\u0001" + String.join("\u0002", actions) + "\u0001" + fill + "\u0001" + sneak + "\u0001" + normal + "\u0001" + cooldownMs;
        }
    }

    /** What an action was done to. */
    public record Target(@Nullable Entity entity, @Nullable BlockPos pos, @Nullable BlockState state, @Nullable Direction face) {
        public static final Target NONE = new Target(null, null, null, null);

        public static Target of(Entity entity) {
            return new Target(entity, null, null, null);
        }

        public static Target of(BlockPos pos, BlockState state, @Nullable Direction face) {
            return new Target(null, pos, state, face);
        }

        @Nullable String playerName() {
            return entity instanceof Player player ? player.getGameProfile().name() : null;
        }
    }

    private static final class MissingValue extends Exception {
        MissingValue(String message) {
            super(message);
        }
    }

    private record Step(String action, long notBefore) {
    }

    private static final Deque<Step> STEPS = new ArrayDeque<>();
    private static final Map<String, Long> LAST_FIRED = new HashMap<>();
    private static long lastWarning;

    private ItemBinds() {
    }

    // ---------------------------------------------------------------- finding and saving

    /** Where an item's binds came from. */
    public enum Source {
        /** Saved for this item alone, found by its id. */
        ID,
        /** Saved for this item with this name. */
        NAME,
        /** Saved for every item of this type. */
        TYPE,
        /** In the item's custom_data. */
        ITEM,
        NONE
    }

    /** What binds are saved for. */
    public enum Scope {
        /** This very item, in its custom_data, for everyone. */
        ITEM,
        /** This very item and copies of it, on this computer. The item only gets an id. */
        ID,
        /** Items of the type with the same name, on this computer. */
        NAME,
        /** Every item of the type, on this computer. */
        TYPE
    }

    /**
     * @param message what to tell the player
     * @param item    the item as it is now
     */
    public record Saved(boolean ok, String message, ItemStack item) {
    }

    public record Found(List<Bind> binds, Source source) {
        private static final Found NOTHING = new Found(List.of(), Source.NONE);
    }

    /** What the item runs. Its own binds go first, then those for its name, those for its type and an older version's. */
    public static Found find(ItemStack stack) {
        if (stack.isEmpty()) return Found.NOTHING;
        if (keepsBinds(stack)) {
            List<Bind> own = read(stack.get(DataComponents.CUSTOM_DATA).copyTag());
            if (!own.isEmpty()) return new Found(own, Source.ITEM);
        }
        String own = bindId(stack);
        List<Bind> saved = own == null ? null : BindStore.get("", own);
        if (saved != null) return new Found(saved, Source.ID);
        String item = id(stack), name = nameOf(stack);
        saved = name == null ? null : BindStore.get(item, name);
        if (saved != null) return new Found(saved, Source.NAME);
        saved = BindStore.get(item, null);
        if (saved != null) return new Found(saved, Source.TYPE);
        CustomData data = stack.get(DataComponents.CUSTOM_DATA);
        List<Bind> old = data == null || data.isEmpty() ? List.of() : read(data.copyTag());
        return old.isEmpty() ? Found.NOTHING : new Found(old, Source.ITEM);
    }

    public static @Nullable String bindId(ItemStack stack) {
        CustomData data = stack.get(DataComponents.CUSTOM_DATA);
        String own = data == null ? "" : data.copyTag().getStringOr(ID_TAG, "");
        return own.isEmpty() ? null : own;
    }

    /** Sets the item's id, or takes it off with null. Other custom_data is kept. */
    private static void setBindId(ItemStack stack, @Nullable String own) {
        CustomData data = stack.get(DataComponents.CUSTOM_DATA);
        CompoundTag root = data == null ? new CompoundTag() : data.copyTag();
        if (own == null) root.remove(ID_TAG);
        else root.putString(ID_TAG, own);
        if (root.isEmpty()) stack.remove(DataComponents.CUSTOM_DATA);
        else stack.set(DataComponents.CUSTOM_DATA, CustomData.of(root));
    }

    private static String id(ItemStack stack) {
        return BuiltInRegistries.ITEM.getKey(stack.getItem()).toString();
    }

    /** The item's name without formatting, or null if it's just the usual one of its type. */
    public static @Nullable String nameOf(ItemStack stack) {
        String name = plain(stack);
        return name.isEmpty() || name.equals(typeName(stack)) ? null : name;
    }

    public static String typeName(ItemStack stack) {
        return plain(new ItemStack(stack.getItem()));
    }

    private static String plain(ItemStack stack) {
        String name = ChatFormatting.stripFormatting(stack.getHoverName().getString());
        return name == null ? "" : name.trim();
    }

    /** If saving for every item of the type would replace binds that are there already. */
    public static boolean typeHasBinds(ItemStack stack) {
        List<Bind> saved = BindStore.get(id(stack), null);
        return saved != null && !saved.isEmpty();
    }

    /** If the binds were put on the item to stay there. */
    static boolean keepsBinds(ItemStack stack) {
        CustomData data = stack.get(DataComponents.CUSTOM_DATA);
        return data != null && !data.isEmpty() && data.copyTag().getBooleanOr(TAG_ON_ITEM, false);
    }

    /** The item with these binds on it instead of the ones it has. */
    private static ItemStack withBinds(ItemStack stack, List<Bind> binds) {
        ItemStack after = stack.copy();
        CustomData data = after.get(DataComponents.CUSTOM_DATA);
        CompoundTag root = data == null ? new CompoundTag() : data.copyTag();
        write(root, binds);
        if (!binds.isEmpty()) root.putBoolean(TAG_ON_ITEM, true);
        if (root.isEmpty()) after.remove(DataComponents.CUSTOM_DATA);
        else after.set(DataComponents.CUSTOM_DATA, CustomData.of(root));
        return after;
    }

    /** If the server lets the player change the item in their hand. */
    public static boolean canChangeHeld() {
        Minecraft mc = Minecraft.getInstance();
        return mc.player != null && mc.gameMode != null && mc.player.isCreative();
    }

    /**
     * Saves the binds on the item or on this computer. Saving them on this computer also takes those on the item off
     * it, if it can be changed.
     *
     * @param editor takes the changed item, or null if it's the one in the hand
     */
    public static Saved save(LocalPlayer player, ItemStack stack, Scope scope, List<Bind> binds, @Nullable Consumer<ItemStack> editor) {
        boolean canChange = editor != null || canChangeHeld() && ItemStack.matches(player.getMainHandItem(), stack);
        boolean onItem = scope == Scope.ITEM;
        String own = bindId(stack);
        if ((onItem || scope == Scope.ID && own == null) && !canChange) {
            return new Saved(false, canChangeHeld() ? "Hold the item you're binding, then save again" : "The item can only be changed in creative mode", stack);
        }
        ItemStack after = canChange ? withBinds(stack, onItem ? binds : List.of()) : stack;
        if (onItem) {
            setBindId(after, null);
            if (!binds.isEmpty()) allow(hash(read(after.get(DataComponents.CUSTOM_DATA).copyTag())));
        } else if (scope == Scope.ID && own == null) {
            own = UUID.randomUUID().toString();
            setBindId(after, own);
        }
        if (!onItem && !store(after, scope, own, binds)) {
            return new Saved(false, "Couldn't write config/tfmadminpanel/item_binds.json", stack);
        }
        if (!ItemStack.matches(after, stack)) {
            if (editor != null) {
                editor.accept(after.copy());
            } else {
                give(Minecraft.getInstance(), player, player.getInventory().getSelectedSlot(), after);
            }
        }
        String message = "Saved";
        if (onItem) {
            if (binds.isEmpty() && !find(after).binds().isEmpty()) message = "Taken off the item, but the binds on your computer for it still work";
            else if (editor != null) message = "Now press Save in the item editor too";
            else if (!binds.isEmpty()) message = "Saved on the item, so you can share it";
        } else if (keepsBinds(after)) {
            message = "Saved, but this one keeps its own binds until you save it in creative mode";
        } else if (editor != null && !ItemStack.matches(after, stack)) {
            message = "Now press Save in the item editor too";
        }
        return new Saved(true, message, after);
    }

    /**
     * Turns binds saved for a name or a type by an older version into binds for this item only, the first time a
     * matching item is held in creative. Every matching item carried then gets the same id.
     */
    private static void convertOld(Minecraft mc) {
        LocalPlayer player = mc.player;
        if (player == null || mc.gameMode == null || !player.isCreative() || mc.gui.screen() != null) return;
        ItemStack held = player.getMainHandItem();
        if (held.isEmpty()) return;
        Source source = find(held).source();
        if (source != Source.NAME && source != Source.TYPE) return;
        String item = id(held), name = source == Source.NAME ? nameOf(held) : null;
        BindStore.Entry old = BindStore.old(item, name);
        if (old == null) return;
        String own = UUID.randomUUID().toString();
        BindStore.put("", own, old.binds);
        old.converted = true;
        if (!BindStore.save()) {
            old.converted = false;
            BindStore.put("", own, null);
            return;
        }
        for (int slot = 0; slot <= 40; slot++) {
            ItemStack stack = player.getInventory().getItem(slot);
            if (stack.isEmpty() || bindId(stack) != null || keepsBinds(stack) || !id(stack).equals(item)
                    || name != null && !name.equals(nameOf(stack))) continue;
            ItemStack after = stack.copy();
            setBindId(after, own);
            give(mc, player, slot, after);
        }
        overlay(player, "Item binds now work on this item only", ChatFormatting.AQUA);
    }

    private static void give(Minecraft mc, LocalPlayer player, int slot, ItemStack stack) {
        player.getInventory().setItem(slot, stack.copy());
        // Creative slot numbers: hotbar 36-44, armor 8-5, offhand 45.
        int menuSlot = slot < 9 ? 36 + slot : slot < 36 ? slot : slot < 40 ? 44 - slot : 45;
        mc.gameMode.handleCreativeModeItemAdd(stack.copy(), menuSlot);
    }

    /** The part of {@link #save} that concerns the file. */
    static boolean store(ItemStack stack, Scope scope, @Nullable String own, List<Bind> binds) {
        List<BindStore.Entry> before = BindStore.snapshot();
        String item = id(stack), ownName = nameOf(stack);
        if (scope == Scope.ID) {
            // Moved from the name to this item: others with the name must stop running them.
            if (find(stack).source() == Source.NAME) BindStore.put(item, ownName, null);
            // Kept even when empty, so binds for the name or type don't apply to this item.
            BindStore.put("", own, binds);
        } else {
            String name = scope == Scope.NAME ? ownName : null;
            // Binds for this item or its name would hide the new ones.
            if (own != null) BindStore.put("", own, null);
            if (ownName != null) BindStore.put(item, ownName, null);
            BindStore.put(item, name, null);
            // Without an empty entry, less specific or older binds would come back.
            if (!binds.isEmpty() || !find(stack).binds().isEmpty()) BindStore.put(item, name, binds);
        }
        if (BindStore.save()) return true;
        BindStore.restore(before);
        return false;
    }

    // ---------------------------------------------------------------- NBT

    /** Binds from a tag, including those of the older single-command tools. */
    public static List<Bind> read(CompoundTag root) {
        List<Bind> out = new ArrayList<>();
        ListTag list = root.getListOrEmpty(TAG);
        for (int i = 0; i < list.size(); i++) {
            Bind bind = Bind.fromTag(list.getCompoundOrEmpty(i));
            if (bind != null) out.add(bind);
        }
        CompoundTag tool = root.getCompoundOrEmpty(BanHammerHandler.TAG_TOOL);
        String cmd = tool.getStringOr("cmd", root.getStringOr(BanHammerHandler.TAG_CMD_SHORT, "")).trim();
        if (!cmd.isEmpty()) {
            cmd = withPlayer(cmd.replaceAll("\\p{Cntrl}+", " "));
            String on = tool.getStringOr("trigger", "attack").toLowerCase(Locale.ROOT);
            for (Trigger trigger : List.of(Trigger.HIT_PLAYER, Trigger.USE_PLAYER)) {
                boolean hit = trigger == Trigger.HIT_PLAYER;
                if (!on.equals("both") && hit == on.equals("interact")) continue;
                Bind bind = Bind.of(trigger, cmd.startsWith("@") || cmd.startsWith("/") ? cmd : "/" + cmd);
                bind.fill = tool.getStringOr("mode", "run").equalsIgnoreCase("prefill");
                bind.old = true;
                out.add(bind);
            }
        }
        return out;
    }

    /** The older tools and /banhammer bind put the hit player last if the command doesn't mention one. */
    static String withPlayer(String command) {
        command = command.replace("{target}", "{player}");
        boolean mentioned = command.startsWith("@") || command.contains("{player}") || command.contains("{ip}") || command.contains("{range");
        return mentioned ? command : command + " {player}";
    }

    /** Replaces every bind in the tag, old ones included. */
    public static void write(CompoundTag root, List<Bind> binds) {
        root.remove(BanHammerHandler.TAG_TOOL);
        root.remove(BanHammerHandler.TAG_CMD_SHORT);
        root.remove(TAG);
        root.remove(TAG_ON_ITEM);
        if (binds.isEmpty()) return;
        ListTag list = new ListTag();
        for (Bind bind : binds) list.add(bind.toTag());
        root.put(TAG, list);
    }

    // ---------------------------------------------------------------- trust

    private static String hash(List<Bind> binds) {
        StringBuilder all = new StringBuilder();
        for (Bind bind : binds) all.append(bind.fingerprint()).append('\u0003');
        try {
            return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(all.toString().getBytes(StandardCharsets.UTF_8)));
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException(e);
        }
    }

    /** Binds of ready-made tools: those of the toolkit. */
    private static final Set<String> READY_MADE = new HashSet<>();
    /** The binds the last warning was about. */
    private static @Nullable String waiting;

    /**
     * Binds saved on this computer always run. Those on an item do if they were made or allowed here, are ready-made,
     * or all come from an older tool's tag. The same binds only need to be allowed once, whatever item they're on.
     */
    public static boolean mayRun(Found found) {
        if (found.source() != Source.ITEM || found.binds().stream().allMatch(b -> b.old)) return true;
        String hash = hash(found.binds());
        return READY_MADE.contains(hash) || AdminPresets.get().trustedBinds.contains(hash);
    }

    /** Lets the binds in this custom_data run without asking. Older versions of Infinity Item Editor call this too, when the toolkit was in there. */
    public static void addReadyMade(CompoundTag customData) {
        READY_MADE.add(hash(read(customData)));
    }

    private static void allow(String hash) {
        List<String> allowed = AdminPresets.get().trustedBinds;
        if (allowed.contains(hash)) return;
        allowed.add(hash);
        AdminPresets.save();
    }

    /** Allows the binds that were last listed in chat, which may not be those of the item in the hand now. */
    static Component allowWaiting() {
        if (waiting == null) return Component.literal("[Item Binds] There's nothing to allow.").withStyle(ChatFormatting.GRAY);
        allow(waiting);
        waiting = null;
        return Component.literal("[Item Binds] Allowed. Items with these binds work from now on.").withStyle(ChatFormatting.GREEN);
    }

    // ---------------------------------------------------------------- firing

    /** If a bind of the held item stops this action, without running anything. */
    public static boolean stops(Trigger trigger) {
        LocalPlayer player = Minecraft.getInstance().player;
        if (player == null || !AdminPresets.get().banHammerEnabled) return false;
        Found found = find(player.getMainHandItem());
        if (found.binds().isEmpty() || !mayRun(found)) return false;
        for (Bind bind : found.binds()) if (matches(bind, trigger, player) && !bind.normal && trigger.stoppable) return true;
        return false;
    }

    /** If a bind already took this press of the use button. Until it's let go, the item does nothing else. */
    private static boolean useTaken;

    /**
     * If the held item must not do its normal thing on a right-click that ran no bind. Ready-made and older tools never
     * do it, so a click without the Shift they need doesn't place, throw or eat them. Other bound items only don't
     * while the button that ran a bind is still held.
     */
    public static boolean blocksUse(Trigger trigger) {
        LocalPlayer player = Minecraft.getInstance().player;
        if (player == null || !AdminPresets.get().banHammerEnabled) return false;
        if (useTaken) return true;
        List<Bind> binds = find(player.getMainHandItem()).binds();
        if (!isTool(binds)) return false;
        boolean wantsShift = !player.isShiftKeyDown() && binds.stream().anyMatch(b -> b.trigger == trigger && b.sneak.equals("yes"));
        if (wantsShift) overlay(player, "Hold Shift to use this", ChatFormatting.YELLOW);
        return true;
    }

    /** As {@link #blocksUse}, but doors, chests and the like still open with a tool in the hand. */
    public static boolean blocksUseOn(Level level, BlockPos pos, BlockState state) {
        LocalPlayer player = Minecraft.getInstance().player;
        if (!useTaken && player != null && !player.isShiftKeyDown() && opens(level, pos, state)) return false;
        return blocksUse(Trigger.USE_BLOCK);
    }

    /** If the block takes the click itself, before the item gets it. */
    private static boolean opens(Level level, BlockPos pos, BlockState state) {
        Block block = state.getBlock();
        if (block instanceof DoorBlock || block instanceof TrapDoorBlock) return !state.is(Blocks.IRON_DOOR) && !state.is(Blocks.IRON_TRAPDOOR);
        return block instanceof FenceGateBlock || block instanceof ButtonBlock || block instanceof LeverBlock || block instanceof BedBlock
                || block instanceof EnderChestBlock || state.getMenuProvider(level, pos) != null;
    }

    /** If these are the binds of a ready-made or older tool, an item that's only there to run them. */
    private static boolean isTool(List<Bind> binds) {
        return !binds.isEmpty() && (binds.stream().allMatch(b -> b.old) || READY_MADE.contains(hash(binds)));
    }

    /** Right-clicking a mob or player with a tool that has no bind for that counts as using it in the air. */
    static boolean useToolOn(Entity target, Trigger trigger) {
        if (useTaken) return true;
        LocalPlayer player = Minecraft.getInstance().player;
        if (player == null || !AdminPresets.get().banHammerEnabled || !isTool(find(player.getMainHandItem()).binds())) return false;
        // Boats and minecarts take no items, so getting in is fine.
        if (target instanceof VehicleEntity && !player.isShiftKeyDown()) return false;
        if (find(player.getMainHandItem()).binds().stream().anyMatch(b -> b.trigger == trigger)) return true;
        return fire(Trigger.USE_AIR, Target.NONE) || blocksUse(Trigger.USE_AIR);
    }

    private static boolean matches(Bind bind, Trigger trigger, LocalPlayer player) {
        return bind.trigger == trigger && !bind.actions.isEmpty()
                && (bind.sneak.equals("any") || bind.sneak.equals("yes") == player.isShiftKeyDown());
    }

    /** Runs the held item's binds for this action. True if the normal action should not happen. */
    public static boolean fire(Trigger trigger, Target target) {
        Minecraft mc = Minecraft.getInstance();
        LocalPlayer player = mc.player;
        if (player == null || !AdminPresets.get().banHammerEnabled) return false;
        Found found = find(player.getMainHandItem());
        List<Bind> binds = found.binds();
        if (undoes(binds, trigger, player)) {
            // Once per click, however long the button is held.
            if (!useTaken) BanUndo.undo(mc, hash(binds));
            useTaken = true;
            return true;
        }
        if (binds.stream().noneMatch(b -> matches(b, trigger, player))) return false;
        if (!mayRun(found)) {
            askToAllow(player, found.binds());
            return false;
        }
        boolean stop = false;
        long now = System.currentTimeMillis();
        for (int i = 0; i < binds.size(); i++) {
            Bind bind = binds.get(i);
            if (!matches(bind, trigger, player)) continue;
            stop |= !bind.normal && trigger.stoppable;
            String key = i + ":" + trigger.id + ":" + target.playerName();
            Long last = LAST_FIRED.get(key);
            if (last != null && now - last < bind.cooldownMs) continue;
            LAST_FIRED.put(key, now);
            run(mc, player, bind, target, binds);
        }
        if (stop && trigger.use) useTaken = true;
        return stop;
    }

    /** If this is Shift + right-click with a ready-made or older ban tool that has no other use for it: that undoes its last ban. */
    private static boolean undoes(List<Bind> binds, Trigger trigger, LocalPlayer player) {
        return trigger.use && player.isShiftKeyDown() && undoesBans(binds, trigger) && isTool(binds);
    }

    static boolean undoesBans(List<Bind> binds, Trigger trigger) {
        return binds.stream().noneMatch(b -> b.trigger == trigger && b.sneak.equals("yes"))
                && binds.stream().anyMatch(b -> b.actions.stream().anyMatch(action -> BanUndo.bans(stripSlash(action))));
    }

    /** Lists everything someone else's item would run, with a button to allow it. */
    private static void askToAllow(LocalPlayer player, List<Bind> binds) {
        long now = System.currentTimeMillis();
        String hash = hash(binds);
        if (hash.equals(waiting) && now - lastWarning < 5000L) return;
        lastWarning = now;
        waiting = hash;
        MutableComponent message = Component.literal("[Item Binds] ").withStyle(ChatFormatting.GOLD)
                .append(Component.literal("Someone else bound this item. It would run, as you:").withStyle(ChatFormatting.YELLOW));
        for (Bind bind : binds) {
            message.append(Component.literal("\n" + bind.trigger.label + (bind.sneak.equals("yes") ? " + Shift" : "") + ": ").withStyle(ChatFormatting.GRAY));
            for (int i = 0; i < bind.actions.size(); i++) {
                // Color codes and invisible characters could hide what it does.
                String action = bind.actions.get(i).replace('§', '&').replaceAll("\\p{Cf}", "?");
                if (i > 0) message.append(Component.literal(", ").withStyle(ChatFormatting.GRAY));
                // The whole action stays readable on hover.
                String shown = action.length() > 100 ? action.substring(0, 100) + "… (hover for all " + action.length() + " letters)" : action;
                message.append(Component.literal(shown).withStyle(style -> style.withColor(ChatFormatting.WHITE)
                        .withHoverEvent(new HoverEvent.ShowText(Component.literal(action)))));
            }
        }
        message.append(Component.literal("\n[Allow]").withStyle(style -> style.withColor(ChatFormatting.GREEN).withBold(true)
                .withClickEvent(new ClickEvent.RunCommand("/banhammer allow"))
                .withHoverEvent(new HoverEvent.ShowText(Component.literal("Lets every item with exactly these binds run them")))));
        player.sendSystemMessage(message);
    }

    private static void run(Minecraft mc, LocalPlayer player, Bind bind, Target target, List<Bind> all) {
        String name = target.playerName();
        List<String> resolved = new ArrayList<>();
        try {
            // All of them first: half a sequence is worse than none.
            for (String action : bind.actions) {
                String done = resolve(action, target);
                // "@smartph" alone means the player this was done to.
                if (name != null && done.startsWith("@") && !done.contains(" ")) done += " " + name;
                resolved.add(done);
            }
        } catch (MissingValue e) {
            overlay(player, e.getMessage(), ChatFormatting.RED);
            return;
        }
        if (name != null) AdminPresets.targetPlayer = name;
        for (String action : resolved) if (BanUndo.bans(stripSlash(action))) BanUndo.expect(hash(all), stripSlash(action));

        // Shift swaps between running and filling, unless the bind already uses Shift for something.
        boolean flip = bind.trigger.player && bind.sneak.equals("any") && player.isShiftKeyDown();
        if (bind.fill != flip) {
            for (String action : resolved) {
                if (action.startsWith("@") || isWait(action)) continue;
                if (isChat(action)) ChatPrefill.prefillText(mc, action.substring(5).trim());
                else ChatPrefill.prefillLiteral(mc, action);
                return;
            }
        }
        if (STEPS.size() + resolved.size() > MAX_WAITING_STEPS) {
            overlay(player, "Too many bind actions waiting", ChatFormatting.RED);
            return;
        }
        long at = System.currentTimeMillis();
        for (String action : resolved) {
            Matcher wait = WAIT.matcher(action);
            if (wait.matches()) {
                long amount = Long.parseLong(wait.group(1));
                at += "ms".equalsIgnoreCase(wait.group(2)) ? amount : amount * 1000L;
                continue;
            }
            STEPS.addLast(new Step(action, at));
            if (name != null && !action.startsWith("@") && !isChat(action)) {
                BanHammerHandler.sendWhackReceipt(mc, "Bind", name, stripSlash(action));
            }
        }
        overlay(player, bind.trigger.label + (name == null ? "" : " " + name) + ": " + resolved.getFirst(), ChatFormatting.AQUA);
    }

    private static boolean isWait(String action) {
        return WAIT.matcher(action).matches();
    }

    private static boolean isChat(String action) {
        return action.regionMatches(true, 0, "chat:", 0, 5);
    }

    private static String stripSlash(String command) {
        return command.startsWith("/") ? command.substring(1).trim() : command.trim();
    }

    /** Called every client tick. */
    static void tick(Minecraft mc) {
        if (!mc.options.keyUse.isDown()) useTaken = false;
        if (mc.player == null || mc.getConnection() == null) {
            STEPS.clear();
            return;
        }
        convertOld(mc);
        // One at a time and only once the last command is out, so chat can't overtake commands.
        if (!STEPS.isEmpty() && AdminPresets.allSent() && STEPS.getFirst().notBefore() <= System.currentTimeMillis()) {
            String action = STEPS.removeFirst().action();
            if (isChat(action)) {
                String text = action.substring(5).trim();
                if (!text.isEmpty()) mc.getConnection().sendChat(text.length() > 256 ? text.substring(0, 256) : text);
            } else if (action.startsWith("@")) {
                runInternal(mc, action);
            } else {
                AdminPresets.enqueue(stripSlash(action));
            }
        }
    }

    private static void runInternal(Minecraft mc, String action) {
        String[] parts = action.split("\\s+", 2);
        if (parts[0].equalsIgnoreCase("@undoban")) {
            BanUndo.undo(mc, null);
            return;
        }
        String argument = parts.length > 1 ? parts[1] : AdminPresets.targetPlayer;
        if (argument == null || argument.isBlank()) {
            overlay(mc.player, parts[0] + " needs a player, such as " + parts[0] + " {player}", ChatFormatting.RED);
            return;
        }
        switch (parts[0].toLowerCase(Locale.ROOT)) {
            case "@smartph" -> SmartPhLookup.run(argument);
            case "@smartalts" -> SmartPhLookup.runAlts(argument);
            case "@iplookup" -> IpLookupService.lookupPlayerOrIp(argument);
            case "@ck" -> CreativeKillCheck.check(argument);
            case "@pickpocket" -> CoinGrab.pick(argument);
            case "@copy" -> {
                mc.keyboardHandler.setClipboard(argument);
                overlay(mc.player, "Copied " + argument, ChatFormatting.AQUA);
            }
            default -> overlay(mc.player, "Unknown bind action " + parts[0], ChatFormatting.RED);
        }
    }

    private static void overlay(LocalPlayer player, String text, ChatFormatting color) {
        player.sendOverlayMessage(Component.literal(text).withStyle(color));
    }

    // ---------------------------------------------------------------- variables

    /** Fills in the variables. Unknown {words} are left alone, as JSON and SNBT use braces too. */
    private static String resolve(String action, Target target) throws MissingValue {
        Matcher m = VARIABLE.matcher(action);
        StringBuilder out = new StringBuilder();
        while (m.find()) {
            String value = value(m.group(1), target);
            m.appendReplacement(out, Matcher.quoteReplacement(value == null ? m.group() : value));
        }
        m.appendTail(out);
        return out.toString().replaceAll("[\\r\\n]+", " ").trim();
    }

    private static @Nullable String value(String name, Target target) throws MissingValue {
        LocalPlayer self = Minecraft.getInstance().player;
        String player = target.playerName();
        return switch (name) {
            case "player" -> need(player, "a player");
            case "ip" -> {
                String ip = IntelStore.ipFor(need(player, "a player"));
                yield ip.isEmpty() ? player : ip;
            }
            case "range24" -> AdminPresets.toRange24(need(player, "a player"));
            case "range16" -> AdminPresets.toRange16(need(player, "a player"));
            case "uuid" -> need(target.entity(), "a player or mob").getUUID().toString();
            case "entity" -> BuiltInRegistries.ENTITY_TYPE.getKey(need(target.entity(), "a player or mob").getType()).toString();
            case "ex" -> Integer.toString(need(target.entity(), "a player or mob").blockPosition().getX());
            case "ey" -> Integer.toString(need(target.entity(), "a player or mob").blockPosition().getY());
            case "ez" -> Integer.toString(need(target.entity(), "a player or mob").blockPosition().getZ());
            case "block" -> BuiltInRegistries.BLOCK.getKey(need(target.state(), "a block").getBlock()).toString();
            case "bx" -> Integer.toString(need(target.pos(), "a block").getX());
            case "by" -> Integer.toString(need(target.pos(), "a block").getY());
            case "bz" -> Integer.toString(need(target.pos(), "a block").getZ());
            case "face" -> need(target.face(), "a block side").getName();
            case "self" -> self.getGameProfile().name();
            case "x" -> Integer.toString(self.blockPosition().getX());
            case "y" -> Integer.toString(self.blockPosition().getY());
            case "z" -> Integer.toString(self.blockPosition().getZ());
            case "world" -> self.level().dimension().identifier().toString();
            case "item" -> BuiltInRegistries.ITEM.getKey(self.getMainHandItem().getItem()).toString();
            case "nearest" -> need(nearest(self), "another player nearby");
            case "random" -> need(random(self), "another player online");
            case "target" -> need(blankToNull(AdminPresets.targetPlayer), "a target picked in the TFM panel");
            case "reason" -> AdminPresets.reason == null ? "" : AdminPresets.reason.trim();
            case "duration" -> AdminPresets.duration == null ? "" : AdminPresets.duration.trim();
            case "time" -> AdminPresets.coTime;
            case "radius" -> AdminPresets.coRadius;
            case "clip" -> need(blankToNull(Minecraft.getInstance().keyboardHandler.getClipboard()), "text on the clipboard");
            default -> null;
        };
    }

    private static <T> T need(@Nullable T value, String what) throws MissingValue {
        if (value == null) throw new MissingValue("This bind needs " + what);
        return value;
    }

    private static @Nullable String blankToNull(@Nullable String text) {
        return text == null || text.isBlank() ? null : text.trim();
    }

    private static @Nullable String nearest(LocalPlayer self) {
        Player best = null;
        for (Player other : self.level().players()) {
            if (other != self && (best == null || other.distanceToSqr(self) < best.distanceToSqr(self))) best = other;
        }
        return best == null ? null : best.getGameProfile().name();
    }

    private static @Nullable String random(LocalPlayer self) {
        List<String> names = new ArrayList<>();
        for (NameSuggester.Match match : NameSuggester.matches("")) {
            if (!match.name().equals(self.getGameProfile().name())) names.add(match.name());
        }
        return names.isEmpty() ? null : names.get(ThreadLocalRandom.current().nextInt(names.size()));
    }
}
