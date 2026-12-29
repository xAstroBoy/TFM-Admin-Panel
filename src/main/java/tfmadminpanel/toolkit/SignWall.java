package tfmadminpanel.toolkit;

import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.multiplayer.MultiPlayerGameMode;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.component.DataComponents;
import net.minecraft.network.chat.Component;
import net.minecraft.network.protocol.game.ServerboundPlayerInputPacket;
import net.minecraft.world.Container;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.entity.player.Input;
import net.minecraft.world.item.DyeColor;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.context.BlockPlaceContext;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.LightLayer;
import net.minecraft.world.level.block.LiquidBlock;
import net.minecraft.world.level.block.SignBlock;
import net.minecraft.world.level.block.WallSignBlock;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.entity.CommandBlockEntity;
import net.minecraft.world.level.block.entity.LecternBlockEntity;
import net.minecraft.world.level.block.entity.SignBlockEntity;
import net.minecraft.world.level.block.entity.SignText;
import net.minecraft.world.level.block.entity.SignTextSlot;
import net.minecraft.world.level.block.entity.SpawnerBlockEntity;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.Vec3;
import org.jspecify.annotations.Nullable;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Deque;
import java.util.List;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Builds a wall of written signs from one item, by placing the blocks and signs one after the other as a player would.
 * That needs creative mode and no commands.
 */
public final class SignWall {
    /** Signs in a row, and on the wall with a header. */
    private static final int COLUMNS = 5, WIDE = 7;
    /** Ticks before the next wall, so holding the button doesn't start another one. */
    private static final int PAUSE = 10;
    /** Ticks to click a second time in the admin world. */
    private static final int CONFIRM = 100;
    /** Ticks to wait for the server's answer to the last block, and how often to place again what it refused. */
    private static final int ANSWER = 12, ROUNDS = 6;
    /** The server allows a block more than the game's own reach. */
    static final double REACH = 0.9;
    /** From this block light on, a sign can be read at night without glowing. */
    private static final int BRIGHT = 9;

    /**
     * One block to place.
     *
     * @param face the side of the wall a sign goes on, or null for a block of the wall itself
     */
    public record Step(BlockPos pos, ItemStack stack, @Nullable Direction face) {
    }

    /** What's left to place in this round. */
    private static final Deque<Step> STEPS = new ArrayDeque<>();
    /** The whole wall, to check it afterwards. */
    private static List<Step> wall = List.of();
    /** Where a wall is being built, or null if none is. */
    private static @Nullable Level level;
    /** The last spot that was cleared, so it's tried only once a round. */
    private static @Nullable BlockPos broken;
    private static int signs, pause, wait, round;
    /** Ticks left to confirm a wall in the admin world, and whether the button was let go since the first click. */
    private static int confirm;
    private static boolean released;
    /** The hotbar slot that is used, what was in it, and the slot that was selected. */
    private static int slot, before;
    private static ItemStack kept = ItemStack.EMPTY;
    private static ItemStack held = ItemStack.EMPTY;

    /** Ticks to wait after the first block, if it isn't known yet whether the inspector is on. */
    static final int PROBE = 30;
    /** What CoreProtect says when its inspector is switched, and what it answers to a click while it's on. */
    private static final Pattern SWITCHED = Pattern.compile("CoreProtect - Inspector (?:now|already) (enabled|disabled)\\.");
    private static final Pattern INSPECTED = Pattern.compile("-{3,} .+ -{3,} \\(x-?\\d+/y-?\\d+/z-?\\d+\\)"
            + "|CoreProtect - (?:No .+ found (?:at|for) .+|Database busy.*)");
    /** The connection the two below are about. The server may keep the inspector on after rejoining, without a word. */
    private static @Nullable Object server;
    /** Whether CoreProtect's inspector is on, and whether that's certain. */
    private static boolean inspector, certain;
    /** Whether the first block is out and its answer awaited. */
    private static boolean probing;

    private SignWall() {
    }

    /**
     * Follows CoreProtect's inspector. With it on, every block of a wall would be a lookup instead of being placed.
     *
     * @param message a line the server sent, before any mod hides it from chat
     */
    public static void onMessage(String message) {
        checkServer();
        Boolean on = inspects(message, level != null || WallRemover.busy());
        if (on == null) return;
        inspector = on;
        certain = true;
    }

    /** Whether this line means that the inspector is on or off, or null if it says nothing about it. */
    static @Nullable Boolean inspects(String message, boolean building) {
        String line = message.replaceAll("§.", "").strip();
        Matcher switched = SWITCHED.matcher(line);
        if (switched.matches()) return switched.group(1).equals("enabled");
        // Another page of an old lookup looks the same, so this only counts while a wall is being built.
        return building && INSPECTED.matcher(line).matches() ? true : null;
    }

    private static void checkServer() {
        Object now = Minecraft.getInstance().getConnection();
        if (now == server) return;
        server = now;
        inspector = certain = false;
    }

    static boolean inspectorOn() {
        checkServer();
        return inspector;
    }

    static boolean inspectorCertain() {
        return certain;
    }

    /** It didn't answer to a click on a block. */
    static void inspectorIsOff() {
        certain = true;
    }

    /** The right click on a block. Null leaves it to the game. */
    public static @Nullable InteractionResult click(LocalPlayer player, InteractionHand hand, BlockHitResult hit) {
        // The clicks of the builder itself come through here too, with a block or a sign in hand.
        List<ItemStack> wanted = SafetySigns.wall(player.getItemInHand(hand));
        boolean remover = hand == InteractionHand.MAIN_HAND && SafetySigns.isRemover(player.getItemInHand(hand));
        if (wanted.isEmpty() && !remover || player.isSpectator()) return null;
        if (level != null || pause > 0 || WallRemover.busy()) return InteractionResult.FAIL;
        ClientLevel world = Minecraft.getInstance().level;
        if (world == null) return null;
        if (remover) return WallRemover.click(player, world, hit);
        if (!player.isCreative()) return refuse(player, "creative");
        checkServer();
        if (inspector) return refuse(player, "inspector");
        List<ItemStack> top = SafetySigns.top(player.getItemInHand(hand), player.getScoreboardName());

        // A sign on a wall stands for the wall behind it, so another set of signs can take its place.
        BlockState clicked = world.getBlockState(hit.getBlockPos());
        Direction side = clicked.getBlock() instanceof WallSignBlock ? clicked.getValue(WallSignBlock.FACING) : hit.getDirection();
        if (side == Direction.DOWN) return refuse(player, "ceiling");
        boolean onWall = side.getAxis().isHorizontal();
        Direction face = onWall ? side : player.getDirection().getOpposite();
        BlockPos at = clicked.getBlock() instanceof WallSignBlock ? hit.getBlockPos().relative(side.getOpposite())
                : onWall ? hit.getBlockPos() : new BlockPlaceContext(player, hand, player.getItemInHand(hand), hit).getClickedPos();
        if (onWall) {
            // Above the floor, rather than digging into it.
            int below = (rows(wanted.size(), columns(top)) - 1) / 2;
            for (int i = 0; i < below && world.getBlockState(at.below(below).relative(face)).isSolid()
                    && !(world.getBlockState(at.below(below).relative(face)).getBlock() instanceof SignBlock); i++) at = at.above();
        }
        // The shroomlights of the wall with a header light its signs, and so may lamps near a wall that's there.
        BlockPos front = at.relative(face);
        boolean glow = onWall ? world.getBrightness(LightLayer.BLOCK, front) < BRIGHT : top.isEmpty();
        List<Step> steps = plan(wanted, at, face, onWall, top, glow);
        // The back only gets signs where there's room, so a wall in front of a house doesn't break the house.
        steps.removeIf(step -> {
            BlockState there = world.getBlockState(step.pos());
            return step.face() == face.getOpposite() && !there.canBeReplaced() && !(there.getBlock() instanceof SignBlock);
        });
        for (Step step : steps) {
            if (ready(world, step)) continue;
            // Signs are placed by clicking the block they're on.
            BlockPos click = step.face() != null ? step.pos().relative(step.face().getOpposite()) : step.pos();
            if (!player.isWithinBlockInteractionRange(click, REACH)) return refuse(player, "far");
            if (!clearable(world, step.pos())) return refuse(player, "noroom");
            if (step.face() == null && player.getBoundingBox().intersects(new AABB(step.pos()))) return refuse(player, "close");
        }
        // TotalFreedom's world for admins, which the server calls minecraft:adminworld. Holding the button isn't a second click.
        if (world.dimension().identifier().getPath().equalsIgnoreCase("adminworld") && (confirm == 0 || !released)) {
            if (confirm == 0) released = false;
            confirm = CONFIRM;
            return refuse(player, "adminworld");
        }
        confirm = 0;

        STEPS.addAll(steps);
        wall = steps;
        round = 0;
        wait = 0;
        level = world;
        broken = null;
        signs = (int) steps.stream().filter(step -> step.face() != null).count();
        before = player.getInventory().getSelectedSlot();
        int empty = player.getInventory().getFreeSlot();
        slot = empty >= 0 && empty < 9 ? empty : before;
        kept = player.getInventory().getItem(slot).copy();
        held = ItemStack.EMPTY;
        WallRemover.begin(world, steps);
        return InteractionResult.SUCCESS;
    }

    private static int columns(List<ItemStack> top) {
        return top.isEmpty() ? COLUMNS : WIDE;
    }

    private static int rows(int signs, int columns) {
        return (signs + columns - 1) / columns;
    }

    /**
     * What to place, in order: the wall from the middle of its lowest row up, then the signs from the top left. A new wall
     * with a header has the signs on both sides, any other only on the front.
     *
     * @param written the signs in reading order
     * @param at     the middle of the wall: its lowest block on the ground, or the clicked block of a wall that's there
     * @param face   the side the signs are on
     * @param onWall whether to use the wall that's there; only gaps in it are filled
     * @param header signs above the others on a new wall: in the middle, on the left and on the right, or none. With them the
     *               wall is made to be noticed: every row on one band of bright blocks in the color of its signs, in a dark
     *               frame. All of it is even on purpose, as single lamps or blocks in another color soon look like the eyes
     *               and mouth of a face.
     * @param glow   whether the signs glow; those above the others always do
     */
    public static List<Step> plan(List<ItemStack> written, BlockPos at, Direction face, boolean onWall, List<ItemStack> header, boolean glow) {
        List<ItemStack> signs = written.stream().map(sign -> light(sign, glow)).toList();
        List<ItemStack> top = header.stream().map(sign -> light(sign, true)).toList();
        int columns = columns(top), rows = rows(signs.size(), columns);
        // On the ground the lowest row stays empty, as nobody reads a sign at their feet.
        BlockPos lowest = onWall ? at.below((rows - 1) / 2) : at.above();
        Direction right = face.getOpposite().getClockWise();
        List<Step> steps = new ArrayList<>();
        boolean frame = !top.isEmpty() && !onWall;
        ItemStack plain = new ItemStack(Items.POLISHED_BLACKSTONE_BRICKS);
        int edge = columns / 2 + (frame ? 1 : 0);
        for (int y = onWall ? 0 : -1; y < rows + (frame ? 1 : 0); y++) {
            // One stack for the whole band, as the builder only switches items when the stack changes.
            boolean bright = frame && y >= 0 && y < rows;
            ItemStack inside = bright ? band(signs.get((rows - 1 - y) * columns)) : plain;
            // From the middle outwards, so each block has one to be placed against.
            for (int i = 0; i <= edge * 2; i++) {
                int side = i % 2 == 0 ? i / 2 : -(i + 1) / 2;
                steps.add(new Step(lowest.above(y).relative(right, side), bright && Math.abs(side) == edge ? plain : inside, null));
            }
        }
        for (int i = 0; frame && i < top.size(); i++) {
            int side = i == 0 ? 0 : i == 1 ? -2 : 2;
            BlockPos row = lowest.above(rows);
            steps.add(new Step(row.relative(right, side).relative(face), top.get(i), face));
            steps.add(new Step(row.relative(right, -side).relative(face.getOpposite()), top.get(i), face.getOpposite()));
        }
        // Both sides of a wall with a header read from the left, so each sign is at the other end on the back.
        for (int i = 0; i < signs.size(); i++) {
            BlockPos row = lowest.above(rows - 1 - i / columns);
            int side = i % columns - columns / 2;
            steps.add(new Step(row.relative(right, side).relative(face), signs.get(i), face));
            if (frame) steps.add(new Step(row.relative(right, -side).relative(face.getOpposite()), signs.get(i), face.getOpposite()));
        }
        return steps;
    }

    /**
     * The sign as it goes on a wall, where dozens are seen at once. The game draws the back of every sign, even inside a
     * wall, and glowing text nine times over from closer than 16 blocks, which costs a lot of frames.
     */
    private static ItemStack light(ItemStack sign, boolean glow) {
        ItemStack stack = sign.copy();
        SignText text = stack.get(DataComponents.SIGN_TEXT_FRONT);
        if (text != null) stack.set(DataComponents.SIGN_TEXT_FRONT, text.withGlowingText(glow));
        stack.remove(DataComponents.SIGN_TEXT_BACK);
        return stack;
    }

    /** The blocks behind a row of signs, in the dye color of this sign. */
    private static ItemStack band(ItemStack sign) {
        SignText text = sign.get(DataComponents.SIGN_TEXT_FRONT);
        DyeColor color = text == null ? DyeColor.BLACK : text.getColor();
        return new ItemStack(switch (color) {
            case RED -> Items.REDSTONE_BLOCK;
            case ORANGE -> Items.SHROOMLIGHT;
            case YELLOW -> Items.GOLD_BLOCK;
            case GREEN -> Items.EMERALD_BLOCK;
            default -> Items.CONCRETE.pick(color);
        });
    }

    /** Whether this step is done: for the wall any block that a sign can hang on, for a sign the same text on the same side. */
    private static boolean ready(Level level, Step step) {
        BlockState state = level.getBlockState(step.pos());
        if (step.face() == null) return state.isSolid() && !state.canBeReplaced() && !(state.getBlock() instanceof SignBlock);
        if (!(state.getBlock() instanceof WallSignBlock) || state.getValue(WallSignBlock.FACING) != step.face()) return false;
        SignText wanted = step.stack().get(DataComponents.SIGN_TEXT_FRONT);
        if (wanted == null || !(level.getBlockEntity(step.pos()) instanceof SignBlockEntity sign)) return false;
        // Signs from before walls were made lighter to draw are replaced.
        SignText there = sign.getText(SignTextSlot.FRONT);
        return words(wanted).equals(words(there)) && wanted.hasGlowingText() == there.hasGlowingText()
                && !sign.getText(SignTextSlot.BACK).hasMessage(false);
    }

    private static List<String> words(SignText text) {
        return text.getMessages(false).stream().map(Component::getString).toList();
    }

    /** Whether something has to be broken first. That includes snow: the game calls it replaceable, but not when it's thick. */
    private static boolean blocked(Level level, BlockPos pos) {
        BlockState state = level.getBlockState(pos);
        return !state.isAir() && !(state.getBlock() instanceof LiquidBlock);
    }

    /** Whether what's here may be broken. Chests and others that can hold something are left alone. */
    private static boolean clearable(Level level, BlockPos pos) {
        BlockEntity entity = level.getBlockEntity(pos);
        return !(entity instanceof Container || entity instanceof LecternBlockEntity || entity instanceof CommandBlockEntity
                || entity instanceof SpawnerBlockEntity);
    }

    private static InteractionResult refuse(LocalPlayer player, String key) {
        player.sendOverlayMessage(message(key));
        return InteractionResult.FAIL;
    }

    private static Component message(String key, Object... values) {
        return Component.translatable("gui.tfmadminpanel.signwall." + key, values);
    }

    /** Called every client tick: places the next block, then checks the wall and places again what the server refused. */
    public static void tick(Minecraft mc) {
        if (pause > 0) pause--;
        if (confirm > 0) confirm--;
        if (!mc.options.keyUse.isDown()) released = true;
        WallRemover.tick(mc);
        if (level == null) return;
        LocalPlayer player = mc.player;
        if (player == null || mc.gameMode == null || mc.level != level) {
            WallRemover.end();
            STEPS.clear();
            level = null;
            probing = false;
            return;
        }
        if (!player.isAlive() || !player.isCreative()) {
            finish(player, message("stopped"));
            return;
        }
        if (inspector) {
            finish(player, message("inspector"));
            return;
        }
        if (wait > 0) {
            wait--;
            return;
        }
        if (probing) {
            // CoreProtect would have answered by now.
            probing = false;
            certain = true;
        }
        // What's already there costs no time.
        while (!STEPS.isEmpty() && ready(mc.level, STEPS.peek())) STEPS.poll();
        Step next = STEPS.peek();
        if (next == null) {
            // By now the server has answered, so blocks it refused are gone again.
            for (Step step : wall) if (!ready(mc.level, step)) STEPS.add(step);
            if (STEPS.isEmpty()) finish(player, message("done", signs));
            else if (++round > ROUNDS) finish(player, message("missing", STEPS.size(), wall.size()));
            broken = null;
            held = ItemStack.EMPTY;
            return;
        }
        if (blocked(mc.level, next.pos()) && !next.pos().equals(broken)) {
            // The block itself comes next tick.
            broken = next.pos();
            if (clearable(mc.level, broken) && player.isWithinBlockInteractionRange(broken, REACH)) {
                mc.gameMode.startDestroyBlock(broken, next.face() != null ? next.face() : Direction.UP);
                probe();
            }
            return;
        }
        STEPS.poll();
        broken = null;
        boolean placed = place(mc, player, next);
        // Every sign is another item, and the server only takes so many of those per second.
        wait = STEPS.isEmpty() ? ANSWER : next.face() != null ? 1 : 0;
        if (placed) {
            WallRemover.placed(mc.level, next.pos());
            probe();
        }
    }

    /** After the first click on a server, waits for a possible answer of the inspector before anything else is sent. */
    private static void probe() {
        if (certain) return;
        probing = true;
        wait = PROBE;
    }

    private static void finish(LocalPlayer player, Component message) {
        WallRemover.end();
        probing = false;
        STEPS.clear();
        wall = List.of();
        setHotbar(player, slot, kept);
        player.getInventory().setSelectedSlot(before);
        level = null;
        pause = PAUSE;
        player.sendOverlayMessage(message);
    }

    /** Puts an item in the hotbar as the creative inventory does. Someone who just left creative mode can't. */
    private static boolean setHotbar(LocalPlayer player, int slot, ItemStack stack) {
        MultiPlayerGameMode game = Minecraft.getInstance().gameMode;
        if (game == null || !player.isCreative()) return false;
        ItemStack copy = stack.copy();
        player.getInventory().setItem(slot, copy);
        // The first of the nine hotbar slots is number 36 there.
        game.handleCreativeModeItemAdd(copy, 36 + slot);
        return true;
    }

    private static boolean place(Minecraft mc, LocalPlayer player, Step step) {
        BlockHitResult hit = support(mc.level, step);
        if (hit == null || blocked(mc.level, step.pos()) || !player.isWithinBlockInteractionRange(hit.getBlockPos(), REACH)) return false;
        if (held != step.stack()) {
            if (!setHotbar(player, slot, step.stack())) return false;
            held = step.stack();
        }
        player.getInventory().setSelectedSlot(slot);

        // Sneaking, so a chest or door it's placed against isn't opened instead.
        Input keys = player.input.keyPresses;
        Input sneak = new Input(keys.forward(), keys.backward(), keys.left(), keys.right(), keys.jump(), true, keys.sprint());
        if (!keys.shift()) player.connection.send(new ServerboundPlayerInputPacket(sneak));
        player.input.keyPresses = sneak;
        try {
            return mc.gameMode.useItemOn(player, InteractionHand.MAIN_HAND, hit).consumesAction();
        } finally {
            player.input.keyPresses = keys;
            if (!keys.shift()) player.connection.send(new ServerboundPlayerInputPacket(keys));
        }
    }

    /** The click that puts the block there: on the wall for a sign, on any neighbor for the wall. */
    private static @Nullable BlockHitResult support(Level level, Step step) {
        if (step.face() != null) return on(step.pos().relative(step.face().getOpposite()), step.face());
        BlockHitResult weak = null;
        for (Direction side : new Direction[]{Direction.DOWN, Direction.NORTH, Direction.SOUTH, Direction.WEST, Direction.EAST, Direction.UP}) {
            BlockPos next = step.pos().relative(side);
            BlockState state = level.getBlockState(next);
            if (state.canBeReplaced()) continue;
            if (state.isSolid()) return on(next, side.getOpposite());
            if (weak == null) weak = on(next, side.getOpposite());
        }
        return weak;
    }

    private static BlockHitResult on(BlockPos pos, Direction face) {
        Vec3 at = Vec3.atCenterOf(pos).add(Vec3.atLowerCornerOf(face.getUnitVec3i()).scale(0.5));
        return new BlockHitResult(at, face, pos, false);
    }
}
