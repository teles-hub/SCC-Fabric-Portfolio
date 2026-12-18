package de.scc.calculator.network;

import de.scc.calculator.SccServerConfig;
import net.minecraft.SharedConstants;
import net.minecraft.server.Bootstrap;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class ControllerConfigSyncTest {
    @BeforeAll
    static void bootstrap() {
        SharedConstants.tryDetectVersion();
        Bootstrap.bootStrap();
    }

    @Test
    void registryAccessorsReadServerConfig() {
        SccServerConfig config = SccServerConfig.get();
        boolean power = config.power;
        boolean security = config.security;
        int capacity = config.controllerCapacity;
        int transfer = config.controllerTransfer;
        try {
            config.power = false;
            config.security = true;
            config.controllerCapacity = 123_456;
            config.controllerTransfer = 4_321;

            assertFalse(ControllerRegistry.powerEnabled());
            assertTrue(ControllerRegistry.securityEnabled());
            assertEquals(123_456, ControllerRegistry.controllerCapacity());
            assertEquals(4_321, ControllerRegistry.controllerTransfer());

            config.power = true;
            config.security = false;
            assertTrue(ControllerRegistry.powerEnabled());
            assertFalse(ControllerRegistry.securityEnabled());
        } finally {
            config.power = power;
            config.security = security;
            config.controllerCapacity = capacity;
            config.controllerTransfer = transfer;
        }
    }

    @Test
    void registrySettersWriteServerConfig() {
        SccServerConfig config = SccServerConfig.get();
        boolean power = config.power;
        boolean security = config.security;
        int capacity = config.controllerCapacity;
        int transfer = config.controllerTransfer;
        try {
            ControllerRegistry.setPowerEnabled(false);
            ControllerRegistry.setSecurityEnabled(true);
            ControllerRegistry.setControllerCapacity(999);
            ControllerRegistry.setControllerTransfer(77);

            assertFalse(config.power);
            assertTrue(config.security);
            assertEquals(999, config.controllerCapacity);
            assertEquals(77, config.controllerTransfer);

            ControllerRegistry.setControllerCapacity(-5);
            ControllerRegistry.setControllerTransfer(-1);
            assertEquals(0, config.controllerCapacity);
            assertEquals(0, config.controllerTransfer);
        } finally {
            config.power = power;
            config.security = security;
            config.controllerCapacity = capacity;
            config.controllerTransfer = transfer;
        }
    }
}
