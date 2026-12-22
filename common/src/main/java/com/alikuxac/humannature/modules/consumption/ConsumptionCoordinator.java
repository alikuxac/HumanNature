package com.alikuxac.humannature.modules.consumption;

import com.alikuxac.humannature.api.consumption.ConsumptionContext;
import com.alikuxac.humannature.api.consumption.ConsumptionPreparation;
import com.alikuxac.humannature.api.consumption.ConsumptionResult;
import com.alikuxac.humannature.api.consumption.ConsumptionSource;
import com.alikuxac.humannature.api.consumption.ConsumptionToken;
import com.alikuxac.humannature.api.consumption.IConsumptionAccessor;
import com.alikuxac.humannature.api.consumption.ConsumptionFeature;
import com.alikuxac.humannature.api.consumption.IFoodResponseProvider;
import com.alikuxac.humannature.api.consumption.IOvereatingPolicy;
import com.alikuxac.humannature.config.ServerConfig;
import com.alikuxac.humannature.modules.injury.InjuryEventHandler;
import com.alikuxac.humannature.modules.physiology.PhysiologyEventHandler;
import com.alikuxac.humannature.modules.physiology.PhysiologyModule;
import com.alikuxac.humannature.modules.physiology.PlayerPhysiologyData;
import com.alikuxac.humannature.modules.environment.NearbyHeatSources;
import com.alikuxac.humannature.modules.temperature.TemperatureEventHandler;
import net.minecraft.core.BlockPos;
import net.minecraft.core.component.DataComponents;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.food.FoodProperties;
import net.minecraft.world.item.ItemStack;
import org.jetbrains.annotations.Nullable;

import java.util.HashMap;
import java.util.HashSet;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.function.BiFunction;

import static com.alikuxac.humannature.api.consumption.ConsumptionResult.*;

public final class ConsumptionCoordinator implements IConsumptionAccessor {
    public static final ConsumptionCoordinator INSTANCE = new ConsumptionCoordinator();
    private static final ResourceLocation ITEM_SOURCE = ResourceLocation.fromNamespaceAndPath("humannature", "item_use");

    private final Map<UUID, Pending> pending = new HashMap<>();
    private final Set<UUID> dispatching = new HashSet<>();
    private BiFunction<Player, ItemStack, FoodProperties> foodResolver = (player, stack) -> stack.get(DataComponents.FOOD);
    private long generation;

    private ConsumptionCoordinator() { }

    @Override
    public boolean isEnabled(ConsumptionFeature feature) {
        return ConsumptionResponses.isEnabled(feature);
    }

    @Override
    public void registerFoodResponseProvider(ResourceLocation id, int priority, IFoodResponseProvider provider) {
        ConsumptionResponses.register(id, priority, provider);
    }

    @Override
    public void unregisterFoodResponseProvider(ResourceLocation id) {
        ConsumptionResponses.unregister(id);
    }

    @Override
    public void registerOvereatingPolicy(ResourceLocation id, IOvereatingPolicy policy) {
        ConsumptionResponses.registerPolicy(id, policy);
    }

    @Override
    public void unregisterOvereatingPolicy(ResourceLocation id) {
        ConsumptionResponses.unregisterPolicy(id);
    }

    @Override
    public ConsumptionResult grantBloodRecoveryBoost(Player player, ResourceLocation sourceId, int durationTicks) {
        if (serverThread(player) == null || sourceId == null || durationTicks <= 0 || !eligible(player)) return REJECTED;
        if (!isEnabled(ConsumptionFeature.BLOOD_RECOVERY)) return DISABLED;
        PlayerPhysiologyData data = PhysiologyModule.getOrCreatePhysiologyData(player.getUUID());
        if (data.isBleeding() || player.getFoodData().getFoodLevel() < 18) return REJECTED;
        int duration = Math.min(durationTicks, ConsumptionResponses.maxBoostTicks());
        if (duration <= 0) return DISABLED;
        data.setBloodRegenBoostTicks(Math.max(data.getBloodRegenBoostTicks(), duration));
        PhysiologyEventHandler.savePlayerBloodNbt(player, data);
        return APPLIED;
    }

    public void setFoodResolver(BiFunction<Player, ItemStack, FoodProperties> resolver) {
        foodResolver = Objects.requireNonNull(resolver, "resolver");
    }

    @Override
    public ConsumptionPreparation beginBlock(Player player, ResourceLocation sourceId, BlockPos position,
                                             ItemStack serving, @Nullable FoodProperties actualFood) {
        MinecraftServer server = serverThread(player);
        if (server == null || !eligible(player) || sourceId == null || position == null || !validStack(serving)) {
            return preparation(REJECTED);
        }
        UUID id = player.getUUID();
        if (dispatching.contains(id)) return preparation(BUSY);
        discardStale(player, server);
        if (pending.containsKey(id) || player.isUsingItem()) return preparation(BUSY);
        if (!enabled()) return preparation(DISABLED);
        FoodProperties food = actualFood != null ? actualFood : foodResolver.apply(player, serving.copyWithCount(1));
        if (!validFood(food)) return preparation(REJECTED);
        ConsumptionSource source = new ConsumptionSource(sourceId, ConsumptionSource.Kind.BLOCK,
                player.level().dimension(), position, null);
        Pending session = capture(player, server, serving, food, source);
        pending.put(id, session);
        return new ConsumptionPreparation(PREPARED, Optional.of(session));
    }

    @Override
    public ConsumptionResult confirm(Player player, ConsumptionToken token) {
        MinecraftServer server = serverThread(player);
        if (server == null || !(token instanceof Pending session) || session.player != player || session.server != server) {
            return REJECTED;
        }
        if (session.state != PREPARED) return terminalResult(session);
        if (!eligible(player) || !current(session, player, server)) {
            retire(session, REJECTED);
            return REJECTED;
        }
        return apply(session);
    }

    @Override
    public ConsumptionResult cancel(Player player, ConsumptionToken token) {
        MinecraftServer server = serverThread(player);
        if (server == null || !(token instanceof Pending session) || session.player != player || session.server != server) {
            return REJECTED;
        }
        if (session.state != PREPARED) return terminalResult(session);
        if (!eligible(player) || !current(session, player, server)) {
            retire(session, REJECTED);
            return REJECTED;
        }
        retire(session, CANCELLED);
        return CANCELLED;
    }

    public void startItem(Player player, ItemStack stack) {
        MinecraftServer server = serverThread(player);
        if (server == null || !eligible(player) || !validStack(stack) || dispatching.contains(player.getUUID())) return;
        Pending previous = pending.get(player.getUUID());
        if (previous != null) retire(previous, REJECTED);
        if (!enabled()) return;
        FoodProperties food = foodResolver.apply(player, stack.copy());
        if (!validFood(food)) return;
        InteractionHand hand = player.getOffhandItem() == stack ? InteractionHand.OFF_HAND : InteractionHand.MAIN_HAND;
        ConsumptionSource source = new ConsumptionSource(ITEM_SOURCE, ConsumptionSource.Kind.ITEM,
                player.level().dimension(), null, hand);
        pending.put(player.getUUID(), capture(player, server, stack, food, source));
    }

    public void finishItem(Player player, ItemStack stack) {
        MinecraftServer server = serverThread(player);
        if (server == null || !eligible(player) || dispatching.contains(player.getUUID())) return;
        Pending session = pending.get(player.getUUID());
        if (session == null || session.context.getSource().kind() != ConsumptionSource.Kind.ITEM) return;
        if (!current(session, player, server)) {
            retire(session, REJECTED);
            return;
        }
        if (session.context.getSource().hand() != player.getUsedItemHand()) return;
        if (validStack(stack) && session.context.getStack().getItem() != stack.getItem()) return;
        apply(session);
    }

    public void stopItem(Player player) {
        if (serverThread(player) == null) return;
        Pending session = pending.get(player.getUUID());
        if (session != null && session.player == player && session.context.getSource().kind() == ConsumptionSource.Kind.ITEM) {
            retire(session, CANCELLED);
        }
    }

    public void tick(Player player) {
        MinecraftServer server = serverThread(player);
        if (server == null) return;
        Pending session = pending.get(player.getUUID());
        if (session != null && (!eligible(player) || !current(session, player, server)
                || session.context.getSource().kind() == ConsumptionSource.Kind.ITEM && !player.isUsingItem())) {
            retire(session, REJECTED);
        }
    }

    public void clear(Player player) {
        if (serverThread(player) == null) return;
        NearbyHeatSources.clear(player);
        Pending session = pending.get(player.getUUID());
        if (session != null && session.player == player) retire(session, REJECTED);
    }

    public void resetAfterDeath(Player player) {
        if (serverThread(player) == null) return;
        clear(player);
        PlayerPhysiologyData data = PhysiologyModule.getOrCreatePhysiologyData(player.getUUID());
        data.setBloodRegenBoostTicks(0);
        var root = player.getPersistentData();
        var persisted = root.getCompound(Player.PERSISTED_NBT_TAG);
        var blood = persisted.getCompound("HumanNatureBlood");
        blood.putInt("BloodRegenBoostTicks", 0);
        persisted.put("HumanNatureBlood", blood);
        root.put(Player.PERSISTED_NBT_TAG, persisted);
    }

    public void invalidateAll() {
        generation++;
        pending.values().forEach(session -> session.state = REJECTED);
        pending.clear();
    }

    public void stopServer(MinecraftServer server) {
        if (server == null || !server.isSameThread()) return;
        pending.values().removeIf(session -> {
            if (session.server != server) return false;
            session.state = REJECTED;
            return true;
        });
        PhysiologyModule.clearAll();
    }

    private Pending capture(Player player, MinecraftServer server, ItemStack stack, @Nullable FoodProperties food,
                            ConsumptionSource source) {
        ConsumptionContext context = new ConsumptionContext(player, stack, food,
                player.getFoodData().getFoodLevel(), player.getFoodData().getSaturationLevel(), source);
        return new Pending(player, server, server.getTickCount(), generation, context);
    }

    private ConsumptionResult apply(Pending session) {
        if (!enabled()) {
            retire(session, REJECTED);
            return DISABLED;
        }
        UUID id = session.player.getUUID();
        if (dispatching.contains(id)) return BUSY;
        retire(session, APPLIED);
        dispatching.add(id);
        try {
            if (ServerConfig.ENABLE_INJURY.get()) InjuryEventHandler.handleItemConsumption(session.player, session.context.getServing());
            if (ServerConfig.ENABLE_PHYSIOLOGY.get()) PhysiologyEventHandler.handleConsumption(session.context);
            if (ServerConfig.ENABLE_TEMPERATURE.get()) TemperatureEventHandler.handleItemConsumption(session.player, session.context.getServing());
        } finally {
            dispatching.remove(id);
        }
        return APPLIED;
    }

    private void discardStale(Player player, MinecraftServer server) {
        Pending session = pending.get(player.getUUID());
        if (session != null && !current(session, player, server)) retire(session, REJECTED);
    }

    private boolean current(Pending session, Player player, MinecraftServer server) {
        return session.state == PREPARED && session.player == player && session.server == server
                && session.generation == generation && pending.get(player.getUUID()) == session
                && session.context.getSource().dimension().equals(player.level().dimension())
                && (session.context.getSource().kind() == ConsumptionSource.Kind.ITEM || session.tick == server.getTickCount());
    }

    private void retire(Pending session, ConsumptionResult state) {
        session.state = state;
        pending.remove(session.player.getUUID(), session);
    }

    private static ConsumptionResult terminalResult(Pending session) {
        return session.state == APPLIED ? DUPLICATE : session.state;
    }

    private static ConsumptionPreparation preparation(ConsumptionResult result) {
        return new ConsumptionPreparation(result, Optional.empty());
    }

    private static boolean enabled() {
        return ServerConfig.ENABLE_INJURY.get() || ServerConfig.ENABLE_PHYSIOLOGY.get() || ServerConfig.ENABLE_TEMPERATURE.get();
    }

    private static boolean validStack(@Nullable ItemStack stack) {
        return stack != null && !stack.isEmpty();
    }

    private static boolean validFood(@Nullable FoodProperties food) {
        return food == null || food.nutrition() >= 0 && Float.isFinite(food.saturation()) && food.saturation() >= 0;
    }

    private static boolean eligible(Player player) {
        return !player.level().isClientSide() && player.isAlive() && !player.isCreative() && !player.isSpectator();
    }

    @Nullable
    private static MinecraftServer serverThread(@Nullable Player player) {
        if (!(player instanceof ServerPlayer)) return null;
        MinecraftServer server = player.getServer();
        return server != null && server.isSameThread() ? server : null;
    }

    private static final class Pending implements ConsumptionToken {
        private final Player player;
        private final MinecraftServer server;
        private final int tick;
        private final long generation;
        private final ConsumptionContext context;
        private ConsumptionResult state = PREPARED;

        private Pending(Player player, MinecraftServer server, int tick, long generation, ConsumptionContext context) {
            this.player = player;
            this.server = server;
            this.tick = tick;
            this.generation = generation;
            this.context = context;
        }
    }
}
