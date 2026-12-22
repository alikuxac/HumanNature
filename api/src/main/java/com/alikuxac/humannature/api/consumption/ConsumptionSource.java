package com.alikuxac.humannature.api.consumption;

import net.minecraft.core.BlockPos;
import net.minecraft.resources.ResourceKey;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.level.Level;
import org.jetbrains.annotations.Nullable;

import java.util.Objects;

public record ConsumptionSource(ResourceLocation id, Kind kind, ResourceKey<Level> dimension,
                                @Nullable BlockPos position, @Nullable InteractionHand hand) {
    public enum Kind { ITEM, BLOCK }

    public ConsumptionSource {
        Objects.requireNonNull(id, "id");
        Objects.requireNonNull(kind, "kind");
        Objects.requireNonNull(dimension, "dimension");
        if (kind == Kind.BLOCK && position == null || kind == Kind.ITEM && hand == null) {
            throw new IllegalArgumentException("Block consumption needs a position; item consumption needs a hand");
        }
        if (position != null) position = position.immutable();
    }
}
