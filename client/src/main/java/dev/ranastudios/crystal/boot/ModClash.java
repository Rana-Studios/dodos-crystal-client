package dev.ranastudios.crystal.boot;

import net.fabricmc.loader.api.Version;
import net.fabricmc.loader.api.VersionParsingException;
import net.fabricmc.loader.api.metadata.ModDependency;
import net.fabricmc.loader.api.metadata.version.VersionComparisonOperator;
import net.fabricmc.loader.api.metadata.version.VersionPredicate;

import net.fabricmc.loader.api.ModContainer;

import java.util.ArrayList;
import java.util.Collection;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.function.Predicate;

/**
 * What Fabric checks before any mod runs (M9 stage 3, D-63): a mod's "depends" must all be there in
 * a version they accept, and nothing it "breaks" (or that breaks it) may be there in a version the
 * range covers. If either fails, Fabric refuses to start the game, before CC can do anything, so CC
 * checks first: before downloading a pack mod (ModSync) and before the Mods screen switches a mod on.
 * Version ranges are read with Fabric's own parser, so CC judges them exactly as Fabric does.
 */
public final class ModClash {
    /** Why a mod can't join: what the badge says. */
    public enum Kind {
        /** The other mod does its job and refuses to run with it: "Replaced by X". */
        REPLACED,
        /** "Doesn't work with X". */
        CLASH,
        /** X is there but too old: "Needs a newer X". */
        NEWER,
        /** X isn't there at all: "Needs X". */
        MISSING
    }

    /** The other mod, by its id and the name to show (a library module shows its parent's name). */
    public record Reason(Kind kind, String id, String name) {}

    /** One "depends" or "breaks" entry: a mod id and the versions it covers. */
    public record Rule(String id, Predicate<String> covers, boolean upperBound) {}

    /**
     * A mod that is, or will be, in the game: its id, the name to show, its version (null for a
     * library carried inside another jar: any range accepts it), the ids it answers to, and its rules.
     */
    public record Mod(String id, String name, String version, Set<String> answersTo, List<Rule> depends, List<Rule> breaks) {}

    private ModClash() {}

    // ------------------------------------------------------------------ rules

    /** From fabric.mod.json: {@code "id": "range"} or {@code "id": ["range", ...]} (any of them). */
    public static List<Rule> rules(Map<String, List<String>> json) {
        List<Rule> out = new ArrayList<>();
        if (json != null) {
            json.forEach((id, ranges) -> out.add(rule(id, ranges)));
        }
        return out;
    }

    public static Rule rule(String id, List<String> ranges) {
        List<VersionPredicate> preds = new ArrayList<>();
        boolean any = ranges == null || ranges.isEmpty();
        if (!any) {
            for (String r : ranges) {
                try {
                    preds.add(VersionPredicate.parse(r));
                } catch (VersionParsingException e) {
                    any |= r.equals("*");
                }
            }
        }
        boolean anyFinal = any;
        return new Rule(id, v -> anyFinal || covers(preds, v), upper(preds));
    }

    /** From a loaded mod's metadata. */
    public static Rule rule(ModDependency d) {
        Collection<VersionPredicate> preds = d.getVersionRequirements();
        return new Rule(d.getModId(), v -> {
            if (v == null) {
                return true;
            }
            try {
                return d.matches(Version.parse(v));
            } catch (VersionParsingException e) {
                return false;
            }
        }, upper(preds));
    }

    private static boolean covers(Collection<VersionPredicate> preds, String version) {
        if (version == null) {
            return true;
        }
        try {
            Version v = Version.parse(version);
            return preds.stream().anyMatch(p -> p.test(v));
        } catch (VersionParsingException e) {
            return false;
        }
    }

    /** "<x" or "<=x" only: the rule is about versions older than x. */
    private static boolean upper(Collection<VersionPredicate> preds) {
        if (preds == null || preds.isEmpty()) {
            return false;
        }
        for (VersionPredicate p : preds) {
            if (p.getTerms().isEmpty()) {
                return false;
            }
            for (var t : p.getTerms()) {
                if (t.getOperator() != VersionComparisonOperator.LESS && t.getOperator() != VersionComparisonOperator.LESS_EQUAL) {
                    return false;
                }
            }
        }
        return true;
    }

    // ------------------------------------------------------------------ mods

    /** A mod the game loaded; a library inside another jar is shown by that jar's name. */
    public static Mod of(ModContainer c) {
        var md = c.getMetadata();
        ModContainer root = c;
        while (root.getContainingMod().isPresent()) {
            root = root.getContainingMod().get();
        }
        Set<String> ids = new HashSet<>(md.getProvides());
        ids.add(md.getId());
        List<Rule> depends = new ArrayList<>();
        List<Rule> breaks = new ArrayList<>();
        for (ModDependency d : md.getDependencies()) {
            if (d.getKind() == ModDependency.Kind.DEPENDS) {
                depends.add(rule(d));
            } else if (d.getKind() == ModDependency.Kind.BREAKS) {
                breaks.add(rule(d));
            }
        }
        return new Mod(md.getId(), root.getMetadata().getName(), md.getVersion().getFriendlyString(), ids, depends, breaks);
    }

    /** A pack mod as it will be once downloaded: itself, then each library in its jar (version unknown). */
    public static List<Mod> of(ModSync.PackMod m) {
        Set<String> ids = new HashSet<>(list(m.provides()));
        ids.add(m.id());
        List<Mod> out = new ArrayList<>();
        out.add(new Mod(m.id(), m.name(), m.modVersion(), ids, rules(m.depends()), rules(m.breaks())));
        for (String n : list(m.nested())) {
            out.add(new Mod(n, m.name(), null, Set.of(n), List.of(), List.of()));
        }
        return out;
    }

    private static List<String> list(List<String> l) {
        return l == null ? List.of() : l;
    }

    /**
     * Which of {@code adding} (pack mods about to be downloaded) Fabric would refuse next to
     * {@code present} (the mods in the game) and the rest of {@code adding}. A refused mod drops
     * out and the rest are checked again, so a mod needing it is refused too. {@code pack} gives
     * the names for "Needs X" when X isn't in the game.
     */
    public static Map<String, Reason> refused(List<ModSync.PackMod> adding, List<ModSync.PackMod> pack, List<Mod> present) {
        Map<String, Reason> out = new LinkedHashMap<>();
        List<ModSync.PackMod> in = new ArrayList<>(adding);
        boolean again = true;
        while (again) {
            again = false;
            for (ModSync.PackMod m : List.copyOf(in)) {
                List<Mod> others = new ArrayList<>(present);
                for (ModSync.PackMod o : in) {
                    if (o != m) {
                        others.addAll(of(o));
                    }
                }
                Reason r = check(of(m).get(0), new HashSet<>(list(m.nested())), others, list(m.sameJob()));
                if (r != null) {
                    if (r.kind() == Kind.MISSING) {
                        String id = r.id();
                        r = new Reason(Kind.MISSING, id, pack.stream().filter(p -> p.id().equals(id)).map(ModSync.PackMod::name).findFirst().orElse(id));
                    }
                    out.put(m.id(), r);
                    in.remove(m);
                    again = true;
                }
            }
        }
        return out;
    }

    // ------------------------------------------------------------------ the check

    /**
     * Why {@code mod} can't join {@code others}, or null if Fabric would accept it. {@code carried}:
     * the ids of libraries inside its own jar (they satisfy its own needs). {@code sameJob}: mods
     * that do its job (a clash with one of them reads "Replaced by").
     */
    public static Reason check(Mod mod, Set<String> carried, Collection<Mod> others, Collection<String> sameJob) {
        // What it refuses
        for (Rule r : mod.breaks()) {
            for (Mod o : others) {
                if (o.version() != null && o.answersTo().contains(r.id()) && r.covers().test(o.version())) {
                    Kind k = sameJob.contains(o.id()) ? Kind.REPLACED : r.upperBound() ? Kind.NEWER : Kind.CLASH;
                    return new Reason(k, o.id(), o.name());
                }
            }
        }
        // What refuses it
        for (Mod o : others) {
            for (Rule r : o.breaks()) {
                if (mod.version() != null && mod.answersTo().contains(r.id()) && r.covers().test(mod.version())) {
                    return new Reason(sameJob.contains(o.id()) ? Kind.REPLACED : Kind.CLASH, o.id(), o.name());
                }
            }
        }
        // What it needs
        for (Rule r : mod.depends()) {
            if (carried.contains(r.id()) || mod.answersTo().contains(r.id())) {
                continue;
            }
            Mod wrong = null;
            boolean ok = false;
            for (Mod o : others) {
                if (o.answersTo().contains(r.id())) {
                    if (r.covers().test(o.version())) {
                        ok = true;
                        break;
                    }
                    wrong = o;
                }
            }
            if (!ok) {
                return wrong != null ? new Reason(Kind.NEWER, wrong.id(), wrong.name()) : new Reason(Kind.MISSING, r.id(), r.id());
            }
        }
        return null;
    }
}
