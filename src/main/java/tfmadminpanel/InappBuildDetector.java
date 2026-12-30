package tfmadminpanel;

import net.minecraft.ChatFormatting;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.network.chat.ClickEvent;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.HoverEvent;
import net.minecraft.network.chat.MutableComponent;
import net.minecraft.network.chat.Style;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.LeavesBlock;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.chunk.LevelChunk;
import net.minecraft.world.level.chunk.status.ChunkStatus;
import tfmadminpanel.compat.LoaderPlatform;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;

/**
 * Client-side 3D inappropriate build detector for TotalFreedom admins (Conduct Policy Cat III / II).
 * Incrementally scans loaded chunks near the player (zero-lag budget) for:
 *  1) Swastika patterns (5x5 and 9x9 scaled) across all 3 orthogonal planes (Ground XZ, Wall XY, Wall YZ)
 *     in both clockwise and counter-clockwise chirality.
 *  2) Phallic / NSFW builds (upright 3D/2D vertical builds with symmetric base lobes + freestanding shaft,
 *     and flat horizontal builds), with anti-false-positive filtering for trees, pillars, and walls.
 */
public final class InappBuildDetector {
    public enum Kind {
        SWASTIKA("SWASTIKA", ChatFormatting.DARK_RED),
        PHALLIC("NSFW BUILD", ChatFormatting.RED);

        public final String tag;
        public final ChatFormatting color;

        Kind(String tag, ChatFormatting color) {
            this.tag = tag;
            this.color = color;
        }
    }

    public record Detection(
            String key,
            Kind kind,
            int x,
            int y,
            int z,
            String plane,
            String material,
            String nearestPlayer,
            int confidence
    ) {}

    // 5x5 clockwise swastika mask in (u, v) in [-2..+2], indexed as [v + 2][u + 2]
    // 1 = solid arm/center (17 cells), 0 = must be empty/contrasting pocket (8 cells)
    private static final int[][] SWASTIKA_CW = {
            {1, 1, 1, 0, 1}, // v = -2
            {0, 0, 1, 0, 1}, // v = -1
            {1, 1, 1, 1, 1}, // v =  0
            {1, 0, 1, 0, 0}, // v = +1
            {1, 0, 1, 1, 1}  // v = +2
    };

    private static final int SCAN_CHUNK_RADIUS = 3; // 7x7 chunks (~48-56 blocks around player)
    private static final int TICKS_PER_CHUNK = 4;   // 1 chunk every 4 ticks -> ~5 chunks/sec, negligible CPU

    private static final Set<String> ALERTED_KEYS = new HashSet<>();
    private static final Set<String> DISMISSED_KEYS = new HashSet<>();
    private static final List<Detection> RECENT = new ArrayList<>();

    private static int tickCounter = 0;
    private static int chunkCursor = 0;

    private InappBuildDetector() {}

    public static void register() {
        LoaderPlatform.onClientTick(InappBuildDetector::onClientTick);
        LoaderPlatform.registerBuildDetectCommand(
                () -> {
                    AdminPresets.Data d = AdminPresets.get();
                    d.buildDetectorEnabled = !d.buildDetectorEnabled;
                    AdminPresets.save();
                    return Component.literal("[BuildDetect] 3D Inapp Build Detector "
                                    + (d.buildDetectorEnabled ? "ENABLED" : "DISABLED") + ".")
                            .withStyle(d.buildDetectorEnabled ? ChatFormatting.GREEN : ChatFormatting.GRAY);
                },
                () -> {
                    Minecraft mc = Minecraft.getInstance();
                    int found = scanAroundPlayerNow(mc);
                    return Component.literal("[BuildDetect] Manual scan complete — found " + found + " new match(es).")
                            .withStyle(found > 0 ? ChatFormatting.RED : ChatFormatting.AQUA);
                },
                () -> {
                    ALERTED_KEYS.clear();
                    DISMISSED_KEYS.clear();
                    RECENT.clear();
                    return Component.literal("[BuildDetect] Cleared alerted & dismissed build cache.")
                            .withStyle(ChatFormatting.YELLOW);
                },
                key -> {
                    DISMISSED_KEYS.add(key);
                    ALERTED_KEYS.add(key);
                    return Component.literal("[BuildDetect] Dismissed build region " + key + ".")
                            .withStyle(ChatFormatting.GRAY);
                }
        );
    }

    public static List<Detection> recent() {
        return List.copyOf(RECENT);
    }

    private static void onClientTick(Minecraft mc) {
        if (!AdminPresets.get().buildDetectorEnabled) return;
        if (mc.level == null || mc.player == null) {
            ALERTED_KEYS.clear();
            return;
        }
        tickCounter++;
        if (tickCounter % TICKS_PER_CHUNK != 0) return;

        int side = SCAN_CHUNK_RADIUS * 2 + 1;
        int total = side * side;
        int idx = Math.floorMod(chunkCursor++, total);
        int dcx = (idx % side) - SCAN_CHUNK_RADIUS;
        int dcz = (idx / side) - SCAN_CHUNK_RADIUS;
        int pcx = mc.player.blockPosition().getX() >> 4;
        int pcz = mc.player.blockPosition().getZ() >> 4;

        scanChunk(mc, mc.level, pcx + dcx, pcz + dcz);
    }

    public static int scanAroundPlayerNow(Minecraft mc) {
        if (mc.level == null || mc.player == null) return 0;
        int pcx = mc.player.blockPosition().getX() >> 4;
        int pcz = mc.player.blockPosition().getZ() >> 4;
        int found = 0;
        for (int dcx = -SCAN_CHUNK_RADIUS; dcx <= SCAN_CHUNK_RADIUS; dcx++) {
            for (int dcz = -SCAN_CHUNK_RADIUS; dcz <= SCAN_CHUNK_RADIUS; dcz++) {
                found += scanChunk(mc, mc.level, pcx + dcx, pcz + dcz);
            }
        }
        return found;
    }

    private static int scanChunk(Minecraft mc, ClientLevel level, int cx, int cz) {
        LevelChunk chunk = level.getChunkSource().getChunk(cx, cz, ChunkStatus.FULL, false);
        if (chunk == null || mc.player == null) return 0;

        int py = mc.player.blockPosition().getY();
        int minY = Math.max(level.getMinY() + 1, py - 24);
        int maxY = Math.min(level.getMaxY() - 2, py + 48);
        int baseX = cx << 4;
        int baseZ = cz << 4;

        BlockPos.MutableBlockPos pos = new BlockPos.MutableBlockPos();
        int found = 0;

        for (int y = minY; y <= maxY; y++) {
            for (int lx = 0; lx < 16; lx++) {
                int x = baseX + lx;
                for (int lz = 0; lz < 16; lz++) {
                    int z = baseZ + lz;
                    pos.set(x, y, z);
                    BlockState state = chunk.getBlockState(pos);
                    boolean swCandidate = isSwastikaBlock(state);
                    if (!swCandidate) continue;

                    Block block = state.getBlock();

                    // 1) Swastika check (centered at x, y, z) across XY, YZ, XZ planes, scale 1 (5x5) and 2 (9x9)
                    // Supports full blocks AND non-full blocks (fences, walls, iron bars, slabs, carpets, rails, etc.)
                    Detection sw = checkSwastikaAt(mc, level, x, y, z, block);
                    if (sw != null && recordAndAlert(mc, sw)) {
                        found++;
                    }

                    // 2) Phallic build check (base-center at x, y, z) — full cubes only to avoid fence-post false positives
                    if (isCandidateBlock(state, level, pos)) {
                        Detection ph = checkPhallicAt(mc, level, x, y, z, block);
                        if (ph != null && recordAndAlert(mc, ph)) {
                            found++;
                        }
                    }
                }
            }
        }
        return found;
    }

    // ---------------------------------------------------------------- Swastika Matcher

    private static Detection checkSwastikaAt(Minecraft mc, ClientLevel level, int cx, int cy, int cz, Block centerBlock) {
        // Quick pre-filter: center must have all 4 orthogonal neighbors in at least one plane
        BlockPos.MutableBlockPos tmp = new BlockPos.MutableBlockPos();

        // Plane 0: Ground XZ (u = X, v = Z)
        if (isSame(level, tmp, cx + 1, cy, cz, centerBlock) && isSame(level, tmp, cx - 1, cy, cz, centerBlock)
                && isSame(level, tmp, cx, cy, cz + 1, centerBlock) && isSame(level, tmp, cx, cy, cz - 1, centerBlock)) {
            if (matchesSwastikaPlane(level, tmp, cx, cy, cz, centerBlock, 1, 0, 0, 0, 0, 1, 1)) {
                return makeDetection(mc, level, Kind.SWASTIKA, cx, cy, cz, "Ground XZ (5x5)", centerBlock, 5);
            }
        }
        // Plane 1: Wall XY (u = X, v = Y)
        if (isSame(level, tmp, cx + 1, cy, cz, centerBlock) && isSame(level, tmp, cx - 1, cy, cz, centerBlock)
                && isSame(level, tmp, cx, cy + 1, cz, centerBlock) && isSame(level, tmp, cx, cy - 1, cz, centerBlock)) {
            if (matchesSwastikaPlane(level, tmp, cx, cy, cz, centerBlock, 1, 0, 0, 0, 1, 0, 1)) {
                return makeDetection(mc, level, Kind.SWASTIKA, cx, cy, cz, "Wall XY (5x5)", centerBlock, 5);
            }
        }
        // Plane 2: Wall YZ (u = Z, v = Y)
        if (isSame(level, tmp, cx, cy, cz + 1, centerBlock) && isSame(level, tmp, cx, cy, cz - 1, centerBlock)
                && isSame(level, tmp, cx, cy + 1, cz, centerBlock) && isSame(level, tmp, cx, cy - 1, cz, centerBlock)) {
            if (matchesSwastikaPlane(level, tmp, cx, cy, cz, centerBlock, 0, 0, 1, 0, 1, 0, 1)) {
                return makeDetection(mc, level, Kind.SWASTIKA, cx, cy, cz, "Wall YZ (5x5)", centerBlock, 5);
            }
        }

        // Scaled 9x9 (step = 2) check only if 2-away orthogonal arms also match
        if (isSame(level, tmp, cx + 2, cy, cz, centerBlock) && isSame(level, tmp, cx - 2, cy, cz, centerBlock)
                && isSame(level, tmp, cx, cy, cz + 2, centerBlock) && isSame(level, tmp, cx, cy, cz - 2, centerBlock)) {
            if (matchesSwastikaPlane(level, tmp, cx, cy, cz, centerBlock, 1, 0, 0, 0, 0, 1, 2)) {
                return makeDetection(mc, level, Kind.SWASTIKA, cx, cy, cz, "Ground XZ (9x9)", centerBlock, 5);
            }
        }
        if (isSame(level, tmp, cx + 2, cy, cz, centerBlock) && isSame(level, tmp, cx - 2, cy, cz, centerBlock)
                && isSame(level, tmp, cx, cy + 2, cz, centerBlock) && isSame(level, tmp, cx, cy - 2, cz, centerBlock)) {
            if (matchesSwastikaPlane(level, tmp, cx, cy, cz, centerBlock, 1, 0, 0, 0, 1, 0, 2)) {
                return makeDetection(mc, level, Kind.SWASTIKA, cx, cy, cz, "Wall XY (9x9)", centerBlock, 5);
            }
        }
        if (isSame(level, tmp, cx, cy, cz + 2, centerBlock) && isSame(level, tmp, cx, cy, cz - 2, centerBlock)
                && isSame(level, tmp, cx, cy + 2, cz, centerBlock) && isSame(level, tmp, cx, cy - 2, cz, centerBlock)) {
            if (matchesSwastikaPlane(level, tmp, cx, cy, cz, centerBlock, 0, 0, 1, 0, 1, 0, 2)) {
                return makeDetection(mc, level, Kind.SWASTIKA, cx, cy, cz, "Wall YZ (9x9)", centerBlock, 5);
            }
        }
        return null;
    }

    private static boolean matchesSwastikaPlane(
            ClientLevel level, BlockPos.MutableBlockPos tmp,
            int cx, int cy, int cz, Block centerBlock,
            int ux, int uy, int uz,
            int vx, int vy, int vz,
            int step
    ) {
        // Check both clockwise (mirror = +1) and counter-clockwise (mirror = -1)
        for (int mirror : new int[]{1, -1}) {
            boolean ok = true;
            for (int v = -2; v <= 2 && ok; v++) {
                for (int u = -2; u <= 2; u++) {
                    int expected = SWASTIKA_CW[v + 2][u * mirror + 2];
                    int wx = cx + (u * ux + v * vx) * step;
                    int wy = cy + (u * uy + v * vy) * step;
                    int wz = cz + (u * uz + v * vz) * step;
                    boolean same = isSame(level, tmp, wx, wy, wz, centerBlock);
                    if (expected == 1 && !same) {
                        ok = false;
                        break;
                    }
                    if (expected == 0 && same) {
                        ok = false;
                        break;
                    }
                }
            }
            if (ok) return true;
        }
        return false;
    }

    // ---------------------------------------------------------------- Phallic Build Matcher

    private static Detection checkPhallicAt(Minecraft mc, ClientLevel level, int cx, int cy, int cz, Block baseBlock) {
        BlockPos.MutableBlockPos tmp = new BlockPos.MutableBlockPos();

        // Quick pre-filter: must have at least 1 solid block directly above (start of vertical shaft)
        // OR flat-ground shaft check
        if (isSolidCube(level, tmp, cx, cy + 1, cz)) {
            Detection vertX = checkVerticalPhallic(mc, level, tmp, cx, cy, cz, baseBlock, 1, 0);
            if (vertX != null) return vertX;
            Detection vertZ = checkVerticalPhallic(mc, level, tmp, cx, cy, cz, baseBlock, 0, 1);
            if (vertZ != null) return vertZ;
        }

        // Horizontal ground check (XZ plane, shaft along +X, -X, +Z, -Z)
        Detection horiz = checkHorizontalPhallic(mc, level, tmp, cx, cy, cz, baseBlock);
        if (horiz != null) return horiz;

        return null;
    }

    /**
     * Checks an upright vertical phallic build (both classic 3-wide 1x1 shafts AND thick 2-4 wide 3D builds,
     * including mixed materials like sandstone + terracotta + wool) centered at (cx, cy, cz)
     * with symmetric lobes along (lx, lz) and perpendicular axis (px, pz) = (lz, lx).
     */
    private static Detection checkVerticalPhallic(
            Minecraft mc, ClientLevel level, BlockPos.MutableBlockPos tmp,
            int cx, int cy, int cz, Block baseBlock,
            int lx, int lz
    ) {
        int px = lz;
        int pz = lx;

        // 1) Measure symmetric base span along lobe axis (lx, lz) at y = cy (up to radius 5 -> max baseW = 11)
        int leftBase = 0;
        while (leftBase < 5 && isCandidateAt(level, tmp, cx - (leftBase + 1) * lx, cy, cz - (leftBase + 1) * lz)) {
            leftBase++;
        }
        int rightBase = 0;
        while (rightBase < 5 && isCandidateAt(level, tmp, cx + (rightBase + 1) * lx, cy, cz + (rightBase + 1) * lz)) {
            rightBase++;
        }
        int baseW = leftBase + 1 + rightBase;
        if (baseW < 3 || leftBase < 1 || rightBase < 1 || Math.abs(leftBase - rightBase) > 1) return null;

        // Outer boundaries beyond the lobes must be air so this isn't a solid wall/floor
        if (!isAir(level, tmp, cx - (leftBase + 1) * lx, cy, cz - (leftBase + 1) * lz)) return null;
        if (!isAir(level, tmp, cx + (rightBase + 1) * lx, cy, cz + (rightBase + 1) * lz)) return null;

        // Determine lobe height (1..3 blocks where width stays >= baseW - 1 before narrowing into the shaft)
        int lobeH = 1;
        while (lobeH < 3) {
            int ly = cy + lobeH;
            boolean hasLeft = isCandidateAt(level, tmp, cx - leftBase * lx, ly, cz - leftBase * lz);
            boolean hasRight = isCandidateAt(level, tmp, cx + rightBase * lx, ly, cz + rightBase * lz);
            if (hasLeft && hasRight) {
                lobeH++;
            } else {
                break;
            }
        }

        int shaftStartY = cy + lobeH;
        if (!isCandidateAt(level, tmp, cx, shaftStartY, cz)) return null;

        // 2) Measure shaft width along lobe axis at shaftStartY: must be strictly narrower than baseW by >= 2
        int leftShaft = 0;
        while (leftShaft < leftBase && isCandidateAt(level, tmp, cx - (leftShaft + 1) * lx, shaftStartY, cz - (leftShaft + 1) * lz)) {
            leftShaft++;
        }
        int rightShaft = 0;
        while (rightShaft < rightBase && isCandidateAt(level, tmp, cx + (rightShaft + 1) * lx, shaftStartY, cz + (rightShaft + 1) * lz)) {
            rightShaft++;
        }
        int shaftW = leftShaft + 1 + rightShaft;
        if (shaftW > 4 || baseW - shaftW < 2 || Math.abs(leftShaft - rightShaft) > 1) return null;

        // Measure perpendicular thickness of the shaft (reject long walls!)
        int backPerp = 0;
        while (backPerp < 4 && isCandidateAt(level, tmp, cx - (backPerp + 1) * px, shaftStartY, cz - (backPerp + 1) * pz)) {
            backPerp++;
        }
        int fwdPerp = 0;
        while (fwdPerp < 4 && isCandidateAt(level, tmp, cx + (fwdPerp + 1) * px, shaftStartY, cz + (fwdPerp + 1) * pz)) {
            fwdPerp++;
        }
        int perpW = backPerp + 1 + fwdPerp;
        if (perpW > Math.max(3, shaftW + 2)) return null;

        // 3) Walk up the freestanding shaft from shaftStartY
        int shaftHeight = 0;
        Block shaftMainBlock = level.getBlockState(tmp.set(cx, shaftStartY, cz)).getBlock();
        Block tipBlock = shaftMainBlock;
        boolean anySuggestive = isSuggestiveMaterial(baseBlock) || isSuggestiveMaterial(shaftMainBlock);

        for (int dy = 0; dy < 18; dy++) {
            int sy = shaftStartY + dy;
            BlockState st = level.getBlockState(tmp.set(cx, sy, cz));
            if (!isCandidateBlock(st, level, tmp)) break;

            // Both sides immediately outside the shaft along lobe axis AND perpendicular axis MUST be air
            if (!isAir(level, tmp, cx - (leftShaft + 1) * lx, sy, cz - (leftShaft + 1) * lz)) return null;
            if (!isAir(level, tmp, cx + (rightShaft + 1) * lx, sy, cz + (rightShaft + 1) * lz)) return null;
            if (!isAir(level, tmp, cx - (backPerp + 1) * px, sy, cz - (backPerp + 1) * pz)) return null;
            if (!isAir(level, tmp, cx + (fwdPerp + 1) * px, sy, cz + (fwdPerp + 1) * pz)) return null;

            Block b = st.getBlock();
            if (isSuggestiveMaterial(b)) anySuggestive = true;
            tipBlock = b;
            shaftHeight++;
        }

        // Must be at least 3 blocks tall above the lobes and freestanding at the top
        if (shaftHeight < 3) return null;
        int topY = shaftStartY + shaftHeight;
        if (!isAir(level, tmp, cx, topY, cz)) return null;

        // Anti-tree check: reject if leaves are near the top (tree trunk)
        if (hasLeavesNearby(level, tmp, cx, topY - 1, cz)) return null;

        // Confidence score to eliminate false positives on plain architectural posts
        int score = 1;
        if (shaftHeight >= 4) score++;
        if (lobeH >= 2 || baseW >= 5) score += 2;
        if (tipBlock != shaftMainBlock) score += 2;
        if (anySuggestive) score += 2;
        if (isAir(level, tmp, cx - (backPerp + 1) * px, cy, cz - (backPerp + 1) * pz)
                && isAir(level, tmp, cx + (fwdPerp + 1) * px, cy, cz + (fwdPerp + 1) * pz)) {
            score++;
        }

        if (score < 4) return null;
        String orient = (lx != 0 ? "Vertical X" : "Vertical Z")
                + " (" + baseW + "w->s" + shaftW + ", h=" + (shaftHeight + lobeH) + ")";
        return makeDetection(mc, level, Kind.PHALLIC, cx, cy, cz, orient, shaftMainBlock, Math.min(5, score));
    }

    /**
     * Checks a flat horizontal phallic build on the XZ plane with lobes flanking (cx, cy, cz)
     * and shaft extending along one of the 4 cardinal directions.
     */
    private static Detection checkHorizontalPhallic(
            Minecraft mc, ClientLevel level, BlockPos.MutableBlockPos tmp,
            int cx, int cy, int cz, Block baseBlock
    ) {
        int[][] dirs = {{1, 0}, {-1, 0}, {0, 1}, {0, -1}};
        for (int[] d : dirs) {
            int dx = d[0], dz = d[1];
            int lx = dz, lz = dx; // perpendicular lobe axis

            // Must have symmetric lobes at (-l) and (+l) and air/non-same at (-2l), (+2l), and behind base (-d)
            if (!isSame(level, tmp, cx - lx, cy, cz - lz, baseBlock)) continue;
            if (!isSame(level, tmp, cx + lx, cy, cz + lz, baseBlock)) continue;
            if (isSame(level, tmp, cx - 2 * lx, cy, cz - 2 * lz, baseBlock)) continue;
            if (isSame(level, tmp, cx + 2 * lx, cy, cz + 2 * lz, baseBlock)) continue;
            if (isSame(level, tmp, cx - dx, cy, cz - dz, baseBlock)) continue;

            // Walk along shaft direction (+d)
            int len = 0;
            Block tipBlock = baseBlock;
            boolean valid = true;
            for (int step = 1; step <= 10; step++) {
                int sx = cx + dx * step;
                int sz = cz + dz * step;
                BlockState st = level.getBlockState(tmp.set(sx, cy, sz));
                if (!isCandidateBlock(st, level, tmp)) break;

                // Flanking sides of shaft must NOT be the same material (clear contrast)
                if (isSame(level, tmp, sx - lx, cy, sz - lz, baseBlock)
                        || isSame(level, tmp, sx + lx, cy, sz + lz, baseBlock)) {
                    valid = false;
                    break;
                }
                Block b = st.getBlock();
                if (b != baseBlock) {
                    if (!isSame(level, tmp, sx + dx, cy, sz + dz, baseBlock)
                            && !isCandidateBlock(level.getBlockState(tmp.set(sx + dx, cy, sz + dz)), level, tmp)) {
                        tipBlock = b;
                        len++;
                        break;
                    }
                    valid = false;
                    break;
                }
                tipBlock = b;
                len++;
            }

            if (!valid || len < 3) continue;
            // Must be exposed to open sky above (not buried inside a floor/wall)
            if (!isAir(level, tmp, cx, cy + 1, cz) || !isAir(level, tmp, cx + dx * 2, cy + 1, cz + dz * 2)) {
                continue;
            }

            int score = 1;
            if (len >= 4) score++;
            if (tipBlock != baseBlock) score += 2;
            if (isSuggestiveMaterial(baseBlock) || isSuggestiveMaterial(tipBlock)) score += 2;
            if (score >= 4) {
                return makeDetection(mc, level, Kind.PHALLIC, cx, cy, cz, "Ground XZ (len=" + (len + 1) + ")", baseBlock, Math.min(5, score));
            }
        }
        return null;
    }

    // ---------------------------------------------------------------- Helpers

    /** Any structural/placeable block (including fences, walls, bars, slabs, carpets, rails) for swastika matching. */
    private static boolean isSwastikaBlock(BlockState state) {
        if (state.isAir()) return false;
        Block b = state.getBlock();
        return b != Blocks.GRASS_BLOCK && b != Blocks.BEDROCK && b != Blocks.WATER && b != Blocks.LAVA
                && b != Blocks.BARRIER && b != Blocks.LIGHT && !(b instanceof LeavesBlock);
    }

    /** Full solid cubes only (used for phallic build matching so fence posts/walls don't false-positive). */
    private static boolean isCandidateBlock(BlockState state, ClientLevel level, BlockPos pos) {
        if (!isSwastikaBlock(state)) return false;
        return state.isCollisionShapeFullBlock(level, pos);
    }

    private static boolean isCandidateAt(ClientLevel level, BlockPos.MutableBlockPos tmp, int x, int y, int z) {
        return isCandidateBlock(level.getBlockState(tmp.set(x, y, z)), level, tmp);
    }

    private static boolean isSame(ClientLevel level, BlockPos.MutableBlockPos tmp, int x, int y, int z, Block target) {
        return level.getBlockState(tmp.set(x, y, z)).getBlock() == target;
    }

    private static boolean isAir(ClientLevel level, BlockPos.MutableBlockPos tmp, int x, int y, int z) {
        return level.getBlockState(tmp.set(x, y, z)).isAir();
    }

    private static boolean isSolidCube(ClientLevel level, BlockPos.MutableBlockPos tmp, int x, int y, int z) {
        BlockState st = level.getBlockState(tmp.set(x, y, z));
        return !st.isAir() && st.isCollisionShapeFullBlock(level, tmp);
    }

    private static boolean hasLeavesNearby(ClientLevel level, BlockPos.MutableBlockPos tmp, int cx, int cy, int cz) {
        for (int dx = -2; dx <= 2; dx++) {
            for (int dy = -1; dy <= 2; dy++) {
                for (int dz = -2; dz <= 2; dz++) {
                    if (level.getBlockState(tmp.set(cx + dx, cy + dy, cz + dz)).getBlock() instanceof LeavesBlock) {
                        return true;
                    }
                }
            }
        }
        return false;
    }

    private static boolean isSuggestiveMaterial(Block block) {
        String id = BuiltInRegistries.BLOCK.getKey(block).getPath().toLowerCase(Locale.ROOT);
        return id.contains("pink") || id.contains("magenta") || id.contains("white_wool")
                || id.contains("white_concrete") || id.contains("terracotta")
                || id.contains("sandstone") || id.contains("stripped_") || id.contains("birch")
                || id.contains("quartz") || id.contains("red_wool") || id.contains("red_concrete")
                || id.contains("gold_block") || id.contains("diamond_block")
                || id.contains("netherrack") || id.contains("cherry") || id.contains("tnt");
    }

    private static Detection makeDetection(Minecraft mc, ClientLevel level, Kind kind, int x, int y, int z, String plane, Block block, int confidence) {
        String key = kind.name() + ":" + (x >> 3) + "," + (y >> 3) + "," + (z >> 3);
        String mat = BuiltInRegistries.BLOCK.getKey(block).getPath();
        String nearest = findNearestPlayer(mc, level, x, y, z);
        return new Detection(key, kind, x, y, z, plane, mat, nearest, confidence);
    }

    private static String findNearestPlayer(Minecraft mc, ClientLevel level, int x, int y, int z) {
        Player best = null;
        double bestDistSq = 24.0 * 24.0;
        for (Player p : level.players()) {
            if (p == mc.player) continue;
            double d = p.distanceToSqr(x + 0.5, y + 0.5, z + 0.5);
            if (d < bestDistSq) {
                bestDistSq = d;
                best = p;
            }
        }
        return best != null ? best.getName().getString() : "";
    }

    private static boolean recordAndAlert(Minecraft mc, Detection d) {
        if (DISMISSED_KEYS.contains(d.key) || !ALERTED_KEYS.add(d.key)) {
            return false;
        }
        RECENT.add(0, d);
        if (RECENT.size() > 50) RECENT.remove(RECENT.size() - 1);
        sendAlert(mc, d);
        return true;
    }

    private static void sendAlert(Minecraft mc, Detection d) {
        if (mc.player == null) return;
        String coords = d.x + " " + d.y + " " + d.z;
        MutableComponent msg = Component.literal("[" + d.kind.tag + "] ")
                .withStyle(d.kind.color, ChatFormatting.BOLD)
                .append(Component.literal(d.material + " (" + d.plane + ") at ")
                        .withStyle(ChatFormatting.YELLOW))
                .append(Component.literal(d.x + ", " + d.y + ", " + d.z)
                        .withStyle(ChatFormatting.WHITE));

        if (!d.nearestPlayer.isEmpty()) {
            msg.append(Component.literal(" near ").withStyle(ChatFormatting.GRAY))
                    .append(Component.literal(d.nearestPlayer).withStyle(ChatFormatting.GOLD));
        }

        msg.append(Component.literal(" "))
                .append(Component.literal("[TP]").withStyle(Style.EMPTY
                        .withColor(ChatFormatting.GREEN).withBold(true)
                        .withClickEvent(new ClickEvent.RunCommand("/tppos " + coords))
                        .withHoverEvent(new HoverEvent.ShowText(Component.literal("Teleport to " + coords)))))
                .append(Component.literal(" "))
                .append(Component.literal("[CO Lookup]").withStyle(Style.EMPTY
                        .withColor(ChatFormatting.AQUA).withBold(true)
                        .withClickEvent(new ClickEvent.RunCommand("/co l r:10 t:1h"))
                        .withHoverEvent(new HoverEvent.ShowText(Component.literal("Run /co l r:10 t:1h (after TPing)")))))
                .append(Component.literal(" "))
                .append(Component.literal("[Dismiss]").withStyle(Style.EMPTY
                        .withColor(ChatFormatting.DARK_GRAY)
                        .withClickEvent(new ClickEvent.RunCommand("/builddetect dismiss " + d.key))
                        .withHoverEvent(new HoverEvent.ShowText(Component.literal("Suppress alerts for this build")))));

        mc.player.sendSystemMessage(msg);
    }
}
