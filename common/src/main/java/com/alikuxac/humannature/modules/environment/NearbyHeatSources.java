package com.alikuxac.humannature.modules.environment;

import com.alikuxac.humannature.config.ServerConfig;
import com.alikuxac.humannature.modules.physiology.PhysiologyModule;
import com.alikuxac.humannature.modules.temperature.TemperatureModule;
import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.Registries;
import net.minecraft.resources.ResourceKey;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.tags.FluidTags;
import net.minecraft.tags.BlockTags;
import net.minecraft.tags.TagKey;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.properties.BlockStateProperties;

import java.util.Map;
import java.util.WeakHashMap;

public final class NearbyHeatSources {
    public static final TagKey<Block> HEAT_SOURCES = tag("heat_sources");
    public static final TagKey<Block> LIT_HEAT_SOURCES = tag("lit_heat_sources");
    private static final int CACHE_TICKS = 20;
    private static final Map<Player, Scan> CACHE = new WeakHashMap<>();

    private NearbyHeatSources() { }

    private static TagKey<Block> tag(String path) {
        return TagKey.create(Registries.BLOCK, ResourceLocation.fromNamespaceAndPath("humannature", path));
    }

    public static boolean forTemperature(Player player) {
        return TemperatureModule.isHeatRewarmingEnabled() && near(player, true);
    }

    public static boolean forToxins(Player player) {
        return PhysiologyModule.isToxinBuildupEnabled() && near(player, false);
    }

    private static synchronized boolean near(Player player, boolean temperature) {
        if (player == null) return false;
        if (player.isOnFire() || player.isInLava()) return true;
        Level level = player.level();
        BlockPos origin = player.blockPosition();
        int heatRadius = TemperatureModule.isHeatRewarmingEnabled()
                ? (int) Math.max(1, Math.min(10, Math.round(ServerConfig.HEAT_SOURCE_RADIUS.get()))) : 0;
        boolean toxins = PhysiologyModule.isToxinBuildupEnabled();
        long time = level.getGameTime();
        Scan scan = CACHE.get(player);
        if (scan == null || !scan.dimension.equals(level.dimension()) || !scan.origin.equals(origin)
                || scan.radius != heatRadius || scan.toxinsEnabled != toxins
                || time < scan.time || time - scan.time >= CACHE_TICKS) {
            scan = scan(level, origin, heatRadius, toxins, time);
            CACHE.put(player, scan);
        }
        return temperature ? scan.temperature : scan.toxins;
    }

    private static Scan scan(Level level, BlockPos origin, int heatRadius, boolean toxins, long time) {
        boolean heatFound = false;
        boolean toxinHeatFound = false;
        int radius = Math.max(heatRadius, toxins ? 2 : 0);
        int heatY = Math.min(heatRadius, 2);
        int lowY = Math.max(heatY, toxins ? 1 : 0);
        int highY = Math.max(heatY, toxins ? 2 : 0);
        BlockPos.MutableBlockPos cursor = new BlockPos.MutableBlockPos();
        for (int x = -radius; x <= radius; x++) {
            for (int z = -radius; z <= radius; z++) {
                for (int y = -lowY; y <= highY; y++) {
                    boolean inHeat = heatRadius > 0 && Math.abs(x) <= heatRadius && Math.abs(z) <= heatRadius && Math.abs(y) <= heatY;
                    boolean inToxins = toxins && Math.abs(x) <= 2 && Math.abs(z) <= 2 && y >= -1 && y <= 2;
                    if ((!inHeat || heatFound) && (!inToxins || toxinHeatFound)) continue;
                    cursor.setWithOffset(origin, x, y, z);
                    if (!level.hasChunkAt(cursor) || !isHeatSource(level.getBlockState(cursor))) continue;
                    heatFound |= inHeat;
                    toxinHeatFound |= inToxins;
                    if ((heatRadius == 0 || heatFound) && (!toxins || toxinHeatFound)) {
                        return new Scan(origin.immutable(), level.dimension(), heatRadius, toxins, time, heatFound, toxinHeatFound);
                    }
                }
            }
        }
        return new Scan(origin.immutable(), level.dimension(), heatRadius, toxins, time, heatFound, toxinHeatFound);
    }

    public static boolean isHeatSource(BlockState state) {
        if (state.is(Blocks.LAVA) || state.getFluidState().is(FluidTags.LAVA)
                || state.is(Blocks.FIRE) || state.is(Blocks.SOUL_FIRE) || state.is(Blocks.MAGMA_BLOCK)) return true;
        if (state.hasProperty(BlockStateProperties.LIT)) {
            if (!state.getValue(BlockStateProperties.LIT)) return false;
            return state.is(BlockTags.CAMPFIRES) || state.is(Blocks.CAMPFIRE) || state.is(Blocks.SOUL_CAMPFIRE)
                    || state.is(Blocks.FURNACE) || state.is(Blocks.BLAST_FURNACE) || state.is(Blocks.SMOKER)
                    || state.is(LIT_HEAT_SOURCES) || state.is(HEAT_SOURCES);
        }
        return state.is(HEAT_SOURCES);
    }

    public static synchronized void clear(Player player) { CACHE.remove(player); }
    public static synchronized void invalidateAll() { CACHE.clear(); }

    private record Scan(BlockPos origin, ResourceKey<Level> dimension, int radius, boolean toxinsEnabled,
                        long time, boolean temperature, boolean toxins) { }
}
