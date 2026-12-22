package com.alikuxac.humannature.api.consumption;

import net.minecraft.core.BlockPos;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.food.FoodProperties;
import net.minecraft.world.item.ItemStack;
import org.jetbrains.annotations.Nullable;

public interface IConsumptionAccessor {
    boolean isEnabled(ConsumptionFeature feature);

    void registerFoodResponseProvider(ResourceLocation id, int priority, IFoodResponseProvider provider);

    void unregisterFoodResponseProvider(ResourceLocation id);

    void registerOvereatingPolicy(ResourceLocation id, IOvereatingPolicy policy);

    void unregisterOvereatingPolicy(ResourceLocation id);

    ConsumptionResult grantBloodRecoveryBoost(Player player, ResourceLocation sourceId, int durationTicks);

    ConsumptionPreparation beginBlock(Player player, ResourceLocation sourceId, BlockPos position,
                                      ItemStack serving, @Nullable FoodProperties actualFood);

    ConsumptionResult confirm(Player player, ConsumptionToken token);

    ConsumptionResult cancel(Player player, ConsumptionToken token);
}
