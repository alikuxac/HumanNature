package com.alikuxac.humannature.api.consumption;

import net.minecraft.world.entity.player.Player;
import net.minecraft.world.food.FoodProperties;
import net.minecraft.world.item.ItemStack;
import org.jetbrains.annotations.Nullable;

import java.util.Objects;

public final class ConsumptionContext {
    private final Player player;
    private final ItemStack stack;
    @Nullable private final FoodProperties food;
    private final int initialFood;
    private final float initialSaturation;
    private final ConsumptionSource source;

    public ConsumptionContext(Player player, ItemStack originalStack, @Nullable FoodProperties food,
                              int initialFood, float initialSaturation, ConsumptionSource source) {
        this.player = Objects.requireNonNull(player, "player");
        this.stack = Objects.requireNonNull(originalStack, "originalStack").copy();
        this.food = food;
        this.initialFood = initialFood;
        this.initialSaturation = initialSaturation;
        this.source = Objects.requireNonNull(source, "source");
    }

    public Player getPlayer() { return player; }
    public ItemStack getStack() { return stack.copy(); }
    public ItemStack getServing() { return stack.copyWithCount(1); }
    @Nullable public FoodProperties getFoodProperties() { return food; }
    public int getInitialFood() { return initialFood; }
    public float getInitialSaturation() { return initialSaturation; }
    public ConsumptionSource getSource() { return source; }
}
