package com.alikuxac.humannature.forge.event;

import com.alikuxac.humannature.HumanNatureCommon;
import com.alikuxac.humannature.config.ServerConfig;
import com.alikuxac.humannature.modules.consumption.ConsumptionCoordinator;
import com.alikuxac.humannature.modules.environment.NearbyHeatSources;
import com.alikuxac.humannature.modules.injury.InjuryEventHandler;
import com.alikuxac.humannature.modules.physiology.PhysiologyEventHandler;
import com.alikuxac.humannature.modules.physiology.FoodNutritionReloadListener;
import com.alikuxac.humannature.modules.physiology.FoodNutritionSync;
import net.minecraftforge.event.OnDatapackSyncEvent;
import com.alikuxac.humannature.modules.temperature.TemperatureEventHandler;
import com.alikuxac.humannature.modules.weight.WeightEventHandler;
import com.alikuxac.humannature.forge.init.ForgeModPotions;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.alchemy.Potions;
import net.minecraftforge.event.brewing.BrewingRecipeRegisterEvent;
import net.minecraft.world.phys.Vec3;
import net.minecraftforge.event.TickEvent;
import net.minecraftforge.event.entity.item.ItemTossEvent;
import net.minecraftforge.event.entity.living.LivingDamageEvent;
import net.minecraftforge.event.entity.living.LivingDeathEvent;
import net.minecraftforge.event.entity.living.LivingEntityUseItemEvent;
import net.minecraftforge.event.entity.living.LivingEquipmentChangeEvent;
import net.minecraftforge.event.entity.living.LivingEvent;
import net.minecraftforge.event.entity.living.LivingFallEvent;
import net.minecraftforge.event.entity.living.LivingHealEvent;
import net.minecraftforge.event.entity.living.ShieldBlockEvent;
import net.minecraftforge.event.entity.living.LivingUseTotemEvent;
import net.minecraftforge.event.entity.living.MobEffectEvent;
import net.minecraftforge.event.entity.player.AttackEntityEvent;
import net.minecraftforge.event.entity.player.PlayerContainerEvent;
import net.minecraftforge.event.entity.player.PlayerEvent;
import net.minecraftforge.event.entity.player.PlayerInteractEvent;
import net.minecraftforge.event.level.BlockEvent;
import net.minecraftforge.event.server.ServerStoppedEvent;
import net.minecraftforge.event.AddReloadListenerEvent;
import net.minecraftforge.eventbus.api.Event;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;

import java.util.HashMap;
import java.util.Map;
import java.util.List;
import java.util.UUID;

@Mod.EventBusSubscriber(modid = HumanNatureCommon.MOD_ID)
public class ForgeEvents {

    @SubscribeEvent
    public static void onServerStopped(ServerStoppedEvent event) {
        ConsumptionCoordinator.INSTANCE.stopServer(event.getServer());
        NearbyHeatSources.invalidateAll();
    }

    @SubscribeEvent
    public static void onDatapackSync(OnDatapackSyncEvent event) {
        FoodNutritionSync.sync(event.getPlayer() != null ? List.of(event.getPlayer()) : event.getPlayerList().getPlayers());
    }

    @SubscribeEvent
    public static void onAddReloadListeners(AddReloadListenerEvent event) {
        event.addListener(FoodNutritionReloadListener.INSTANCE);
    }

    @SubscribeEvent
    public static void onBrewingRecipeRegister(BrewingRecipeRegisterEvent event) {
        event.getBuilder().addMix(Potions.AWKWARD, Items.ARMADILLO_SCUTE, ForgeModPotions.BURDEN_BEARER.getHolder().get());
        event.getBuilder().addMix(Potions.AWKWARD, Items.IRON_INGOT, ForgeModPotions.BURDEN_BEARER.getHolder().get());
        event.getBuilder().addMix(ForgeModPotions.BURDEN_BEARER.getHolder().get(), Items.REDSTONE, ForgeModPotions.LONG_BURDEN_BEARER.getHolder().get());
        event.getBuilder().addMix(ForgeModPotions.BURDEN_BEARER.getHolder().get(), Items.GLOWSTONE_DUST, ForgeModPotions.STRONG_BURDEN_BEARER.getHolder().get());
    }

    private static final Map<UUID, Float> PREV_WALK_DIST = new HashMap<>();

    @SubscribeEvent
    public static void onLivingUseTotem(LivingUseTotemEvent event) {
        if (event.getEntity() instanceof Player player) {
            InjuryEventHandler.onLivingUseTotem(player, event.getSource(), event.getTotem(), event.getHandHolding());
        }
    }

    @SubscribeEvent
    public static void onMobEffectApplicable(MobEffectEvent.Applicable event) {
        if (event.getEntity() instanceof Player player) {
            if (InjuryEventHandler.shouldDenyMobEffect(player, event.getEffectInstance())) {
                event.setResult(Event.Result.DENY);
                return;
            }
            if (PhysiologyEventHandler.handleMobEffectApplicable(player, event.getEffectInstance())) {
                event.setResult(Event.Result.DENY);
            }
        }
    }

    @SubscribeEvent
    public static void onLivingJump(LivingEvent.LivingJumpEvent event) {
        if (event.getEntity() instanceof Player player) {
            if (player.level().isClientSide()) return;
            PhysiologyEventHandler.recordJumpAction(player);
        }
    }

    @SubscribeEvent
    public static void onLivingFall(LivingFallEvent event) {
        InjuryEventHandler.onLivingFall(event.getEntity(), event.getDistance(), event.getDamageMultiplier());
        if (event.getEntity() instanceof Player player) {
            float mult = WeightEventHandler.getFallDamageMultiplier(player);
            if (mult > 1.0f) {
                event.setDamageMultiplier(event.getDamageMultiplier() * mult);
            }
            float nutritionMult = InjuryEventHandler.getNutritionFallDamageMultiplier(player);
            if (nutritionMult < 1.0f) {
                event.setDamageMultiplier(event.getDamageMultiplier() * nutritionMult);
            }
        }
    }

    @SubscribeEvent
    public static void onLivingDamage(LivingDamageEvent event) {
        InjuryEventHandler.onLivingDamage(event.getEntity(), event.getSource(), event.getAmount());
    }

    @SubscribeEvent
    public static void onLivingHeal(LivingHealEvent event) {
        if (event.getEntity() instanceof Player player) {
            if (InjuryEventHandler.shouldCancelNaturalRegen(player, event.getAmount())
                    || PhysiologyEventHandler.shouldCancelNaturalRegen(player, event.getAmount())) {
                event.setCanceled(true);
            }
        }
    }

    @SubscribeEvent
    public static void onLivingDeath(LivingDeathEvent event) {
        if (event.getEntity() instanceof Player player) {
            ConsumptionCoordinator.INSTANCE.resetAfterDeath(player);
            UUID playerId = player.getUUID();
            WAS_SLEEPING.remove(playerId);
            CONSECUTIVE_SLEEP_TICKS.remove(playerId);
            PREV_POS.remove(playerId);
            PREV_WALK_DIST.remove(playerId);

            if (ServerConfig.ENABLE_INJURY.get()) {
                InjuryEventHandler.onPlayerDeath(player);
            }
            if (ServerConfig.ENABLE_PHYSIOLOGY.get()) {
                PhysiologyEventHandler.onPlayerDeath(player);
            }
        }
    }

    @SubscribeEvent
    public static void onPlayerRespawn(PlayerEvent.PlayerRespawnEvent event) {
        Player player = event.getEntity();
        ConsumptionCoordinator.INSTANCE.resetAfterDeath(player);
        UUID playerId = player.getUUID();
        WAS_SLEEPING.remove(playerId);
        CONSECUTIVE_SLEEP_TICKS.remove(playerId);
        PREV_POS.remove(playerId);
        PREV_WALK_DIST.remove(playerId);

        if (ServerConfig.ENABLE_INJURY.get()) {
            InjuryEventHandler.onPlayerRespawn(player);
        }
        if (ServerConfig.ENABLE_PHYSIOLOGY.get()) {
            PhysiologyEventHandler.onPlayerRespawn(player);
        }
        if (ServerConfig.ENABLE_TEMPERATURE.get()) {
            TemperatureEventHandler.onPlayerRespawn(player);
        }
        if (ServerConfig.ENABLE_WEIGHT.get()) {
            WeightEventHandler.onPlayerRespawn(player);
        }
    }

    @SubscribeEvent
    public static void onPlayerClone(PlayerEvent.Clone event) {
        ConsumptionCoordinator.INSTANCE.clear(event.getOriginal());
        ConsumptionCoordinator.INSTANCE.clear(event.getEntity());
        if (event.isWasDeath()) {
            Player player = event.getEntity();
            UUID playerId = player.getUUID();
            WAS_SLEEPING.remove(playerId);
            CONSECUTIVE_SLEEP_TICKS.remove(playerId);
            PREV_POS.remove(playerId);
            PREV_WALK_DIST.remove(playerId);

            if (ServerConfig.ENABLE_PHYSIOLOGY.get()) {
                PhysiologyEventHandler.onPlayerRespawn(player);
            }
            if (ServerConfig.ENABLE_TEMPERATURE.get()) {
                TemperatureEventHandler.onPlayerRespawn(player);
            }
            if (ServerConfig.ENABLE_WEIGHT.get()) {
                WeightEventHandler.onPlayerRespawn(player);
            }
        }
    }

    @SubscribeEvent
    public static void onPlayerLoggedOut(PlayerEvent.PlayerLoggedOutEvent event) {
        Player player = event.getEntity();
        ConsumptionCoordinator.INSTANCE.clear(player);
        UUID playerId = player.getUUID();
        WAS_SLEEPING.remove(playerId);
        CONSECUTIVE_SLEEP_TICKS.remove(playerId);
        PREV_POS.remove(playerId);
        PREV_WALK_DIST.remove(playerId);
        PhysiologyEventHandler.onPlayerLoggedOut(player);
        TemperatureEventHandler.onPlayerLoggedOut(player);
        WeightEventHandler.onPlayerLoggedOut(player);
    }

    @SubscribeEvent
    public static void onPlayerLoggedIn(PlayerEvent.PlayerLoggedInEvent event) {
        WeightEventHandler.onPlayerLoggedIn(event.getEntity());
        if (ServerConfig.ENABLE_PHYSIOLOGY.get()) {
            PhysiologyEventHandler.onPlayerLoggedIn(event.getEntity());
        }
    }

    @SubscribeEvent
    public static void onItemPickup(PlayerEvent.ItemPickupEvent event) {
        WeightEventHandler.onItemPickup(event.getEntity());
    }

    @SubscribeEvent
    public static void onItemToss(ItemTossEvent event) {
        WeightEventHandler.onItemToss(event.getPlayer());
    }

    @SubscribeEvent
    public static void onContainerClose(PlayerContainerEvent.Close event) {
        if (event.getEntity() instanceof Player player) {
            WeightEventHandler.onContainerClose(player);
        }
    }

    @SubscribeEvent
    public static void onEquipmentChange(LivingEquipmentChangeEvent event) {
        if (event.getEntity() instanceof Player player) {
            WeightEventHandler.onEquipmentChange(player);
        }
    }

    private static final Map<UUID, Boolean> WAS_SLEEPING = new HashMap<>();
    private static final Map<UUID, Integer> CONSECUTIVE_SLEEP_TICKS = new HashMap<>();
    private static final Map<UUID, Vec3> PREV_POS = new HashMap<>();

    @SubscribeEvent
    public static void onPlayerTick(TickEvent.PlayerTickEvent event) {
        if (event.phase != TickEvent.Phase.END) return;
        Player player = event.player;
        if (player.level().isClientSide()) return;
        ConsumptionCoordinator.INSTANCE.tick(player);
        UUID playerId = player.getUUID();

        Vec3 currentPos = player.position();
        Vec3 prevPos = PREV_POS.getOrDefault(playerId, currentPos);
        double dx = currentPos.x - prevPos.x;
        double dz = currentPos.z - prevPos.z;
        double horizontalDistSq = dx * dx + dz * dz;

        float currentWalkDist = player.walkDist;
        float prevWalkDist = PREV_WALK_DIST.getOrDefault(playerId, currentWalkDist);
        float delta = currentWalkDist - prevWalkDist;

        boolean isMoving = horizontalDistSq > 0.0004
                || Math.abs(delta) > 0.001F
                || player.getDeltaMovement().horizontalDistanceSqr() > 0.0004;
        boolean isStandingStill = !isMoving;

        boolean isCrouching = player.isCrouching();
        boolean isSleeping = player.isSleeping();

        int sleepTicks = CONSECUTIVE_SLEEP_TICKS.getOrDefault(playerId, 0);
        if (isSleeping) {
            sleepTicks++;
            CONSECUTIVE_SLEEP_TICKS.put(playerId, sleepTicks);
        }

        boolean wasSleeping = WAS_SLEEPING.getOrDefault(playerId, false);
        if (wasSleeping && !isSleeping) {
            if (ServerConfig.ENABLE_INJURY.get()) {
                InjuryEventHandler.onPlayerWakeUp(player);
            }
            if (ServerConfig.ENABLE_PHYSIOLOGY.get()) {
                PhysiologyEventHandler.onPlayerWakeUp(player, sleepTicks);
            }
            CONSECUTIVE_SLEEP_TICKS.remove(playerId);
        }
        WAS_SLEEPING.put(playerId, isSleeping);

        if (ServerConfig.ENABLE_PHYSIOLOGY.get()) {
            PhysiologyEventHandler.onPlayerTick(player, isMoving, isSleeping);
        }

        if (ServerConfig.ENABLE_TEMPERATURE.get()) {
            TemperatureEventHandler.onPlayerTick(player);
        }

        if (ServerConfig.ENABLE_WEIGHT.get()) {
            WeightEventHandler.onPlayerTick(player);
        }

        if (ServerConfig.ENABLE_INJURY.get()) {
            boolean isResting = isSleeping || (isCrouching && isStandingStill);
            boolean isSprinting = player.isSprinting();
            InjuryEventHandler.handleFractureTick(player, isResting, isStandingStill, isMoving, isSprinting, Math.max(0.0, delta));
        }

        PREV_WALK_DIST.put(playerId, currentWalkDist);
        PREV_POS.put(playerId, currentPos);
    }

    @SubscribeEvent
    public static void onItemUseStart(LivingEntityUseItemEvent.Start event) {
        if (!(event.getEntity() instanceof Player player)) return;
        if (player.level().isClientSide()) return;
        ConsumptionCoordinator.INSTANCE.startItem(player, event.getItem());
    }

    @SubscribeEvent
    public static void onItemUseStop(LivingEntityUseItemEvent.Stop event) {
        if (!(event.getEntity() instanceof Player player)) return;
        if (player.level().isClientSide()) return;
        ConsumptionCoordinator.INSTANCE.stopItem(player);
    }

    @SubscribeEvent
    public static void onItemUseFinish(LivingEntityUseItemEvent.Finish event) {
        if (!(event.getEntity() instanceof Player player)) return;
        if (player.level().isClientSide()) return;

        ConsumptionCoordinator.INSTANCE.finishItem(player, event.getItem());
    }

    @SubscribeEvent
    public static void onBreakSpeed(PlayerEvent.BreakSpeed event) {
        Player player = event.getEntity();
        PhysiologyEventHandler.recordMiningAction(player);
        float originalSpeed = event.getNewSpeed();
        float modifiedSpeed = InjuryEventHandler.modifyBreakSpeed(player, originalSpeed);
        modifiedSpeed = PhysiologyEventHandler.modifyBreakSpeed(player, modifiedSpeed);
        event.setNewSpeed(modifiedSpeed);
    }

    @SubscribeEvent
    public static void onBlockBreak(BlockEvent.BreakEvent event) {
        Player player = event.getPlayer();
        if (player.level().isClientSide()) return;
        float blockHardness = event.getState().getDestroySpeed(event.getLevel(), event.getPos());
        InjuryEventHandler.checkMiningExhaustion(player, blockHardness);
        InjuryEventHandler.checkSpasmDrop(player);
    }

    @SubscribeEvent
    public static void onAttackEntity(AttackEntityEvent event) {
        Player player = event.getEntity();
        if (player.level().isClientSide()) return;
        PhysiologyEventHandler.recordAttackAction(player);
        InjuryEventHandler.checkSpasmDrop(player);
    }

    @SubscribeEvent
    public static void onShieldBlock(ShieldBlockEvent event) {
        if (event.getEntity() instanceof Player player) {
            InteractionHand hand = player.getUsedItemHand();
            boolean isOffHand = (hand == InteractionHand.OFF_HAND);

            if (isOffHand && InjuryEventHandler.isOffhandLocked(player)) {
                event.setCanceled(true);
                return;
            } else if (!isOffHand && InjuryEventHandler.isMainArmBroken(player)) {
                event.setCanceled(true);
                return;
            }
            InjuryEventHandler.onShieldBlock(player, event.getDamageSource(), event.getBlockedDamage(), hand);
        }
    }

    @SubscribeEvent
    public static void onItemUseTick(LivingEntityUseItemEvent.Tick event) {
        if (event.getEntity() instanceof Player player) {
            if (player.getUsedItemHand() == InteractionHand.OFF_HAND && InjuryEventHandler.isOffhandLocked(player)) {
                event.setCanceled(true);
                return;
            }
        }
        if (InjuryEventHandler.handleWeaponDrawTick(event.getEntity(), event.getItem(), event.getDuration())) {
            event.setCanceled(true);
        }
    }

    @SubscribeEvent
    public static void onRightClickItem(PlayerInteractEvent.RightClickItem event) {
        Player player = event.getEntity();
        if (event.getHand() == InteractionHand.OFF_HAND) {
            if (InjuryEventHandler.isOffhandLocked(player)) {
                event.setCanceled(true);
                return;
            }
        }
        ItemStack stack = event.getItemStack();
        if (stack.is(Items.LEATHER) || stack.is(Items.STRING)) {
            if (PhysiologyEventHandler.applyEmergencyTourniquet(player, stack)) {
                event.setCancellationResult(InteractionResult.sidedSuccess(player.level().isClientSide()));
                event.setCanceled(true);
                return;
            }
        }
        InjuryEventHandler.onPlayerRightClickItem(player, event.getHand(), event.getItemStack());
    }

    @SubscribeEvent
    public static void onEntityInteract(PlayerInteractEvent.EntityInteract event) {
        if (event.getTarget() instanceof Player targetPlayer) {
            ItemStack stack = event.getItemStack();
            if (stack.is(Items.LEATHER) || stack.is(Items.STRING)) {
                if (PhysiologyEventHandler.applyEmergencyTourniquetToTarget(event.getEntity(), targetPlayer, stack)) {
                    event.setCancellationResult(InteractionResult.sidedSuccess(event.getLevel().isClientSide()));
                    event.setCanceled(true);
                }
            }
        }
    }

    @SubscribeEvent
    public static void onRightClickBlock(PlayerInteractEvent.RightClickBlock event) {
        if (event.getHand() == InteractionHand.OFF_HAND) {
            Player player = event.getEntity();
            if (InjuryEventHandler.isOffhandLocked(player)) {
                event.setCanceled(true);
            }
        }
    }
}
