package tfmadminpanel.toolkit;

import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import com.google.gson.reflect.TypeToken;
import net.minecraft.client.Minecraft;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.network.chat.Component;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.SignBlock;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.BlockHitResult;
import org.jspecify.annotations.Nullable;
import tfmadminpanel.TfmAdminPanel;
import tfmadminpanel.compat.LoaderPlatform;

import java.io.IOException;
import java.io.Reader;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Deque;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;

/**
 * Takes down walls that {@link SignWall} built. It remembers every block it placed, in config/tfmadminpanel/walls.json, and
 * breaks only those, and only while they're still the same block. What was there before is left alone.
 */
final class WallRemover {
    private static final Gson GSON = new GsonBuilder().setPrettyPrinting().disableHtmlEscaping().create();
    /** How many walls are remembered. */
    private static final int WALLS = 100;
    /** Ticks to wait for the server's answer, how often to try again what it refused, and ticks to wait for you to come closer. */
    private static final int ANSWER = 12, ROUNDS = 4, PATIENCE = 300;

    /** One wall: the blocks placed for it, "x y z" and the block's id, in the order they were placed. */
    static final class Built {
        String server = "", world = "";
        Map<String, String> blocks = new LinkedHashMap<>();
    }

    private static @Nullable List<Built> walls;
    /** The wall that is being built, and the one that is being removed. */
    private static @Nullable Built building, removing;
    /** Every position of the wall that is being built, with those that were there already. */
    private static Set<String> planned = Set.of();
    /** Whether the button is still down since the last removal, which is no new click. */
    private static boolean held;
    private static @Nullable Level level;
    private static final Deque<BlockPos> LEFT = new ArrayDeque<>();
    private static int wait, round, idle;
    private static boolean probing;

    private WallRemover() {
    }

    // ---------------------------------------------------------------- remembering

    static void begin(Level world, List<SignWall.Step> steps) {
        planned = new HashSet<>();
        for (SignWall.Step step : steps) planned.add(key(step.pos()));
        building = new Built();
        building.server = server();
        building.world = world.dimension().identifier().toString();
    }

    /** Called right after the builder placed something here. */
    static void placed(Level world, BlockPos pos) {
        BlockState state = world.getBlockState(pos);
        if (building != null && !state.isAir()) building.blocks.put(key(pos), id(state));
    }

    /** The builder is done or was stopped; either way what it placed can be removed. */
    static void end() {
        Built built = building;
        building = null;
        if (built == null || built.blocks.isEmpty()) return;
        List<Built> all = walls();
        // A wall that was finished later, or got other signs, is still one wall.
        Map<String, String> blocks = new LinkedHashMap<>();
        all.removeIf(old -> {
            if (!old.server.equals(built.server) || !old.world.equals(built.world)
                    || old.blocks.keySet().stream().noneMatch(planned::contains)) return false;
            blocks.putAll(old.blocks);
            return true;
        });
        blocks.putAll(built.blocks);
        built.blocks = blocks;
        all.add(built);
        while (all.size() > WALLS) all.removeFirst();
        save();
    }

    private static String server() {
        Minecraft mc = Minecraft.getInstance();
        if (mc.getCurrentServer() != null) return mc.getCurrentServer().ip.toLowerCase(Locale.ROOT);
        return mc.getSingleplayerServer() == null ? "" : "singleplayer: " + mc.getSingleplayerServer().getWorldData().getLevelName();
    }

    static String key(BlockPos pos) {
        return pos.getX() + " " + pos.getY() + " " + pos.getZ();
    }

    /** The position written by {@link #key}, or null if it's something else. */
    static @Nullable BlockPos pos(String key) {
        String[] parts = key.split(" ");
        if (parts.length != 3) return null;
        try {
            return new BlockPos(Integer.parseInt(parts[0]), Integer.parseInt(parts[1]), Integer.parseInt(parts[2]));
        } catch (NumberFormatException e) {
            return null;
        }
    }

    private static String id(BlockState state) {
        return BuiltInRegistries.BLOCK.getKey(state.getBlock()).toString();
    }

    private static List<Built> walls() {
        if (walls != null) return walls;
        List<Built> loaded = new ArrayList<>();
        Path path = file();
        if (Files.isRegularFile(path)) {
            try (Reader reader = Files.newBufferedReader(path, StandardCharsets.UTF_8)) {
                List<Built> saved = GSON.fromJson(reader, new TypeToken<ArrayList<Built>>() {
                }.getType());
                if (saved != null) {
                    for (Built built : saved) {
                        if (built == null || built.server == null || built.world == null || built.blocks == null) continue;
                        built.blocks.entrySet().removeIf(block -> block.getValue() == null || pos(block.getKey()) == null);
                        if (!built.blocks.isEmpty()) loaded.add(built);
                    }
                }
            } catch (IOException | RuntimeException e) {
                TfmAdminPanel.LOGGER.warn("Could not load walls.json, so walls built before can't be removed. It's kept as walls.json.broken", e);
                loaded.clear();
                try {
                    Files.copy(path, path.resolveSibling("walls.json.broken"), StandardCopyOption.REPLACE_EXISTING);
                } catch (IOException ignored) {
                    // It couldn't be read either.
                }
            }
        }
        walls = loaded;
        return loaded;
    }

    private static Path file() {
        return LoaderPlatform.configDir().resolve(TfmAdminPanel.MODID).resolve("walls.json");
    }

    private static void save() {
        Path path = file();
        Path temp = path.resolveSibling("walls.json.tmp");
        try {
            Files.createDirectories(path.getParent());
            Files.writeString(temp, GSON.toJson(walls()), StandardCharsets.UTF_8);
            Files.move(temp, path, StandardCopyOption.REPLACE_EXISTING);
        } catch (IOException e) {
            TfmAdminPanel.LOGGER.warn("Could not save walls.json", e);
        }
    }

    // ---------------------------------------------------------------- removing

    static boolean busy() {
        return removing != null;
    }

    /** The right click with the remover on a block. */
    static InteractionResult click(LocalPlayer player, Level world, BlockHitResult hit) {
        if (busy() || held) return InteractionResult.FAIL;
        if (!player.isCreative()) return refuse(player, "creative");
        if (SignWall.inspectorOn()) return refuse(player, "inspector_remove");
        String server = server(), dimension = world.dimension().identifier().toString(), at = key(hit.getBlockPos());
        String clicked = id(world.getBlockState(hit.getBlockPos()));
        // The newest first, as its signs may hang on the blocks of an older one.
        for (Built built : walls().reversed()) {
            if (!built.server.equals(server) || !built.world.equals(dimension) || !clicked.equals(built.blocks.get(at))) continue;
            removing = built;
            level = world;
            round = idle = wait = 0;
            probing = false;
            held = true;
            fill(world, built);
            return InteractionResult.SUCCESS;
        }
        return refuse(player, "notbuilt");
    }

    /** What's still standing: the signs first, as they'd drop as items without their wall, then the wall from the top. */
    private static void fill(Level world, Built built) {
        LEFT.clear();
        List<BlockPos> blocks = new ArrayList<>();
        for (String key : built.blocks.keySet()) {
            BlockPos pos = pos(key);
            if (pos == null || !stands(world, built, pos)) continue;
            if (world.getBlockState(pos).getBlock() instanceof SignBlock) LEFT.add(pos);
            else blocks.add(pos);
        }
        LEFT.addAll(blocks.reversed());
    }

    /** Whether the block placed here is still there, or too far away to tell. */
    private static boolean stands(Level world, Built built, BlockPos pos) {
        BlockState state = world.getBlockState(pos);
        return state.is(Blocks.VOID_AIR) || id(state).equals(built.blocks.get(key(pos)));
    }

    /** Called every client tick: breaks the next block, then checks what the server refused. */
    static void tick(Minecraft mc) {
        if (!mc.options.keyUse.isDown()) held = false;
        Built built = removing;
        if (built == null) return;
        LocalPlayer player = mc.player;
        if (player == null || mc.gameMode == null || mc.level == null || mc.level != level) {
            stop();
            return;
        }
        if (SignWall.inspectorOn()) {
            finish(player, message("inspector_remove"));
            return;
        }
        // Another item in the hand stops it. In creative mode a sword couldn't break anything either.
        if (!player.isAlive() || !player.isCreative() || !SafetySigns.isRemover(player.getMainHandItem())) {
            finish(player, message("remove_stopped"));
            return;
        }
        if (wait > 0) {
            wait--;
            return;
        }
        if (probing) {
            // CoreProtect would have answered by now.
            probing = false;
            SignWall.inspectorIsOff();
        }
        LEFT.removeIf(pos -> !stands(mc.level, built, pos));
        if (LEFT.isEmpty()) {
            // By now the server has answered, so blocks it didn't let go are back.
            fill(mc.level, built);
            if (LEFT.isEmpty()) {
                walls().remove(built);
                save();
                finish(player, message("removed"));
            } else if (++round > ROUNDS) {
                finish(player, message("remove_refused", LEFT.size()));
            }
            return;
        }
        BlockPos next = null;
        for (BlockPos pos : LEFT) {
            // A block of the wall waits until every sign is off it.
            if (next != null || !player.isWithinBlockInteractionRange(pos, SignWall.REACH)) continue;
            if (mc.level.getBlockState(pos).getBlock() instanceof SignBlock || !holdsSign(mc.level, built, pos)) next = pos;
        }
        if (next == null) {
            if (idle++ % 20 == 0) player.sendOverlayMessage(message("closer", LEFT.size()));
            if (idle > PATIENCE) finish(player, message("remove_stopped"));
            return;
        }
        idle = 0;
        mc.gameMode.startDestroyBlock(next, Direction.UP);
        LEFT.remove(next);
        if (LEFT.isEmpty()) wait = ANSWER;
        if (!SignWall.inspectorCertain()) {
            probing = true;
            wait = SignWall.PROBE;
        }
    }

    private static boolean holdsSign(Level world, Built built, BlockPos pos) {
        for (Direction side : Direction.Plane.HORIZONTAL) {
            BlockPos next = pos.relative(side);
            if (built.blocks.containsKey(key(next)) && world.getBlockState(next).getBlock() instanceof SignBlock) return true;
        }
        return false;
    }

    private static void stop() {
        LEFT.clear();
        removing = null;
        level = null;
        probing = false;
    }

    private static void finish(LocalPlayer player, Component message) {
        stop();
        player.sendOverlayMessage(message);
    }

    private static InteractionResult refuse(LocalPlayer player, String key) {
        player.sendOverlayMessage(message(key));
        return InteractionResult.FAIL;
    }

    private static Component message(String key, Object... values) {
        return Component.translatable("gui.tfmadminpanel.signwall." + key, values);
    }
}
