package com.alikuxac.humannature.api.consumption;

import org.jetbrains.annotations.Nullable;

@FunctionalInterface
public interface IFoodResponseProvider {
    @Nullable FoodResponse resolve(ConsumptionContext context);
}
