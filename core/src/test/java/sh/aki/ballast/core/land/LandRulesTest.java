package sh.aki.ballast.core.land;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.Map;
import java.util.Set;
import java.util.UUID;
import org.junit.jupiter.api.Test;

class LandRulesTest {

    private static final UUID OWNER = UUID.randomUUID();
    private static final UUID FRIEND = UUID.randomUUID();
    private static final UUID STRANGER = UUID.randomUUID();

    private static Claim claim(long id, Box box) {
        return new Claim(id, OWNER, "o", "home", "s", box, Claim.defaultFlags(), Set.of(), Map.of(), 0, 0);
    }

    @Test
    void boxesAreWholeBlocksFromEitherCorner() {
        Box b = Box.of("w", 10, -5, -3, 4);
        assertEquals(new Box("w", -3, -5, 10, 4), b);
        assertEquals(14 * 10, b.area());
        assertTrue(b.contains("w", -3, 4));
        assertFalse(b.contains("w", 11, 0));
        assertFalse(b.contains("nether", 0, 0));
        Box next = Box.of("w", 11, 0, 20, 0);
        assertFalse(b.near(next, 0));
        assertTrue(b.near(next, 1));
        assertFalse(b.near(Box.of("w", 14, 0, 20, 0), 3));
        assertTrue(b.near(Box.of("w", 14, 0, 20, 0), 4));
    }

    @Test
    void rolesDecideWhatPlayersMayDo() {
        Claim c = claim(1, Box.of("w", 0, 0, 9, 9)).withRole(FRIEND, Role.MEMBER);
        assertTrue(c.allows(OWNER, Flag.BUILD));
        assertTrue(c.allows(FRIEND, Flag.CONTAINERS));
        assertFalse(c.allows(STRANGER, Flag.BUILD));
        assertTrue(c.allows(STRANGER, Flag.ENTER));
        Claim closed = c.withFlag(Role.VISITOR, Flag.ENTER, false).withFlag(Role.VISITOR, Flag.DOORS, true);
        assertFalse(closed.allows(STRANGER, Flag.ENTER));
        assertTrue(closed.allows(STRANGER, Flag.DOORS));
        Claim banned = c.withRole(STRANGER, Role.BANNED);
        assertFalse(banned.allows(STRANGER, Flag.ENTER));
        assertTrue(c.withRole(FRIEND, Role.MANAGER).manages(FRIEND));
        assertFalse(c.manages(FRIEND));
        assertEquals(Role.VISITOR, c.withRole(FRIEND, Role.VISITOR).role(FRIEND));
        assertTrue(c.withOption(Option.PVP, true).has(Option.PVP));
        assertFalse(c.withOption(Option.PVP, true).withOption(Option.PVP, false).has(Option.PVP));
    }

    @Test
    void theIndexFindsLandAcrossChunkEdges() {
        ClaimIndex index = new ClaimIndex();
        Claim a = claim(1, Box.of("w", -20, -20, 20, 5));
        Claim b = claim(2, Box.of("w", 30, 0, 31, 100));
        index.put(a);
        index.put(b);
        assertEquals(a, index.at("w", -20, 5));
        assertEquals(a, index.at("w", 0, 0));
        assertNull(index.at("w", 21, 0));
        assertNull(index.at("other", 0, 0));
        assertEquals(b, index.at("w", 31, 99));
        assertEquals(1, index.near(Box.of("w", 25, 0, 26, 0), 4).size());
        assertEquals(2, index.near(Box.of("w", 25, 0, 26, 0), 5).size());
        index.put(a.withBox(Box.of("w", 100, 100, 101, 101)));
        assertNull(index.at("w", 0, 0));
        assertEquals(1, index.at("w", 100, 101).id());
        index.remove(1);
        assertNull(index.at("w", 100, 101));
        assertEquals(1, index.all().size());
    }

    @Test
    void pricesComeFromTheTargets() {
        // Standard 32×32 land costs 5 hours at 1000 an hour; its tax is 1 hour a week.
        LandPricing p = new LandPricing(1000, 1024, 5, 1, 0.25);
        assertEquals(5000, p.price(1024));
        assertEquals(2500, p.price(512));
        assertEquals(143, p.dailyTax(1024, 1));
        assertEquals(179, p.dailyTax(1024, 2));
        assertEquals(1, p.dailyTax(1, 1));
    }

    @Test
    void flagsSurviveTheirTextForm() {
        Claim c = claim(1, Box.of("w", 0, 0, 1, 1)).withFlag(Role.MEMBER, Flag.BUILD, false);
        assertEquals(c.flags(), LandStore.decodeFlags(LandStore.encodeFlags(c.flags())));
        assertEquals(Set.of(Option.FIRE, Option.PVP), LandStore.decodeOptions(LandStore.encodeOptions(
                Set.of(Option.PVP, Option.FIRE))));
        assertEquals(Set.of(), LandStore.decodeOptions(""));
        assertEquals(Set.of(Flag.ENTER), LandStore.decodeFlags("VISITOR=ENTER,FLY;MEMBER=").get(Role.VISITOR));
    }
}
