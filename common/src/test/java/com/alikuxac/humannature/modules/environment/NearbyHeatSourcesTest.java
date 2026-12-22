package com.alikuxac.humannature.modules.environment;

import com.alikuxac.humannature.config.ServerConfig;
import com.alikuxac.humannature.modules.physiology.PhysiologyEventHandler;
import com.alikuxac.humannature.modules.temperature.TemperatureEventHandler;
import net.minecraft.SharedConstants;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Holder;
import net.minecraft.server.Bootstrap;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.biome.Biome;
import com.alikuxac.humannature.modules.physiology.PhysiologyModule;
import com.alikuxac.humannature.modules.temperature.TemperatureModule;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.properties.BlockStateProperties;
import net.minecraft.world.level.material.Fluids;
import org.junit.jupiter.api.*;

import java.util.concurrent.atomic.AtomicLong;
import java.util.function.Supplier;
import java.util.UUID;
import java.util.HashMap;
import java.lang.reflect.Field;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

class NearbyHeatSourcesTest {
    private final Supplier<Boolean> oldTemperature = ServerConfig.ENABLE_TEMPERATURE;
    private final Supplier<Boolean> oldWarming = ServerConfig.ENABLE_HEAT_REWARMING;
    private final Supplier<Boolean> oldPhysiology = ServerConfig.ENABLE_PHYSIOLOGY;
    private final Supplier<Boolean> oldToxins = ServerConfig.ENABLE_TOXIN_BUILDUP;
    private final Supplier<Double> oldRadius = ServerConfig.HEAT_SOURCE_RADIUS;
    private final AtomicLong time = new AtomicLong(100);
    private Player player;
    private ServerLevel level;
    private BlockState source;
    private BlockPos sourcePos;

    @BeforeAll
    static void bootstrap() {
        SharedConstants.tryDetectVersion();
        Bootstrap.bootStrap();
    }

    @BeforeEach
    void setUp() {
        ServerConfig.ENABLE_TEMPERATURE = () -> true;
        ServerConfig.ENABLE_HEAT_REWARMING = () -> true;
        ServerConfig.ENABLE_PHYSIOLOGY = () -> true;
        ServerConfig.ENABLE_TOXIN_BUILDUP = () -> true;
        ServerConfig.HEAT_SOURCE_RADIUS = () -> 3.0;
        level = mock(ServerLevel.class);
        when(level.dimension()).thenReturn(Level.OVERWORLD);
        when(level.getGameTime()).thenAnswer(call -> time.get());
        when(level.hasChunkAt(any())).thenReturn(true);
        player = mock(Player.class);
        when(player.getUUID()).thenReturn(UUID.randomUUID());
        when(player.level()).thenReturn(level);
        when(player.blockPosition()).thenReturn(new BlockPos(0, 64, 0));
        source = Blocks.FURNACE.defaultBlockState().setValue(BlockStateProperties.LIT, true);
        sourcePos = new BlockPos(1, 64, 0);
        when(level.getBlockState(any())).thenAnswer(call -> sourcePos.equals(call.getArgument(0))
                ? source : Blocks.AIR.defaultBlockState());
        NearbyHeatSources.invalidateAll();
    }

    @AfterEach
    void restore() {
        NearbyHeatSources.invalidateAll();
        PhysiologyModule.clearData(player.getUUID());
        TemperatureModule.removeTemperatureData(player.getUUID());
        ServerConfig.ENABLE_TEMPERATURE = oldTemperature;
        ServerConfig.ENABLE_HEAT_REWARMING = oldWarming;
        ServerConfig.ENABLE_PHYSIOLOGY = oldPhysiology;
        ServerConfig.ENABLE_TOXIN_BUILDUP = oldToxins;
        ServerConfig.HEAT_SOURCE_RADIUS = oldRadius;
    }

    @Test
    void classifierKeepsVanillaHeatAndRejectsColdLight() {
        for (var block : new net.minecraft.world.level.block.Block[]{Blocks.CAMPFIRE, Blocks.SOUL_CAMPFIRE,
                Blocks.FURNACE, Blocks.BLAST_FURNACE, Blocks.SMOKER}) {
            assertTrue(NearbyHeatSources.isHeatSource(block.defaultBlockState().setValue(BlockStateProperties.LIT, true)));
            assertFalse(NearbyHeatSources.isHeatSource(block.defaultBlockState().setValue(BlockStateProperties.LIT, false)));
        }
        for (var block : new net.minecraft.world.level.block.Block[]{Blocks.FIRE, Blocks.SOUL_FIRE, Blocks.LAVA, Blocks.MAGMA_BLOCK}) {
            assertTrue(NearbyHeatSources.isHeatSource(block.defaultBlockState()));
        }
        for (var state : new BlockState[]{Blocks.GLOWSTONE.defaultBlockState(), Blocks.SEA_LANTERN.defaultBlockState(),
                Blocks.REDSTONE_LAMP.defaultBlockState().setValue(BlockStateProperties.LIT, true), Blocks.AIR.defaultBlockState()}) {
            assertFalse(NearbyHeatSources.isHeatSource(state));
        }
    }

    @Test
    void taggedStoveRequiresLitStateForBothConsumers() {
        BlockState stove = mock(BlockState.class);
        when(stove.getFluidState()).thenReturn(Fluids.EMPTY.defaultFluidState());
        when(stove.hasProperty(BlockStateProperties.LIT)).thenReturn(true);
        when(stove.is(NearbyHeatSources.LIT_HEAT_SOURCES)).thenReturn(true);
        when(stove.getValue(BlockStateProperties.LIT)).thenReturn(true);
        source = stove;
        assertTrue(TemperatureEventHandler.scanForNearbyHeatSources(player));
        assertTrue(PhysiologyEventHandler.isNearHeatSource(player));
        when(stove.getValue(BlockStateProperties.LIT)).thenReturn(false);
        time.addAndGet(20);
        assertFalse(TemperatureEventHandler.scanForNearbyHeatSources(player));
        assertFalse(PhysiologyEventHandler.isNearHeatSource(player));
    }

    @Test
    void oneScanServesBothConsumersAndExpiresWithinTwentyTicks() {
        assertTrue(NearbyHeatSources.forTemperature(player));
        clearInvocations(level);
        assertTrue(NearbyHeatSources.forToxins(player));
        verify(level, never()).getBlockState(any());
        source = Blocks.FURNACE.defaultBlockState();
        time.addAndGet(19);
        assertTrue(NearbyHeatSources.forTemperature(player));
        verify(level, never()).getBlockState(any());
        time.incrementAndGet();
        assertFalse(NearbyHeatSources.forTemperature(player));
        assertFalse(NearbyHeatSources.forToxins(player));
        verify(level, atMost(245)).getBlockState(any());
    }

    @Test
    void consumersKeepTheirOwnRangesAndConfig() {
        sourcePos = new BlockPos(3, 64, 0);
        assertTrue(NearbyHeatSources.forTemperature(player));
        assertFalse(NearbyHeatSources.forToxins(player));
        sourcePos = new BlockPos(2, 63, 0);
        NearbyHeatSources.invalidateAll();
        ServerConfig.ENABLE_TEMPERATURE = () -> false;
        assertFalse(NearbyHeatSources.forTemperature(player));
        assertTrue(NearbyHeatSources.forToxins(player));
        ServerConfig.ENABLE_PHYSIOLOGY = () -> false;
        clearInvocations(level);
        assertFalse(NearbyHeatSources.forToxins(player));
        assertFalse(NearbyHeatSources.forTemperature(player));
        verifyNoInteractions(level);
    }

    @Test
    void movementDimensionReloadAndExplicitClearInvalidateImmediately() {
        assertTrue(NearbyHeatSources.forTemperature(player));
        when(player.blockPosition()).thenReturn(new BlockPos(20, 64, 0));
        assertFalse(NearbyHeatSources.forTemperature(player));
        when(player.blockPosition()).thenReturn(new BlockPos(0, 64, 0));
        assertTrue(NearbyHeatSources.forTemperature(player));
        source = Blocks.AIR.defaultBlockState();
        when(level.dimension()).thenReturn(Level.NETHER);
        assertFalse(NearbyHeatSources.forTemperature(player));
        source = Blocks.MAGMA_BLOCK.defaultBlockState();
        NearbyHeatSources.invalidateAll();
        assertTrue(NearbyHeatSources.forToxins(player));
        source = Blocks.AIR.defaultBlockState();
        NearbyHeatSources.clear(player);
        assertFalse(NearbyHeatSources.forToxins(player));
    }

    @Test
    void unloadedChunksAreNeverReadAndMaximumScanIsBounded() {
        ServerConfig.HEAT_SOURCE_RADIUS = () -> 10.0;
        source = Blocks.AIR.defaultBlockState();
        when(level.hasChunkAt(any())).thenReturn(false);
        assertFalse(NearbyHeatSources.forTemperature(player));
        verify(level, never()).getBlockState(any());
        verify(level, atMost(2205)).hasChunkAt(any());
    }

    @Test
    void fireAndLavaBypassScanWithoutLeavingStickyHeat() {
        source = Blocks.AIR.defaultBlockState();
        when(player.isOnFire()).thenReturn(true);
        assertTrue(NearbyHeatSources.forTemperature(player));
        assertTrue(NearbyHeatSources.forToxins(player));
        verify(level, never()).getBlockState(any());
        when(player.isOnFire()).thenReturn(false);
        when(player.isInLava()).thenReturn(true);
        assertTrue(NearbyHeatSources.forToxins(player));
        when(player.isInLava()).thenReturn(false);
        assertFalse(NearbyHeatSources.forTemperature(player));
    }

    @ParameterizedTest
    @ValueSource(booleans = {true, false})
    void heatDriesAndThawsWhileColdStoveKeepsRainAndWaterAccumulation(boolean water) {
        Biome biome = mock(Biome.class);
        when(biome.coldEnoughToSnow(any())).thenReturn(true);
        when(level.getBiome(any())).thenReturn(Holder.direct(biome));
        when(player.getItemBySlot(any(EquipmentSlot.class))).thenReturn(ItemStack.EMPTY);
        when(player.getTicksRequiredToFreeze()).thenReturn(140);
        when(player.getTicksFrozen()).thenReturn(100);
        when(player.isInWater()).thenReturn(water);
        when(level.isRainingAt(any())).thenReturn(!water);
        var data = TemperatureModule.getOrCreateTemperatureData(player.getUUID());
        data.setWetnessBuffer(0.5f);
        TemperatureEventHandler.onPlayerTick(player);
        assertTrue(data.isNearHeatSource());
        assertTrue(data.getWetnessBuffer() < 0.5f);
        verify(player).setTicksFrozen(90);
        source = Blocks.FURNACE.defaultBlockState();
        time.addAndGet(20);
        data.setWetnessBuffer(0.5f);
        TemperatureEventHandler.onPlayerTick(player);
        assertFalse(data.isNearHeatSource());
        assertTrue(data.getWetnessBuffer() > 0.5f);
        verify(player, atLeastOnce()).setTicksFrozen(intThat(value -> value > 100));
    }

    @ParameterizedTest
    @ValueSource(strings = {"heat", "rest", "sleep", "cold"})
    void toxinDecayKeepsRestingAndSleepingRulesWithoutDoubleHeatBonus(String condition) throws Exception {
        var previous = new HashMap<Field, Object>();
        try {
            for (Field field : ServerConfig.class.getFields()) {
                if (field.getName().startsWith("ENABLE_") && field.getType() == Supplier.class) {
                    previous.put(field, field.get(null));
                    field.set(null, (Supplier<Boolean>) () -> false);
                }
            }
            ServerConfig.ENABLE_PHYSIOLOGY = () -> true;
            ServerConfig.ENABLE_TOXIN_BUILDUP = () -> true;
            if (condition.equals("cold") || condition.equals("rest") || condition.equals("sleep")) {
                source = Blocks.FURNACE.defaultBlockState();
            }
            when(player.isCrouching()).thenReturn(condition.equals("rest"));
            var data = PhysiologyModule.getOrCreatePhysiologyData(player.getUUID());
            data.setToxinBuildup(50);
            data.setTicksSinceLastExposure(100);
            PhysiologyEventHandler.onPlayerTick(player, false, condition.equals("sleep"));
            assertEquals(condition.equals("cold") ? 49.9f : 49.7f, data.getToxinBuildup(), 0.0001f);
            source = Blocks.FURNACE.defaultBlockState().setValue(BlockStateProperties.LIT, true);
            NearbyHeatSources.invalidateAll();
            data.setToxinBuildup(50);
            when(player.isCrouching()).thenReturn(true);
            PhysiologyEventHandler.onPlayerTick(player, false, true);
            assertEquals(49.7f, data.getToxinBuildup(), 0.0001f);
        } finally {
            for (var entry : previous.entrySet()) entry.getKey().set(null, entry.getValue());
        }
    }
}
