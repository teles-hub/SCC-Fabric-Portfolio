package de.scc.calculator.network;

import org.junit.jupiter.api.Test;

import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class SecurityTerminalAclTest {
    private static final UUID OWNER = UUID.fromString("00000000-0000-0000-0000-000000000001");
    private static final UUID OTHER = UUID.fromString("00000000-0000-0000-0000-000000000002");

    @Test
    void ownerAlwaysHasEveryRight() {
        SecurityTerminalAcl acl = new SecurityTerminalAcl();
        acl.claim(OWNER, "owner");
        for (SecurityTerminalAcl.Right right : SecurityTerminalAcl.Right.values()) {
            assertTrue(acl.may(OWNER, "owner", right, null));
        }
    }

    @Test
    void strangerHasNoRightsUntilTrusted() {
        SecurityTerminalAcl acl = new SecurityTerminalAcl();
        acl.claim(OWNER, "owner");
        assertFalse(acl.may(OTHER, "other", SecurityTerminalAcl.Right.BUILD, null));
        assertFalse(acl.may(null, "other", SecurityTerminalAcl.Right.BUILD, null));

        acl.addTrusted(OTHER, "other", SecurityTerminalAcl.Right.BUILD.bit());
        assertTrue(acl.may(OTHER, "other", SecurityTerminalAcl.Right.BUILD, null));
        assertFalse(acl.may(OTHER, "other", SecurityTerminalAcl.Right.TAKE, null));

        acl.toggleTrustedRight(OTHER, SecurityTerminalAcl.Right.TAKE);
        assertTrue(acl.may(OTHER, "other", SecurityTerminalAcl.Right.TAKE, null));
        assertTrue(acl.may(OTHER, "other", SecurityTerminalAcl.Right.BUILD, null));
        assertEquals(SecurityTerminalAcl.Right.TAKE.bit() | SecurityTerminalAcl.Right.BUILD.bit(),
                acl.trusted().get(0).bits());

        acl.removeTrusted(OTHER);
        assertFalse(acl.may(OTHER, "other", SecurityTerminalAcl.Right.BUILD, null));
    }

    @Test
    void aclToggleDisablesRights() {
        SecurityTerminalAcl acl = new SecurityTerminalAcl();
        acl.claim(OWNER, "owner");
        for (SecurityTerminalAcl.Right right : SecurityTerminalAcl.Right.values()) {
            assertFalse(acl.may(OTHER, "other", right, null));
        }
        acl.setEnabled(false);
        for (SecurityTerminalAcl.Right right : SecurityTerminalAcl.Right.values()) {
            assertTrue(acl.may(OTHER, "other", right, null));
        }
    }

    @Test
    void eachRightIsGrantedIndependently() {
        for (SecurityTerminalAcl.Right granted : SecurityTerminalAcl.Right.values()) {
            SecurityTerminalAcl acl = new SecurityTerminalAcl();
            acl.claim(OWNER, "owner");
            acl.addTrusted(OTHER, "other", granted.bit());
            for (SecurityTerminalAcl.Right right : SecurityTerminalAcl.Right.values()) {
                assertEquals(right == granted, acl.may(OTHER, "other", right, null),
                        "granted " + granted + ", asked " + right);
            }
        }
    }

    @Test
    void saveLoadRoundTripKeepsOwnerAndTrustedBits() {
        SecurityTerminalAcl acl = new SecurityTerminalAcl();
        acl.claim(OWNER, "owner");
        acl.addTrusted(OTHER, "other", SecurityTerminalAcl.Right.ORDER.bit());

        SecurityTerminalAcl restored = new SecurityTerminalAcl();
        restored.load(acl.save());

        assertEquals(OWNER, restored.owner());
        assertEquals("owner", restored.ownerName());
        assertTrue(restored.may(OTHER, "other", SecurityTerminalAcl.Right.ORDER, null));
        assertFalse(restored.may(OTHER, "other", SecurityTerminalAcl.Right.BUILD, null));
    }
}
