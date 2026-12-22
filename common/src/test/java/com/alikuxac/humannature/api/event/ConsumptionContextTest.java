package com.alikuxac.humannature.api.event;

import com.alikuxac.humannature.api.consumption.ConsumptionContext;
import com.alikuxac.humannature.api.consumption.ConsumptionSource;
import com.alikuxac.humannature.api.nutrition.NutritionValues;
import com.alikuxac.humannature.config.ServerConfig;
import com.alikuxac.humannature.modules.physiology.PhysiologyEventHandler;
import com.alikuxac.humannature.modules.physiology.PhysiologyModule;
import net.minecraft.SharedConstants;
import net.minecraft.core.BlockPos;
import net.minecraft.core.component.DataComponents;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.Bootstrap;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.Level;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

class ConsumptionContextTest {
    @BeforeAll
    static void bootstrap() {
        SharedConstants.tryDetectVersion();
        Bootstrap.bootStrap();
    }

    @Test
    void consumedIdentitySurvivesLastItemAndListenerMutations() {
        Player player = mock(Player.class);
        ItemStack stack = new ItemStack(Items.MUSHROOM_STEW, 3);
        stack.set(DataComponents.CUSTOM_NAME, Component.literal("Lunch"));
        var position = new BlockPos.MutableBlockPos(1, 2, 3);
        var source = new ConsumptionSource(ResourceLocation.parse("example:pie"),
                ConsumptionSource.Kind.BLOCK, Level.OVERWORLD, position, null);
        var context = new ConsumptionContext(player, stack, stack.get(DataComponents.FOOD), 12, 2.0f, source);
        stack.setCount(0);
        position.set(8, 9, 10);
        context.getStack().setCount(0);
        context.getServing().set(DataComponents.CUSTOM_NAME, Component.literal("Changed"));

        assertTrue(context.getStack().is(Items.MUSHROOM_STEW));
        assertEquals(3, context.getStack().getCount());
        assertEquals(1, context.getServing().getCount());
        assertEquals("Lunch", context.getServing().getHoverName().getString());
        assertEquals(new BlockPos(1, 2, 3), context.getSource().position());
        assertEquals(12, context.getInitialFood());
        assertEquals(2.0f, context.getInitialSaturation());
    }

    @Test
    void nutritionEventCarriesConfirmedContextWithoutChangingLegacyStackContract() {
        Player player = mock(Player.class);
        ItemStack stack = new ItemStack(Items.HONEY_BOTTLE, 2);
        var source = new ConsumptionSource(ResourceLocation.parse("humannature:item_use"),
                ConsumptionSource.Kind.ITEM, Level.OVERWORLD, null, InteractionHand.OFF_HAND);
        var context = new ConsumptionContext(player, stack, stack.get(DataComponents.FOOD), 9, 1.0f, source);
        var values = new NutritionValues(1, 2, 3);
        var event = new NutritionConsumptionEvent(context, values);
        event.getStack().setCount(0);

        assertSame(context, event.getContext().orElseThrow());
        assertSame(player, event.getPlayer());
        assertEquals(2, event.getStack().getCount());
        assertEquals(values, event.getValues());
        assertTrue(new NutritionConsumptionEvent(player, stack, values).getContext().isEmpty());
    }

    @ParameterizedTest
    @ValueSource(booleans = {false, true})
    void disabledParentOrCalciumCannotCreateOsteogenesis(boolean physiologyEnabled) {
        var previousParent = ServerConfig.ENABLE_PHYSIOLOGY;
        var previousCalcium = ServerConfig.ENABLE_CALCIUM_HEALING;
        Player player = mock(Player.class);
        UUID id = UUID.randomUUID();
        when(player.getUUID()).thenReturn(id);
        ServerConfig.ENABLE_PHYSIOLOGY = () -> physiologyEnabled;
        ServerConfig.ENABLE_CALCIUM_HEALING = () -> !physiologyEnabled;
        try {
            PhysiologyEventHandler.triggerOsteogenesis(player);
            assertFalse(PhysiologyModule.hasCalciumBuff(id));
        } finally {
            PhysiologyModule.clearData(id);
            ServerConfig.ENABLE_PHYSIOLOGY = previousParent;
            ServerConfig.ENABLE_CALCIUM_HEALING = previousCalcium;
        }
    }
}
