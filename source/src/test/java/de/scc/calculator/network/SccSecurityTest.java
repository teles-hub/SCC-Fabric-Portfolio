package de.scc.calculator.network;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;

class SccSecurityTest {
    @Test
    void parsesEveryRightAndCombination() {
        assertEquals(SccSecurity.Right.ALL, SccSecurity.parse(null));
        assertEquals(SccSecurity.Right.ALL, SccSecurity.parse("  "));
        assertEquals(SccSecurity.Right.TAKE.bit() | SccSecurity.Right.ORDER.bit(),
                SccSecurity.parse("take,ORDER"));
        assertEquals(SccSecurity.Right.PUT.bit() | SccSecurity.Right.BUILD.bit(),
                SccSecurity.parse("put;build"));
        assertEquals(SccSecurity.Right.ALL, SccSecurity.parse("unknown"));
    }

    @Test
    void showsRightsInDeclarationOrder() {
        assertEquals("all", SccSecurity.show(SccSecurity.Right.ALL));
        assertEquals("take,put,order", SccSecurity.show(
                SccSecurity.Right.TAKE.bit() | SccSecurity.Right.PUT.bit()
                        | SccSecurity.Right.ORDER.bit()));
        assertEquals("take,build", SccSecurity.show(
                SccSecurity.Right.TAKE.bit() | SccSecurity.Right.BUILD.bit()));
        assertEquals("order", SccSecurity.show(SccSecurity.Right.ORDER.bit()));
        assertEquals("none", SccSecurity.show(0));
    }

    @Test
    void rightLookupIsCaseInsensitiveAndMapsToTheAcl() {
        assertEquals(SccSecurity.Right.BUILD, SccSecurity.Right.of("Build"));
        assertNull(SccSecurity.Right.of("manage"));
        for (SccSecurity.Right right : SccSecurity.Right.values()) {
            assertEquals(right.id(), right.acl().id());
            assertEquals(right.bit(), right.acl().bit());
        }
    }
}
