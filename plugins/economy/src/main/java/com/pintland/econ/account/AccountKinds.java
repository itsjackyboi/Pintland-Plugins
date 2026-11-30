package com.pintland.econ.account;

import com.pintland.econ.treasury.EconomyRecords.Kind;

import java.util.List;
import java.util.Locale;

/**
 * The one place that knows what kind of account an id is. Ids are either a town id
 * ("aleforge"), the reserve ("reserve"), or "<prefix>:<name>":
 *
 *   till:     shop tills (town- or player-owned; the owner is in AccountMeta)
 *   fx:       currency-exchange booths (Tier 3b Part 4)
 *   bank:, escrow:, insure:, company:   reserved for Tiers 4-5
 *
 * The auditor, treasury checks, API and dashboard all bucket accounts through here, so
 * adding a kind later means one new entry, not a hunt for hard-coded prefixes.
 */
public final class AccountKinds {

    public record Def(Kind kind, String prefix, String label) {
    }

    public static final String RESERVE = "reserve";

    /** Prefixed kinds, in display order. */
    public static final List<Def> PREFIXED = List.of(
            new Def(Kind.TILL, "till:", "Shop tills"),
            new Def(Kind.FX, "fx:", "Exchange booths"),
            new Def(Kind.BANK, "bank:", "Banks"),
            new Def(Kind.ESCROW, "escrow:", "Escrow"),
            new Def(Kind.INSURE, "insure:", "Insurers"),
            new Def(Kind.COMPANY, "company:", "Companies"));

    private AccountKinds() {
    }

    public static Kind of(String id) {
        if (id == null) {
            return Kind.TOWN;
        }
        if (id.equals(RESERVE)) {
            return Kind.RESERVE;
        }
        for (Def d : PREFIXED) {
            if (id.startsWith(d.prefix())) {
                return d.kind();
            }
        }
        return Kind.TOWN;
    }

    /** True for accounts that exist only as database rows (everything but towns, which come from config). */
    public static boolean isDbOnly(String id) {
        return of(id) != Kind.TOWN;
    }

    public static String prefix(Kind kind) {
        for (Def d : PREFIXED) {
            if (d.kind() == kind) {
                return d.prefix();
            }
        }
        throw new IllegalArgumentException(kind + " has no prefix");
    }

    public static String id(Kind kind, String name) {
        return kind == Kind.RESERVE ? RESERVE : prefix(kind) + name.toLowerCase(Locale.ROOT);
    }

    /** The part after the prefix ("till:aleforge_lane" -> "aleforge_lane"). */
    public static String name(String id) {
        int i = id.indexOf(':');
        return i < 0 ? id : id.substring(i + 1);
    }

    public static String label(Kind kind) {
        return switch (kind) {
            case TOWN -> "Town treasuries";
            case RESERVE -> "Isles Reserve";
            default -> PREFIXED.stream().filter(d -> d.kind() == kind).map(Def::label).findFirst().orElse(kind.name());
        };
    }
}
