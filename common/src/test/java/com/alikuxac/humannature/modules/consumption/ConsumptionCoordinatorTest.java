package com.alikuxac.humannature.modules.consumption;

import com.alikuxac.humannature.api.consumption.ConsumptionResult;
import com.alikuxac.humannature.api.consumption.ConsumptionToken;
import com.alikuxac.humannature.api.consumption.ConsumptionFeature;
import com.alikuxac.humannature.api.consumption.FoodResponse;
import com.alikuxac.humannature.api.blood.BloodType;
import com.alikuxac.humannature.modules.physiology.PhysiologyEventHandler;
import net.minecraft.nbt.CompoundTag;
import com.alikuxac.humannature.api.event.HumanNatureEvents;
import com.alikuxac.humannature.api.event.NutritionConsumptionEvent;
import com.alikuxac.humannature.api.injury.InjuryTier;
import com.alikuxac.humannature.api.nutrition.NutritionValues;
import com.alikuxac.humannature.config.ServerConfig;
import com.alikuxac.humannature.init.ModItems;
import com.alikuxac.humannature.modules.injury.InjuryModule;
import com.alikuxac.humannature.modules.physiology.PhysiologyModule;
import com.alikuxac.humannature.modules.physiology.PlayerPhysiologyData;
import com.alikuxac.humannature.modules.temperature.TemperatureModule;
import com.alikuxac.humannature.network.SyncNutritionPayload;
import net.minecraft.SharedConstants;
import net.minecraft.core.BlockPos;
import net.minecraft.core.component.DataComponents;
import net.minecraft.network.protocol.common.ClientboundCustomPayloadPacket;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.Bootstrap;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.server.network.ServerGamePacketListenerImpl;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.food.FoodData;
import net.minecraft.world.food.FoodProperties;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.Level;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.mockito.ArgumentCaptor;

import java.util.UUID;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.function.Consumer;
import java.util.function.Supplier;

import static com.alikuxac.humannature.api.consumption.ConsumptionResult.*;
import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

class ConsumptionCoordinatorTest {
    private static final ResourceLocation SOURCE = ResourceLocation.fromNamespaceAndPath("test", "cake_slice");
    private static final BlockPos POS = new BlockPos(2, 64, 3);
    private static final ResourceLocation OTHER = ResourceLocation.fromNamespaceAndPath("test", "z_response");
    private final Supplier<Boolean> oldExemptions = ServerConfig.ENABLE_ADDON_OVEREATING_EXEMPTIONS;
    private final Supplier<Boolean> oldIndigestion = ServerConfig.ENABLE_INDIGESTION;
    private final Supplier<Boolean> oldOvereating = ServerConfig.ENABLE_OVEREATING_REFLEX;
    private final Supplier<Boolean> oldPhysiology = ServerConfig.ENABLE_PHYSIOLOGY;
    private final Supplier<Boolean> oldNutrition = ServerConfig.ENABLE_NUTRIENT_RESERVES;
    private final Supplier<Boolean> oldDigestion = ServerConfig.ENABLE_DIGESTION_WINDOW;
    private final Supplier<Boolean> oldCalcium = ServerConfig.ENABLE_CALCIUM_HEALING;
    private final Supplier<Boolean> oldBlood = ServerConfig.ENABLE_BLOOD_SYSTEM;
    private final Supplier<Boolean> oldInjury = ServerConfig.ENABLE_INJURY;
    private final Supplier<Boolean> oldTemperature = ServerConfig.ENABLE_TEMPERATURE;
    private final Supplier<Item> oldBroth = ModItems.BONE_BROTH;
    private final ConsumptionCoordinator coordinator = ConsumptionCoordinator.INSTANCE;
    private final AtomicInteger tick = new AtomicInteger(100);
    private final AtomicInteger events = new AtomicInteger();
    private MinecraftServer server;
    private ServerLevel level;
    private ServerPlayer player;
    private FoodData hunger;
    private PlayerPhysiologyData data;
    private Consumer<NutritionConsumptionEvent> listener;

    @BeforeAll
    static void bootstrap() {
        SharedConstants.tryDetectVersion();
        Bootstrap.bootStrap();
    }

    @BeforeEach
    void setUp() {
        ServerConfig.ENABLE_PHYSIOLOGY = () -> true;
        ServerConfig.ENABLE_NUTRIENT_RESERVES = () -> true;
        ServerConfig.ENABLE_DIGESTION_WINDOW = () -> true;
        ServerConfig.ENABLE_CALCIUM_HEALING = () -> false;
        ServerConfig.ENABLE_BLOOD_SYSTEM = () -> false;
        ServerConfig.ENABLE_INJURY = () -> false;
        ServerConfig.ENABLE_TEMPERATURE = () -> false;
        ServerConfig.ENABLE_ADDON_OVEREATING_EXEMPTIONS = () -> true;
        ServerConfig.ENABLE_INDIGESTION = () -> true;
        ServerConfig.ENABLE_OVEREATING_REFLEX = () -> true;
        ModItems.BONE_BROTH = () -> Items.BONE;
        server = mock(MinecraftServer.class);
        when(server.isSameThread()).thenReturn(true);
        when(server.getTickCount()).thenAnswer(ignored -> tick.get());
        level = mock(ServerLevel.class);
        when(level.dimension()).thenReturn(Level.OVERWORLD);
        player = newPlayer(UUID.randomUUID());
        hunger = player.getFoodData();
        data = PhysiologyModule.getOrCreatePhysiologyData(player.getUUID());
        coordinator.invalidateAll();
        coordinator.setFoodResolver((consumer, stack) -> stack.get(DataComponents.FOOD));
        listen(event -> {
            events.incrementAndGet();
            event.setValues(new NutritionValues(2, 3, 5));
        });
    }

    @AfterEach
    void restore() {
        coordinator.unregisterFoodResponseProvider(SOURCE);
        coordinator.unregisterFoodResponseProvider(OTHER);
        coordinator.unregisterOvereatingPolicy(SOURCE);
        coordinator.unregisterOvereatingPolicy(OTHER);
        ServerConfig.ENABLE_ADDON_OVEREATING_EXEMPTIONS = oldExemptions;
        ServerConfig.ENABLE_INDIGESTION = oldIndigestion;
        ServerConfig.ENABLE_OVEREATING_REFLEX = oldOvereating;
        if (listener != null) HumanNatureEvents.unregisterNutritionConsumptionListener(listener);
        coordinator.invalidateAll();
        coordinator.setFoodResolver((consumer, stack) -> stack.get(DataComponents.FOOD));
        PhysiologyModule.clearData(player.getUUID());
        InjuryModule.clearFractureTimer(player.getUUID());
        TemperatureModule.removeTemperatureData(player.getUUID());
        ModItems.BONE_BROTH = oldBroth;
        ServerConfig.ENABLE_PHYSIOLOGY = oldPhysiology;
        ServerConfig.ENABLE_NUTRIENT_RESERVES = oldNutrition;
        ServerConfig.ENABLE_DIGESTION_WINDOW = oldDigestion;
        ServerConfig.ENABLE_CALCIUM_HEALING = oldCalcium;
        ServerConfig.ENABLE_BLOOD_SYSTEM = oldBlood;
        ServerConfig.ENABLE_INJURY = oldInjury;
        ServerConfig.ENABLE_TEMPERATURE = oldTemperature;
    }

    @Test
    void preparationAndCancellationHaveNoConsumptionEffects() {
        ConsumptionToken token = begin(apple(), null);
        assertUnchanged();
        assertEquals(CANCELLED, coordinator.cancel(player, token));
        assertEquals(CANCELLED, coordinator.confirm(player, token));
        assertUnchanged();
        assertNotNull(begin(apple(), null));
    }

    @Test
    void confirmationAppliesNutritionAndDigestionExactlyOnce() {
        ItemStack original = apple();
        ConsumptionToken token = begin(original, null);
        original.setCount(0);
        hunger.setFoodLevel(14);
        hunger.setSaturation(4.4f);
        assertEquals(APPLIED, coordinator.confirm(player, token));
        assertEquals(DUPLICATE, coordinator.confirm(player, token));
        assertEquals(DUPLICATE, coordinator.cancel(player, token));
        assertAppliedOnce();
        assertEquals(12, hunger.getFoodLevel());
        assertEquals(2.72f, hunger.getSaturationLevel(), 0.0001f);
        assertEquals(2, data.getPendingNutrition());
        assertEquals(1.68f, data.getPendingSaturation(), 0.0001f);
    }

    @Test
    void twoIndependentServingsInOneTickBothApply() {
        ServerConfig.ENABLE_DIGESTION_WINDOW = () -> false;
        assertEquals(APPLIED, coordinator.confirm(player, begin(apple(), null)));
        assertEquals(APPLIED, coordinator.confirm(player, begin(apple(), null)));
        assertEquals(4, data.getCalcium());
        assertEquals(6, data.getCarbohydrates());
        assertEquals(10, data.getVitamins());
        assertEquals(2, events.get());
        verify(player.connection, times(2)).send(any(ClientboundCustomPayloadPacket.class));
    }

    @Test
    void nativeFinishUsesStartSnapshotAndSuppressesDuplicateOrMissingStarts() {
        ItemStack original = apple();
        coordinator.startItem(player, original);
        hunger.setFoodLevel(20);
        hunger.setSaturation(10);
        coordinator.finishItem(player, original.copyWithCount(1));
        coordinator.finishItem(player, original);
        assertAppliedOnce();
        assertEquals(12, hunger.getFoodLevel());
        assertEquals(2.72f, hunger.getSaturationLevel(), 0.0001f);
        assertEquals(2, data.getPendingNutrition());
    }

    @Test
    void offhandFinishKeepsStartContextWhenUseChangesStackComponents() {
        ItemStack original = apple();
        when(player.getOffhandItem()).thenReturn(original);
        when(player.getUsedItemHand()).thenReturn(InteractionHand.MAIN_HAND);
        coordinator.startItem(player, original);
        ItemStack finished = original.copyWithCount(1);
        finished.set(DataComponents.CUSTOM_NAME, Component.literal("Changed while eating"));
        original.setCount(0);
        when(player.getUsedItemHand()).thenReturn(InteractionHand.OFF_HAND);
        listen(event -> {
            events.incrementAndGet();
            var context = event.getContext().orElseThrow();
            assertEquals(3, context.getStack().getCount());
            assertEquals(1, context.getServing().getCount());
            assertNull(context.getStack().get(DataComponents.CUSTOM_NAME));
            assertEquals(InteractionHand.OFF_HAND, context.getSource().hand());
            assertEquals(ResourceLocation.fromNamespaceAndPath("humannature", "item_use"), context.getSource().id());
            assertEquals(10, context.getInitialFood());
            assertEquals(2, context.getInitialSaturation());
            event.setValues(new NutritionValues(2, 3, 5));
        });
        coordinator.finishItem(player, finished);
        assertAppliedOnce();
    }

    @Test
    void nativeAndBlockConsumptionUseTheSameResolvedFood() {
        FoodProperties resolved = new FoodProperties.Builder().nutrition(8).saturationModifier(0.5f).build();
        coordinator.setFoodResolver((consumer, stack) -> resolved);
        coordinator.startItem(player, apple());
        coordinator.finishItem(player, apple());
        assertEquals(14, hunger.getFoodLevel());
        assertEquals(4, data.getPendingNutrition());
        assertEquals(5.6f, data.getPendingSaturation(), 0.0001f);
        data.resetDigestion();
        hunger.setFoodLevel(10);
        hunger.setSaturation(2);
        assertEquals(APPLIED, coordinator.confirm(player, begin(apple(), null)));
        assertEquals(14, hunger.getFoodLevel());
        assertEquals(4, data.getPendingNutrition());
        assertEquals(5.6f, data.getPendingSaturation(), 0.0001f);
        assertEquals(2, events.get());
    }

    @Test
    void maximumNutritionPreservesDigestionSplitWithoutIntegerOverflow() {
        FoodProperties food = mock(FoodProperties.class);
        when(food.nutrition()).thenReturn(Integer.MAX_VALUE);
        when(food.saturation()).thenReturn(1f);
        assertEquals(APPLIED, coordinator.confirm(player, begin(apple(), food)));
        assertEquals(20, hunger.getFoodLevel());
        assertEquals(1_073_741_823f, data.getPendingNutrition());
        assertTrue(Float.isFinite(data.getPendingSaturation()));
    }

    @Test
    void repeatedMaximumSaturationKeepsTheDigestionBufferFinite() {
        FoodProperties food = mock(FoodProperties.class);
        when(food.nutrition()).thenReturn(4);
        when(food.saturation()).thenReturn(Float.MAX_VALUE);
        assertEquals(APPLIED, coordinator.confirm(player, begin(apple(), food)));
        hunger.setFoodLevel(10);
        assertEquals(APPLIED, coordinator.confirm(player, begin(apple(), food)));
        assertTrue(Float.isFinite(data.getPendingSaturation()));
        assertEquals(Float.MAX_VALUE, data.getPendingSaturation());
        assertTrue(hunger.getFoodLevel() >= 0 && hunger.getFoodLevel() <= 20);
        assertTrue(Float.isFinite(hunger.getSaturationLevel()));
    }

    @Test
    void nativeFinishWithoutStartOrAfterStopCannotApply() {
        coordinator.finishItem(player, apple());
        coordinator.startItem(player, apple());
        coordinator.stopItem(player);
        coordinator.finishItem(player, apple());
        assertUnchanged();
    }

    @Test
    void newerNativeStartReplacesTheOldItemSession() {
        coordinator.startItem(player, apple());
        coordinator.startItem(player, new ItemStack(Items.BREAD));
        coordinator.finishItem(player, apple());
        assertUnchanged();
        coordinator.finishItem(player, new ItemStack(Items.BREAD));
        assertAppliedOnce();
    }

    @Test
    void stopAndOrphanTickReleaseNativeExclusion() {
        coordinator.startItem(player, apple());
        assertEquals(BUSY, coordinator.beginBlock(player, SOURCE, POS, apple(), null).result());
        when(player.isUsingItem()).thenReturn(false);
        ServerConfig.ENABLE_PHYSIOLOGY = () -> false;
        coordinator.tick(player);
        ServerConfig.ENABLE_PHYSIOLOGY = () -> true;
        assertNotNull(begin(apple(), null));
        coordinator.clear(player);
        when(player.isUsingItem()).thenReturn(true);
        assertEquals(BUSY, coordinator.beginBlock(player, SOURCE, POS, apple(), null).result());
    }

    @Test
    void blockCannotReplaceAnotherPendingServing() {
        ConsumptionToken first = begin(apple(), null);
        assertEquals(BUSY, coordinator.beginBlock(player, SOURCE, POS, apple(), null).result());
        assertEquals(APPLIED, coordinator.confirm(player, first));
        assertAppliedOnce();
    }

    @Test
    void startReplacesPreparedBlockWithoutApplyingIt() {
        ConsumptionToken first = begin(apple(), null);
        coordinator.startItem(player, apple());
        assertEquals(REJECTED, coordinator.confirm(player, first));
        coordinator.finishItem(player, apple());
        assertAppliedOnce();
    }

    @Test
    void terminalTokenAndDispatchGuardBlockReentrantConsumption() {
        ConsumptionToken token = begin(apple(), null);
        listen(event -> {
            events.incrementAndGet();
            assertEquals(DUPLICATE, coordinator.confirm(player, token));
            assertEquals(BUSY, coordinator.beginBlock(player, SOURCE, POS, apple(), null).result());
            coordinator.startItem(player, apple());
            coordinator.finishItem(player, apple());
            event.setValues(new NutritionValues(2, 3, 5));
        });
        assertEquals(APPLIED, coordinator.confirm(player, token));
        assertAppliedOnce();
        assertNotNull(begin(apple(), null));
    }

    @Test
    void thrownListenerLeavesTokenTerminalAndReleasesDispatchGuard() {
        ConsumptionToken token = begin(apple(), null);
        listen(event -> { throw new IllegalStateException("listener failed"); });
        assertThrows(IllegalStateException.class, () -> coordinator.confirm(player, token));
        assertEquals(DUPLICATE, coordinator.confirm(player, token));
        assertNotNull(begin(apple(), null));
        assertUnchanged();
    }

    @ParameterizedTest
    @ValueSource(strings = {"next-tick", "death", "reload", "logout", "dimension", "server-stop", "replacement-player"})
    void staleBlockTokensCannotApply(String reason) {
        ConsumptionToken token = begin(apple(), null);
        Player consumer = player;
        switch (reason) {
            case "next-tick" -> tick.incrementAndGet();
            case "death" -> when(player.isAlive()).thenReturn(false);
            case "reload" -> coordinator.invalidateAll();
            case "logout" -> coordinator.clear(player);
            case "dimension" -> when(level.dimension()).thenReturn(Level.NETHER);
            case "server-stop" -> coordinator.stopServer(server);
            case "replacement-player" -> consumer = newPlayer(player.getUUID());
        }
        assertEquals(REJECTED, coordinator.confirm(consumer, token));
        assertUnchanged();
    }

    @Test
    void expiredBlockIsReleasedByTickOrTheNextPreparation() {
        ConsumptionToken first = begin(apple(), null);
        tick.incrementAndGet();
        coordinator.tick(player);
        assertEquals(REJECTED, coordinator.confirm(player, first));
        ConsumptionToken second = begin(apple(), null);
        tick.incrementAndGet();
        ConsumptionToken third = begin(apple(), null);
        assertEquals(REJECTED, coordinator.confirm(player, second));
        assertEquals(APPLIED, coordinator.confirm(player, third));
        assertAppliedOnce();
    }

    @Test
    void wrongPlayerAndForeignTokenDoNotConsumeTheValidPendingServing() {
        ConsumptionToken token = begin(apple(), null);
        ServerPlayer other = newPlayer(UUID.randomUUID());
        assertEquals(REJECTED, coordinator.confirm(other, token));
        assertEquals(REJECTED, coordinator.cancel(other, token));
        assertEquals(REJECTED, coordinator.confirm(player, new ConsumptionToken() { }));
        assertEquals(APPLIED, coordinator.confirm(player, token));
        assertAppliedOnce();
    }

    @Test
    void wrongThreadCannotReadWorldOrInvalidateAValidToken() {
        ConsumptionToken token = begin(apple(), null);
        clearInvocations(level, player.connection);
        when(server.isSameThread()).thenReturn(false);
        assertEquals(REJECTED, coordinator.confirm(player, token));
        assertEquals(REJECTED, coordinator.cancel(player, token));
        assertEquals(REJECTED, coordinator.beginBlock(player, SOURCE, POS, apple(), null).result());
        coordinator.clear(player);
        coordinator.tick(player);
        verifyNoInteractions(level, player.connection);
        when(server.isSameThread()).thenReturn(true);
        assertEquals(APPLIED, coordinator.confirm(player, token));
        assertAppliedOnce();
    }

    @ParameterizedTest
    @ValueSource(strings = {"null-player", "client", "creative", "spectator", "dead", "null-source", "null-position", "null-stack", "empty-stack", "negative-nutrition", "negative-saturation", "nan-saturation", "infinite-saturation"})
    void invalidPreparationsCannotApply(String reason) {
        Player consumer = player;
        ResourceLocation source = SOURCE;
        BlockPos pos = POS;
        ItemStack stack = apple();
        FoodProperties food = null;
        switch (reason) {
            case "null-player" -> consumer = null;
            case "client" -> consumer = mock(Player.class);
            case "creative" -> when(player.isCreative()).thenReturn(true);
            case "spectator" -> when(player.isSpectator()).thenReturn(true);
            case "dead" -> when(player.isAlive()).thenReturn(false);
            case "null-source" -> source = null;
            case "null-position" -> pos = null;
            case "null-stack" -> stack = null;
            case "empty-stack" -> stack = ItemStack.EMPTY;
            default -> {
                food = mock(FoodProperties.class);
                when(food.nutrition()).thenReturn(reason.equals("negative-nutrition") ? -1 : 1);
                when(food.saturation()).thenReturn(switch (reason) {
                    case "negative-saturation" -> -1f;
                    case "nan-saturation" -> Float.NaN;
                    case "infinite-saturation" -> Float.POSITIVE_INFINITY;
                    default -> 1f;
                });
            }
        }
        var result = coordinator.beginBlock(consumer, source, pos, stack, food);
        assertEquals(REJECTED, result.result());
        assertTrue(result.token().isEmpty());
        assertUnchanged();
    }

    @Test
    void allMastersDisabledReturnsDisabledWithoutAllocatingSession() {
        ServerConfig.ENABLE_PHYSIOLOGY = () -> false;
        assertEquals(DISABLED, coordinator.beginBlock(player, SOURCE, POS, apple(), null).result());
        coordinator.startItem(player, apple());
        ServerConfig.ENABLE_PHYSIOLOGY = () -> true;
        coordinator.finishItem(player, apple());
        assertUnchanged();
        assertNotNull(begin(apple(), null));
    }

    @Test
    void disablingAllMastersAfterPreparationMakesItTerminalWithoutEffects() {
        ConsumptionToken token = begin(apple(), null);
        ServerConfig.ENABLE_PHYSIOLOGY = () -> false;
        assertEquals(DISABLED, coordinator.confirm(player, token));
        ServerConfig.ENABLE_PHYSIOLOGY = () -> true;
        assertEquals(REJECTED, coordinator.confirm(player, token));
        assertUnchanged();
    }

    @Test
    void temperatureAndInjuryRemainIndependentOfPhysiology() {
        ServerConfig.ENABLE_PHYSIOLOGY = () -> false;
        ServerConfig.ENABLE_TEMPERATURE = () -> true;
        ServerConfig.ENABLE_INJURY = () -> true;
        InjuryModule.startFractureTimer(player.getUUID(), InjuryTier.TIER_1_SINGLE_LEG);
        int fracture = InjuryModule.getRemainingFractureTime(player.getUUID());
        var temperature = TemperatureModule.getOrCreateTemperatureData(player.getUUID());
        temperature.setWetnessBuffer(0.8f);
        assertEquals(APPLIED, coordinator.confirm(player, begin(new ItemStack(Items.MUSHROOM_STEW), null)));
        assertEquals(fracture - (int) (fracture * 0.30), InjuryModule.getRemainingFractureTime(player.getUUID()));
        assertEquals(0.4f, temperature.getWetnessBuffer(), 0.0001f);
        assertEquals(ServerConfig.INTERNAL_WARMING_DURATION_TICKS.get().intValue(), temperature.getInternalWarmingTicks());
        assertEquals(0, events.get());
        verifyNoInteractions(player.connection);
    }

    @Test
    void nonFoodMilkKeepsExistingConsumptionEffects() {
        data.addIndigestion(50);
        assertEquals(APPLIED, coordinator.confirm(player, begin(new ItemStack(Items.MILK_BUCKET), null)));
        assertEquals(0, data.getIndigestionBuildup());
        assertEquals(0, data.getPendingNutrition());
        assertEquals(10, hunger.getFoodLevel());
        assertAppliedOnce();
    }

    @Test
    void emptyFinalStackStillUsesOriginalSnapshotOnce() {
        ItemStack original = new ItemStack(Items.APPLE);
        coordinator.startItem(player, original);
        original.setCount(0);
        coordinator.finishItem(player, ItemStack.EMPTY);
        coordinator.finishItem(player, ItemStack.EMPTY);
        assertAppliedOnce();
        assertEquals(2, data.getPendingNutrition());
    }

    @Test
    void providerPriorityAndIdDetermineOneResponseWithoutStacking() {
        coordinator.registerFoodResponseProvider(OTHER, 10, context -> new FoodResponse(20, 0));
        coordinator.registerFoodResponseProvider(SOURCE, 10, context -> new FoodResponse(10, 0));
        coordinator.confirm(player, begin(apple(), null));
        assertEquals(10, data.getIndigestionBuildup());
        coordinator.unregisterFoodResponseProvider(SOURCE);
        coordinator.registerFoodResponseProvider(SOURCE, 5, context -> new FoodResponse(80, 0));
        coordinator.confirm(player, begin(apple(), null));
        assertEquals(30, data.getIndigestionBuildup());
        coordinator.registerFoodResponseProvider(OTHER, 10, context -> new FoodResponse(-500, 0));
        coordinator.confirm(player, begin(apple(), null));
        assertEquals(0, data.getIndigestionBuildup());
    }

    @ParameterizedTest
    @ValueSource(strings = {"nan", "infinity", "negative-duration", "throw", "abstain"})
    void invalidProvidersFallBackToVanillaWithoutLeakingState(String reason) {
        coordinator.registerFoodResponseProvider(SOURCE, 100, context -> switch (reason) {
            case "throw" -> throw new IllegalStateException("broken addon");
            case "abstain" -> null;
            case "nan" -> new FoodResponse(Float.NaN, 0);
            case "infinity" -> new FoodResponse(Float.POSITIVE_INFINITY, 0);
            default -> new FoodResponse(0, -1);
        });
        coordinator.confirm(player, begin(new ItemStack(Items.CHICKEN), null));
        assertEquals(40, data.getIndigestionBuildup());
        coordinator.invalidateAll();
        coordinator.unregisterFoodResponseProvider(SOURCE);
        coordinator.confirm(player, begin(apple(), null));
        assertEquals(40, data.getIndigestionBuildup());
    }

    @Test
    void responseIsClampedAndRespectsIndigestionSwitch() {
        coordinator.registerFoodResponseProvider(SOURCE, 0, context -> new FoodResponse(500, 0));
        ConsumptionToken cancelled = begin(apple(), null);
        coordinator.cancel(player, cancelled);
        assertEquals(0, data.getIndigestionBuildup());
        coordinator.confirm(player, begin(apple(), null));
        assertEquals(100, data.getIndigestionBuildup());
        ServerConfig.ENABLE_INDIGESTION = () -> false;
        coordinator.registerFoodResponseProvider(SOURCE, 0, context -> new FoodResponse(-100, 0));
        coordinator.confirm(player, begin(apple(), null));
        assertEquals(100, data.getIndigestionBuildup());
    }

    @Test
    void exemptionLeavesPreviousPenaltyAndDigestionIntactForItemAndBlock() {
        hunger.setFoodLevel(20);
        coordinator.confirm(player, begin(apple(), null));
        assertEquals(1, data.getRecentEatsWhenFull());
        long previousFullEat = data.getLastFullEatGameTime();
        coordinator.registerOvereatingPolicy(SOURCE, context -> true);
        coordinator.registerOvereatingPolicy(OTHER, context -> false);
        coordinator.startItem(player, apple());
        coordinator.finishItem(player, apple());
        ConsumptionToken block = begin(apple(), null);
        coordinator.confirm(player, block);
        coordinator.confirm(player, block);
        assertEquals(1, data.getRecentEatsWhenFull());
        assertEquals(previousFullEat, data.getLastFullEatGameTime());
        assertEquals(6, data.getPendingNutrition());
        assertEquals(3, events.get());
        ServerConfig.ENABLE_ADDON_OVEREATING_EXEMPTIONS = () -> false;
        coordinator.confirm(player, begin(apple(), null));
        assertEquals(2, data.getRecentEatsWhenFull());
    }

    @Test
    void policyOnlyRunsForConfirmedFullServingsAndFailuresAbstain() {
        AtomicInteger calls = new AtomicInteger();
        coordinator.registerOvereatingPolicy(SOURCE, context -> { calls.incrementAndGet(); return true; });
        coordinator.confirm(player, begin(apple(), null));
        assertEquals(0, calls.get());
        hunger.setFoodLevel(20);
        coordinator.cancel(player, begin(apple(), null));
        assertEquals(0, calls.get());
        coordinator.registerOvereatingPolicy(SOURCE, context -> { throw new IllegalStateException("broken policy"); });
        coordinator.confirm(player, begin(apple(), null));
        assertEquals(1, data.getRecentEatsWhenFull());
        coordinator.registerOvereatingPolicy(SOURCE, context -> true);
        coordinator.registerOvereatingPolicy(OTHER, context -> { throw new IllegalStateException("broken second policy"); });
        coordinator.confirm(player, begin(apple(), null));
        assertEquals(1, data.getRecentEatsWhenFull());
        coordinator.unregisterOvereatingPolicy(SOURCE);
        coordinator.unregisterOvereatingPolicy(OTHER);
        coordinator.confirm(player, begin(apple(), null));
        assertEquals(2, data.getRecentEatsWhenFull());
    }

    @Test
    void featureQueriesReflectParentAndIndividualSwitches() {
        assertTrue(coordinator.isEnabled(ConsumptionFeature.DIGESTION));
        assertTrue(coordinator.isEnabled(ConsumptionFeature.OVEREATING_EXEMPTION));
        ServerConfig.ENABLE_OVEREATING_REFLEX = () -> false;
        assertFalse(coordinator.isEnabled(ConsumptionFeature.OVEREATING_EXEMPTION));
        ServerConfig.ENABLE_PHYSIOLOGY = () -> false;
        for (ConsumptionFeature feature : ConsumptionFeature.values()) assertFalse(coordinator.isEnabled(feature));
        assertFalse(coordinator.isEnabled(null));
    }

    @Test
    void bloodBoostRefreshesBoundedTimerAndPersistsWithoutImmediateHealing() {
        ServerConfig.ENABLE_BLOOD_SYSTEM = () -> true;
        hunger.setFoodLevel(20);
        data.setBloodVolume((short) 4000);
        assertEquals(APPLIED, coordinator.grantBloodRecoveryBoost(player, SOURCE, Integer.MAX_VALUE));
        assertEquals(ServerConfig.BLOOD_MEAT_BOOST_DURATION_TICKS.get().intValue(), data.getBloodRegenBoostTicks());
        assertEquals(APPLIED, coordinator.grantBloodRecoveryBoost(player, SOURCE, 10));
        assertEquals(APPLIED, coordinator.grantBloodRecoveryBoost(player, OTHER, 10));
        assertEquals(1200, data.getBloodRegenBoostTicks());
        assertEquals(4000, data.getBloodVolume());
        assertEquals(1200, player.getPersistentData().getCompound(Player.PERSISTED_NBT_TAG)
                .getCompound("HumanNatureBlood").getInt("BloodRegenBoostTicks"));
        verify(player, never()).heal(anyFloat());
        verifyNoInteractions(player.connection);
    }

    @ParameterizedTest
    @ValueSource(strings = {"bleeding", "hungry", "creative", "spectator", "dead", "thread", "source", "duration", "module", "parent"})
    void bloodBoostRejectsIneligibleRequests(String reason) {
        ServerConfig.ENABLE_BLOOD_SYSTEM = () -> true;
        hunger.setFoodLevel(20);
        switch (reason) {
            case "bleeding" -> data.setBleedingTier((byte) 2);
            case "hungry" -> hunger.setFoodLevel(17);
            case "creative" -> when(player.isCreative()).thenReturn(true);
            case "spectator" -> when(player.isSpectator()).thenReturn(true);
            case "dead" -> when(player.isAlive()).thenReturn(false);
            case "thread" -> when(server.isSameThread()).thenReturn(false);
            case "module" -> ServerConfig.ENABLE_BLOOD_SYSTEM = () -> false;
            case "parent" -> ServerConfig.ENABLE_PHYSIOLOGY = () -> false;
        }
        var result = coordinator.grantBloodRecoveryBoost(player, reason.equals("source") ? null : SOURCE,
                reason.equals("duration") ? 0 : 100);
        assertEquals(reason.equals("module") || reason.equals("parent") ? DISABLED : REJECTED, result);
        assertEquals(0, data.getBloodRegenBoostTicks());
    }

    @Test
    void logoutSavesRemainingBoostAndReleasesPhysiologyData() {
        data.setBloodRegenBoostTicks(900);
        PhysiologyEventHandler.onPlayerLoggedOut(player);
        assertEquals(900, player.getPersistentData().getCompound(Player.PERSISTED_NBT_TAG)
                .getCompound("HumanNatureBlood").getInt("BloodRegenBoostTicks"));
        assertNotSame(data, PhysiologyModule.getOrCreatePhysiologyData(player.getUUID()));
    }

    @Test
    void grantedBoostUsesNormalTickAndStopsRegenerationWhenHungerOrBleedingChanges() throws Exception {
        ServerConfig.ENABLE_BLOOD_SYSTEM = () -> true;
        hunger.setFoodLevel(20);
        player.tickCount = 1;
        data.setBloodType(BloodType.O_POSITIVE);
        data.setBloodVolume((short) 4000);
        assertEquals(APPLIED, coordinator.grantBloodRecoveryBoost(player, SOURCE, 10));
        var tickMethod = PhysiologyEventHandler.class.getDeclaredMethod("handleBloodTick", Player.class, PlayerPhysiologyData.class);
        tickMethod.setAccessible(true);
        tickMethod.invoke(null, player, data);
        assertEquals(4003, data.getBloodVolume());
        assertEquals(9, data.getBloodRegenBoostTicks());
        hunger.setFoodLevel(17);
        tickMethod.invoke(null, player, data);
        assertEquals(4003, data.getBloodVolume());
        hunger.setFoodLevel(20);
        data.setBleedingTier((byte) 2);
        tickMethod.invoke(null, player, data);
        assertEquals(4003, data.getBloodVolume());
        data.setBleedingTier((byte) 0);
        data.setBloodRegenBoostTicks(1);
        tickMethod.invoke(null, player, data);
        assertEquals(0, data.getBloodRegenBoostTicks());
        assertEquals(4004, data.getBloodVolume());
        verify(player, never()).heal(anyFloat());
    }

    @Test
    void deathClearsTokenAndBoostEvenWithParentModuleDisabled() {
        ConsumptionToken token = begin(apple(), null);
        data.setBloodRegenBoostTicks(900);
        var blood = new CompoundTag();
        blood.putShort("BloodVolume", (short) 3200);
        var persisted = new CompoundTag();
        persisted.put("HumanNatureBlood", blood);
        player.getPersistentData().put(Player.PERSISTED_NBT_TAG, persisted);
        ServerConfig.ENABLE_PHYSIOLOGY = () -> false;
        coordinator.resetAfterDeath(player);
        assertEquals(REJECTED, coordinator.confirm(player, token));
        assertEquals(0, data.getBloodRegenBoostTicks());
        assertEquals(0, player.getPersistentData().getCompound(Player.PERSISTED_NBT_TAG)
                .getCompound("HumanNatureBlood").getInt("BloodRegenBoostTicks"));
        assertEquals(3200, player.getPersistentData().getCompound(Player.PERSISTED_NBT_TAG)
                .getCompound("HumanNatureBlood").getShort("BloodVolume"));
    }

    private ServerPlayer newPlayer(UUID id) {
        ServerPlayer consumer = mock(ServerPlayer.class);
        when(consumer.getUUID()).thenReturn(id);
        when(consumer.getServer()).thenReturn(server);
        when(consumer.level()).thenReturn(level);
        when(consumer.isAlive()).thenReturn(true);
        when(consumer.getUsedItemHand()).thenReturn(InteractionHand.MAIN_HAND);
        FoodData foodData = new FoodData();
        foodData.setFoodLevel(10);
        foodData.setSaturation(2);
        when(consumer.getFoodData()).thenReturn(foodData);
        when(consumer.getPersistentData()).thenReturn(new CompoundTag());
        consumer.connection = mock(ServerGamePacketListenerImpl.class);
        return consumer;
    }

    private ConsumptionToken begin(ItemStack stack, FoodProperties food) {
        var preparation = coordinator.beginBlock(player, SOURCE, POS, stack, food);
        assertEquals(PREPARED, preparation.result());
        return preparation.token().orElseThrow();
    }

    private ItemStack apple() {
        return new ItemStack(Items.APPLE, 3);
    }

    private void listen(Consumer<NutritionConsumptionEvent> consumer) {
        if (listener != null) HumanNatureEvents.unregisterNutritionConsumptionListener(listener);
        listener = consumer;
        HumanNatureEvents.registerNutritionConsumptionListener(listener);
    }

    private void assertUnchanged() {
        assertEquals(0, data.getCalcium());
        assertEquals(0, data.getCarbohydrates());
        assertEquals(0, data.getVitamins());
        assertEquals(0, data.getPendingNutrition());
        assertEquals(0, events.get());
        verifyNoInteractions(player.connection);
    }

    private void assertAppliedOnce() {
        assertEquals(2, data.getCalcium());
        assertEquals(3, data.getCarbohydrates());
        assertEquals(5, data.getVitamins());
        assertEquals(1, events.get());
        var packet = ArgumentCaptor.forClass(ClientboundCustomPayloadPacket.class);
        verify(player.connection).send(packet.capture());
        assertEquals(new SyncNutritionPayload((byte) 2, (byte) 3, (byte) 5), packet.getValue().payload());
        verifyNoMoreInteractions(player.connection);
    }
}
