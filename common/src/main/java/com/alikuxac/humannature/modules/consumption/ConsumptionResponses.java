package com.alikuxac.humannature.modules.consumption;

import com.alikuxac.humannature.api.consumption.*;
import com.alikuxac.humannature.config.ServerConfig;
import com.alikuxac.humannature.init.ModItems;
import com.alikuxac.humannature.modules.physiology.PhysiologyModule;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.TreeMap;

public final class ConsumptionResponses {
    private static final Logger LOGGER = LoggerFactory.getLogger(ConsumptionResponses.class);
    private static final Map<String, ResponseEntry> RESPONSES = new TreeMap<>();
    private static final Map<String, IOvereatingPolicy> POLICIES = new TreeMap<>();
    private static volatile List<ResponseEntry> responses = List.of();
    private static volatile List<IOvereatingPolicy> policies = List.of();

    private ConsumptionResponses() { }

    public static synchronized void register(ResourceLocation id, int priority, IFoodResponseProvider provider) {
        String key = Objects.requireNonNull(id, "id").toString();
        RESPONSES.put(key, new ResponseEntry(key, priority, Objects.requireNonNull(provider, "provider")));
        updateResponses();
    }

    public static synchronized void unregister(ResourceLocation id) {
        RESPONSES.remove(Objects.requireNonNull(id, "id").toString());
        updateResponses();
    }

    private static void updateResponses() {
        responses = RESPONSES.values().stream().sorted(Comparator.comparingInt(ResponseEntry::priority)
                .reversed().thenComparing(ResponseEntry::id)).toList();
    }

    public static synchronized void registerPolicy(ResourceLocation id, IOvereatingPolicy policy) {
        POLICIES.put(Objects.requireNonNull(id, "id").toString(), Objects.requireNonNull(policy, "policy"));
        policies = List.copyOf(POLICIES.values());
    }

    public static synchronized void unregisterPolicy(ResourceLocation id) {
        POLICIES.remove(Objects.requireNonNull(id, "id").toString());
        policies = List.copyOf(POLICIES.values());
    }

    public static boolean isEnabled(ConsumptionFeature feature) {
        if (feature == null || !ServerConfig.ENABLE_PHYSIOLOGY.get()) return false;
        return switch (feature) {
            case NUTRIENTS -> ServerConfig.ENABLE_NUTRIENT_RESERVES.get();
            case DIGESTION -> PhysiologyModule.isDigestionEnabled();
            case OVEREATING -> PhysiologyModule.isOvereatingEnabled();
            case OVEREATING_EXEMPTION -> PhysiologyModule.isOvereatingEnabled() && ServerConfig.ENABLE_ADDON_OVEREATING_EXEMPTIONS.get();
            case INDIGESTION -> PhysiologyModule.isIndigestionEnabled();
            case BLOOD_RECOVERY -> PhysiologyModule.isBloodSystemEnabled();
        };
    }

    public static FoodResponse resolve(ConsumptionContext context) {
        for (ResponseEntry entry : responses) {
            try {
                FoodResponse result = entry.provider.resolve(context);
                if (result != null && Float.isFinite(result.indigestionDelta()) && result.bloodRecoveryTicks() >= 0) {
                    return new FoodResponse(Math.max(-100, Math.min(100, result.indigestionDelta())),
                            Math.min(maxBoostTicks(), result.bloodRecoveryTicks()));
                }
            } catch (RuntimeException exception) {
                LOGGER.warn("Food response provider {} failed", entry.id, exception);
            }
        }
        ItemStack stack = context.getServing();
        float indigestion = stack.is(Items.ROTTEN_FLESH) ? 45 : stack.is(Items.CHICKEN) ? 40
                : stack.is(Items.BEEF) || stack.is(Items.PORKCHOP) || stack.is(Items.MUTTON)
                || stack.is(Items.RABBIT) || stack.is(Items.POISONOUS_POTATO) ? 25
                : stack.is(Items.MILK_BUCKET) ? -100 : stack.is(Items.HONEY_BOTTLE) ? -30 : 0;
        int boost = stack.is(Items.BEEF) || stack.is(Items.COOKED_BEEF)
                || ModItems.BONE_BROTH != null && stack.is(ModItems.BONE_BROTH.get()) ? maxBoostTicks() : 0;
        return new FoodResponse(indigestion, boost);
    }

    public static boolean exemptsOvereating(ConsumptionContext context) {
        if (context.getInitialFood() < 20 || !isEnabled(ConsumptionFeature.OVEREATING_EXEMPTION)) return false;
        boolean exempt = false;
        for (IOvereatingPolicy policy : policies) {
            try {
                exempt |= policy.exempt(context);
            } catch (RuntimeException exception) {
                LOGGER.warn("Overeating policy failed", exception);
            }
        }
        return exempt;
    }

    public static int maxBoostTicks() {
        return Math.max(0, Math.min(72_000, ServerConfig.BLOOD_MEAT_BOOST_DURATION_TICKS.get()));
    }

    private record ResponseEntry(String id, int priority, IFoodResponseProvider provider) { }
}
