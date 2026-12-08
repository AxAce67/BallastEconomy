package sh.aki.ballast.core.land;

import java.util.EnumMap;
import java.util.EnumSet;
import java.util.HashMap;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

/**
 * A piece of land. Immutable: a change makes a new claim. {@code owner} is null for a server-run area, which
 * nobody pays for and only admins manage.
 *
 * @param flags what members and visitors may do (owners and managers may do everything)
 * @param people players with a role other than visitor, including banned ones
 * @param paidUntil when the tax runs out (millis)
 */
public record Claim(long id, UUID owner, String ownerName, String name, String server, Box box,
        Map<Role, Set<Flag>> flags, Set<Option> options, Map<UUID, Role> people, long paidUntil, long created) {

    public Claim {
        EnumMap<Role, Set<Flag>> f = new EnumMap<>(Role.class);
        for (Role r : new Role[] {Role.MEMBER, Role.VISITOR}) {
            Set<Flag> given = flags.get(r);
            f.put(r, given == null || given.isEmpty() ? EnumSet.noneOf(Flag.class) : EnumSet.copyOf(given));
        }
        flags = Map.copyOf(f);
        options = options.isEmpty() ? Set.of() : Set.copyOf(EnumSet.copyOf(options));
        people = Map.copyOf(people);
    }

    /** What members and visitors may do on new land unless the server says otherwise. */
    public static Map<Role, Set<Flag>> defaultFlags() {
        return Map.of(Role.MEMBER, EnumSet.of(Flag.BUILD, Flag.CONTAINERS, Flag.DOORS, Flag.REDSTONE, Flag.USE,
                Flag.ANIMALS, Flag.VEHICLES, Flag.ENTER), Role.VISITOR, EnumSet.of(Flag.ENTER));
    }

    public boolean serverRun() {
        return owner == null;
    }

    public Role role(UUID player) {
        if (player.equals(owner)) {
            return Role.OWNER;
        }
        return people.getOrDefault(player, Role.VISITOR);
    }

    public boolean allows(UUID player, Flag flag) {
        return switch (role(player)) {
            case OWNER, MANAGER -> true;
            case BANNED -> false;
            case MEMBER, VISITOR -> flags.get(role(player)).contains(flag);
        };
    }

    public boolean has(Option option) {
        return options.contains(option);
    }

    /** Can this player change who may do what (owners and managers). */
    public boolean manages(UUID player) {
        Role r = role(player);
        return r == Role.OWNER || r == Role.MANAGER;
    }

    public Claim withBox(Box b) {
        return new Claim(id, owner, ownerName, name, server, b, flags, options, people, paidUntil, created);
    }

    public Claim withName(String n) {
        return new Claim(id, owner, ownerName, n, server, box, flags, options, people, paidUntil, created);
    }

    public Claim withFlag(Role role, Flag flag, boolean on) {
        Map<Role, Set<Flag>> f = new EnumMap<>(flags);
        Set<Flag> set = EnumSet.noneOf(Flag.class);
        set.addAll(f.get(role));
        if (on) {
            set.add(flag);
        } else {
            set.remove(flag);
        }
        f.put(role, set);
        return new Claim(id, owner, ownerName, name, server, box, f, options, people, paidUntil, created);
    }

    public Claim withOption(Option option, boolean on) {
        Set<Option> o = EnumSet.noneOf(Option.class);
        o.addAll(options);
        if (on) {
            o.add(option);
        } else {
            o.remove(option);
        }
        return new Claim(id, owner, ownerName, name, server, box, flags, o, people, paidUntil, created);
    }

    /** With this player given a role; VISITOR removes them from the list. */
    public Claim withRole(UUID player, Role role) {
        Map<UUID, Role> p = new HashMap<>(people);
        if (role == Role.VISITOR) {
            p.remove(player);
        } else {
            p.put(player, role);
        }
        return new Claim(id, owner, ownerName, name, server, box, flags, options, p, paidUntil, created);
    }

    public Claim withPaidUntil(long until) {
        return new Claim(id, owner, ownerName, name, server, box, flags, options, people, until, created);
    }

    public Claim withId(long newId) {
        return new Claim(newId, owner, ownerName, name, server, box, flags, options, people, paidUntil, created);
    }
}
