package com.alikuxac.humannature.api.consumption;

public record FoodResponse(float indigestionDelta, int bloodRecoveryTicks) {
    public static final FoodResponse NONE = new FoodResponse(0, 0);
}
