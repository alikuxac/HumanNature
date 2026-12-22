package com.alikuxac.humannature.modules.physiology;

import com.alikuxac.humannature.config.ServerConfig;
import net.minecraft.SharedConstants;
import net.minecraft.server.Bootstrap;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.level.Level;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.lang.reflect.Field;
import java.util.HashMap;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicLong;
import java.util.function.Supplier;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

class PhysicalExertionTest {
    private final Map<Field, Object> previousConfig = new HashMap<>();
    private final UUID playerId = UUID.randomUUID();
    private final AtomicLong gameTime = new AtomicLong();
    private ServerPlayer serverPlayer;
    private Player clientPlayer;
    private PlayerPhysiologyData data;

    @BeforeAll
    static void bootstrap() {
        SharedConstants.tryDetectVersion();
        Bootstrap.bootStrap();
    }

    @BeforeEach
    void setUp() throws ReflectiveOperationException {
        for (Field field : ServerConfig.class.getFields()) {
            if (field.getName().startsWith("ENABLE_") && field.getType() == Supplier.class) {
                previousConfig.put(field, field.get(null));
                field.set(null, (Supplier<Boolean>) () -> false);
            }
        }
        ServerConfig.ENABLE_PHYSIOLOGY = () -> true;
        ServerConfig.ENABLE_PHYSICAL_EXERTION = () -> true;

        ServerLevel serverLevel = mock(ServerLevel.class);
        when(serverLevel.getGameTime()).thenAnswer(ignored -> gameTime.get());
        serverPlayer = mock(ServerPlayer.class);
        when(serverPlayer.getUUID()).thenReturn(playerId);
        when(serverPlayer.level()).thenReturn(serverLevel);
        when(serverPlayer.onGround()).thenReturn(true);

        Level clientLevel = mock(Level.class);
        when(clientLevel.isClientSide()).thenReturn(true);
        when(clientLevel.getGameTime()).thenAnswer(ignored -> gameTime.get());
        clientPlayer = mock(Player.class);
        when(clientPlayer.getUUID()).thenReturn(playerId);
        when(clientPlayer.level()).thenReturn(clientLevel);

        data = PhysiologyModule.getOrCreatePhysiologyData(playerId);
    }

    @AfterEach
    void restore() throws IllegalAccessException {
        PhysiologyModule.clearData(playerId);
        for (var entry : previousConfig.entrySet()) {
            entry.getKey().set(null, entry.getValue());
        }
    }

    @Test
    void clientBreakSpeedQueriesCannotAddExertionOrInterruptRest() {
        data.setExertionScore(20.0f);
        data.setTicksSinceLastMining(30);
        data.setRestTicks(12);

        PhysiologyEventHandler.recordMiningAction(clientPlayer);

        assertEquals(20.0f, data.getExertionScore(), 0.0001f);
        assertEquals(30, data.getTicksSinceLastMining());
        assertEquals(12, data.getRestTicks());
        assertEquals(0, data.getContinuousMiningTicks());
    }

    @Test
    void stoppingAfterSprintRecoversDespiteClientBreakSpeedQueries() {
        when(serverPlayer.isSprinting()).thenReturn(true);
        for (int tick = 0; tick < 100; tick++) {
            gameTime.incrementAndGet();
            PhysiologyEventHandler.onPlayerTick(serverPlayer, true, false);
        }
        assertEquals(8.0f, data.getExertionScore(), 0.0001f);

        when(serverPlayer.isSprinting()).thenReturn(false);
        for (int tick = 0; tick < 100; tick++) {
            gameTime.incrementAndGet();
            PhysiologyEventHandler.recordMiningAction(clientPlayer);
            PhysiologyEventHandler.recordMiningAction(clientPlayer);
            PhysiologyEventHandler.onPlayerTick(serverPlayer, false, false);
        }

        assertEquals(0.0f, data.getExertionScore(), 0.0001f);
        assertFalse(data.isMuscleFailure());
    }

    @Test
    void serverMiningStillCostsStaminaOncePerTick() {
        PhysiologyEventHandler.recordMiningAction(serverPlayer);
        PhysiologyEventHandler.recordMiningAction(serverPlayer);
        assertEquals(0.5f, data.getExertionScore(), 0.0001f);
        assertEquals(1, data.getContinuousMiningTicks());

        gameTime.incrementAndGet();
        PhysiologyEventHandler.recordMiningAction(serverPlayer);
        assertEquals(1.0f, data.getExertionScore(), 0.0001f);
        assertEquals(2, data.getContinuousMiningTicks());
    }
}
