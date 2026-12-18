package com.securedoc.platform.domain.kinds;

import com.securedoc.platform.domain.business.RedactionCatalog.DetectionMethod;
import com.securedoc.platform.domain.business.RedactionStyle;
import com.securedoc.platform.domain.finding.EntityType;

import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.io.Reader;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.Properties;
import java.util.Set;
import java.util.regex.Pattern;

/**
 * Task 0317 (owner 9 Dec 16:11, design {@code docs/work/0317-design.md}): the kinds list, shipped as data in
 * {@value #RESOURCE}. Every fact about one kind (shapes, finders and proof checks by name, whose it is, its default and
 * suggested setting, its styles, the presets it belongs to, its date orders per country) is one block of keys there,
 * so a new kind or country is new entries, not code. The list carries a version, written where a redaction is recorded.
 *
 * <p>Read strictly: a missing or unknown key, a value outside its set, a shape outside {@link ShapeNotation} or a
 * preset no kind names refuses the whole list (fail closed). Finder and proof names are checked against the plug-ins
 * the code holds by the application at startup.</p>
 */
public final class KindsList {

    public static final String RESOURCE = "detection/kinds/kinds.properties";

    /** The kinds-list switch (task 0317). */
    public static final String SWITCH = "securedoc.detection.kinds-list.enabled";

    /**
     * Task 0334 (design chat 11 Dec 23:35, owner 9 Dec 16:14): the switch is on unless an install sets it off, so a new
     * entity starts from the list's suggested settings (the owner's list). The one place this default is written: every
     * reader of the switch uses {@code "${" + SWITCH + ":" + ON_UNLESS_SET + "}"} or this value.
     */
    public static final String ON_UNLESS_SET = "true";

    /** Whose a value is, where that matters (design §8: the case's people slot fills it later). */
    public enum Whose { PERSON, COMPANY, EITHER }

    /** The order of a date's parts in one country. */
    public enum DateOrder { MDY, DMY, YMD }

    /**
     * One kind.
     *
     * @param key         the stored kind name (findings, settings); never renamed
     * @param onByDefault a new entity's setting today (the list's switch off)
     * @param suggested   the suggested setting, on at install (owner 9 Dec 16:14; the list's switch on)
     * @param styles      the styles allowed, the first the default
     * @param dates       per country (or {@code MRZ}), the date orders a written date may have
     * @param pageWords   task 0317: language-pack lists one of whose phrases the page must hold for a value to be this
     *                    kind (a card expiry only on a page naming a card number); empty: no such need
     * @param notOnPage   task 0317: language-pack lists none of whose phrases the page may hold (an ID card's title)
     */
    public record Kind(String key, String name, String group, DetectionMethod detection, List<String> finders,
                       List<String> proofs, List<String> shapes, Whose whose, boolean onByDefault, boolean suggested,
                       boolean locked, List<RedactionStyle> styles, List<String> presets,
                       Map<String, List<DateOrder>> dates, List<String> pageWords, List<String> notOnPage) {

        /** The kind's own enum constant, or empty for a kind that exists as data only. */
        public Optional<EntityType> builtIn() {
            return Arrays.stream(EntityType.values()).filter(t -> t.name().equals(key)).findFirst();
        }

        /** The date orders a date of this kind may have in a country; every order the kind lists when none is named. */
        public List<DateOrder> dateOrders(String country) {
            List<DateOrder> orders = dates.get(country == null ? "" : country.toUpperCase(Locale.ROOT));
            if (orders != null) return orders;
            List<DateOrder> all = new ArrayList<>();
            dates.values().forEach(list -> list.stream().filter(o -> !all.contains(o)).forEach(all::add));
            return List.copyOf(all);
        }
    }

    /** A preset (a regulation pack, task 0062): a named set of kinds an entity switches on together. */
    public record Preset(String key, String name, String covers, String notCovered, List<String> kinds,
                         List<String> suggestedKinds, boolean secondCheck, boolean suggestsDocumentContext) {
    }

    private static final Pattern KEY = Pattern.compile("[A-Z][A-Z0-9_]{1,49}");
    private static final Pattern PLUG_IN = Pattern.compile("[a-z][a-z0-9-]{1,39}");
    private static final Pattern COUNTRY = Pattern.compile("[A-Z]{2}|MRZ");
    private static final Set<String> GROUPS = Set.of("identity", "financial", "card", "contact", "health", "picture",
            "person");
    private static final Set<String> KIND_FIELDS = Set.of("name", "group", "detection", "finders", "proof", "shapes",
            "whose", "default", "suggested", "locked", "styles", "presets", "dates", "page-words", "not-on-page");
    private static final Set<String> PRESET_FIELDS = Set.of("name", "covers", "not-covered", "suggested-kinds",
            "second-check", "suggests-document-context");
    /** Never a kind of the list: a tenant's own (CUSTOM) and the unread-page marker are not redaction kinds. */
    private static final Set<String> NOT_KINDS = Set.of(EntityType.CUSTOM.name(), EntityType.UNREAD_PAGE.name());

    private static volatile KindsList builtIn;

    /** The list's key naming the numbers whose labels are kept with no kind ({@link #labelsOfNoKind}). */
    private static final String LABELS_OF_NO_KIND = "labels-of-no-kind";

    private final String version;
    private final Map<String, Kind> kinds;
    private final Map<String, Preset> presets;
    private final Set<String> labelsOfNoKind;

    /** The properties the list was read from, so a plug-in can be added to them ({@link #withPlugIn}). */
    private Properties source;

    private static final Pattern PLUGIN_VERSION = Pattern.compile("[a-z0-9][a-z0-9.\\-]{0,11}");

    private KindsList(String version, Map<String, Kind> kinds, Map<String, Preset> presets,
                      Set<String> labelsOfNoKind) {
        this.version = version;
        this.kinds = Collections.unmodifiableMap(kinds);
        this.presets = Collections.unmodifiableMap(presets);
        this.labelsOfNoKind = Set.copyOf(labelsOfNoKind);
    }

    /** The list shipped with this release, read once. */
    public static KindsList builtIn() {
        KindsList list = builtIn;
        if (list == null) {
            synchronized (KindsList.class) {
                list = builtIn;
                if (list == null) {
                    list = fromResource(RESOURCE);
                    builtIn = list;
                }
            }
        }
        return list;
    }

    /** A list from a class-path resource (the shipped one, or a test's). */
    public static KindsList fromResource(String resource) {
        try (InputStream in = KindsList.class.getClassLoader().getResourceAsStream(resource)) {
            if (in == null) throw new IllegalStateException("Kinds list " + resource + " is missing");
            return read(new InputStreamReader(in, StandardCharsets.UTF_8));
        } catch (IOException e) {
            throw new UncheckedIOException("Kinds list " + resource + " cannot be read", e);
        }
    }

    public static KindsList read(Reader reader) throws IOException {
        Properties p = new Properties();
        p.load(reader);
        return read(p);
    }

    public static KindsList read(Properties p) {
        String version = required(p, "list.version");
        List<String> kindOrder = list(required(p, "kinds.order"));
        List<String> presetOrder = list(p.getProperty("presets.order", ""));
        checkStrayKeys(p, kindOrder, presetOrder);

        Map<String, Preset> presets = new LinkedHashMap<>();
        Map<String, List<String>> presetKinds = new LinkedHashMap<>();
        presetOrder.forEach(key -> presetKinds.put(key, new ArrayList<>()));

        Map<String, Kind> kinds = new LinkedHashMap<>();
        for (String key : kindOrder) {
            if (!KEY.matcher(key).matches()) throw refused("kind key " + key + " is not 2-50 capitals, digits or _");
            if (NOT_KINDS.contains(key)) throw refused(key + " is not a redaction kind");
            if (kinds.containsKey(key)) throw refused("kind " + key + " is listed twice");
            Kind kind = kind(p, key);
            for (String preset : kind.presets()) {
                List<String> members = presetKinds.get(preset);
                if (members == null) throw refused("kind " + key + " names preset " + preset + ", which is not listed");
                members.add(key);
            }
            kinds.put(key, kind);
        }
        for (String key : presetOrder) {
            String prefix = "preset." + key + ".";
            List<String> suggested = list(p.getProperty(prefix + "suggested-kinds", ""));
            for (String kind : suggested) {
                if (!kinds.containsKey(kind)) throw refused("preset " + key + " suggests " + kind + ", not a kind");
            }
            if (presetKinds.get(key).isEmpty()) throw refused("preset " + key + " has no kinds");
            presets.put(key, new Preset(key, required(p, prefix + "name"), required(p, prefix + "covers"),
                    required(p, prefix + "not-covered"), List.copyOf(presetKinds.get(key)), suggested,
                    flag(p, prefix + "second-check", false), flag(p, prefix + "suggests-document-context", false)));
        }
        Set<String> labelsOfNoKind = new java.util.LinkedHashSet<>(list(p.getProperty(LABELS_OF_NO_KIND, "")));
        for (String key : labelsOfNoKind) {
            if (!KEY.matcher(key).matches()) throw refused("label key " + key + " is not 2-50 capitals, digits or _");
            if (kinds.containsKey(key)) throw refused(key + " is a kind, so its labels are not of no kind");
        }
        KindsList read = new KindsList(version, kinds, presets, labelsOfNoKind);
        read.source = new Properties();
        read.source.putAll(p);
        return read;
    }

    /**
     * Task 0317 (plug-in): this list with the kinds of a plug-in added, as data only. The plug-in names its kinds in
     * {@code plugin.kinds} and its version in {@code plugin.version} (lower case, up to 12 characters); every other key is
     * {@code kind.<one of its kinds>.<field>}, read as the list's own. A plug-in only adds: a kind the list has, a kind
     * with a code constant, a preset or any other key is refused (fail closed). The list's version becomes
     * {@code <version>+<plug-in version>}, so a case names the list that searched it.
     */
    public KindsList withPlugIn(Properties plugIn) {
        List<String> added = list(required(plugIn, "plugin.kinds"));
        String pluginVersion = required(plugIn, "plugin.version");
        if (!PLUGIN_VERSION.matcher(pluginVersion).matches()) throw refused("plug-in version " + pluginVersion);
        if (added.isEmpty()) throw refused("plug-in adds no kind");
        for (String key : added) {
            if (kinds.containsKey(key)) throw refused("plug-in kind " + key + " is already in the list");
            if (Arrays.stream(EntityType.values()).anyMatch(t -> t.name().equals(key))) {
                throw refused("plug-in kind " + key + " is a built-in kind");
            }
        }
        for (String name : plugIn.stringPropertyNames()) {
            if (name.equals("plugin.kinds") || name.equals("plugin.version")) continue;
            boolean own = added.stream().anyMatch(key -> name.startsWith("kind." + key + "."));
            if (!own) throw refused("plug-in key " + name + " is not one of its own kinds");
        }
        Properties p = new Properties();
        p.putAll(source);
        p.setProperty("kinds.order", source.getProperty("kinds.order") + "|" + String.join("|", added));
        p.setProperty("list.version", version + "+" + pluginVersion);
        for (String name : plugIn.stringPropertyNames()) {
            if (name.startsWith("kind.")) p.setProperty(name, plugIn.getProperty(name));
        }
        return read(p);
    }

    /** A plug-in from a class-path resource. */
    public KindsList withPlugIn(String resource) {
        try (InputStream in = KindsList.class.getClassLoader().getResourceAsStream(resource)) {
            if (in == null) throw new IllegalStateException("Kinds list plug-in " + resource + " is missing");
            Properties p = new Properties();
            p.load(new InputStreamReader(in, StandardCharsets.UTF_8));
            return withPlugIn(p);
        } catch (IOException e) {
            throw new UncheckedIOException("Kinds list plug-in " + resource + " cannot be read", e);
        }
    }

    public String version() {
        return version;
    }

    /** Every kind, in the order the screens list them. */
    public List<Kind> kinds() {
        return List.copyOf(kinds.values());
    }

    public Optional<Kind> kind(String key) {
        return Optional.ofNullable(kinds.get(key));
    }

    /**
     * Numbers that are no kind (never found or covered as such) whose labels, in the language pack, still say that a
     * value beside them is not another kind's: a routing number's label beside nine digits is no SSN label.
     */
    public Set<String> labelsOfNoKind() {
        return labelsOfNoKind;
    }

    /** Every preset, in the order the screens list them. */
    public List<Preset> presets() {
        return List.copyOf(presets.values());
    }

    public Optional<Preset> preset(String key) {
        return Optional.ofNullable(presets.get(key));
    }

    private static Kind kind(Properties p, String key) {
        String prefix = "kind." + key + ".";
        String group = required(p, prefix + "group");
        if (!GROUPS.contains(group)) throw refused("kind " + key + " has group " + group + ", not one of " + GROUPS);
        DetectionMethod detection = detection(key, required(p, prefix + "detection"));
        List<String> finders = plugIns(key, "finders", required(p, prefix + "finders"));
        List<String> proofs = plugIns(key, "proof", required(p, prefix + "proof"));
        List<String> shapes = list(p.getProperty(prefix + "shapes", ""));
        for (String shape : shapes) {
            try {
                ShapeNotation.compile(shape);
            } catch (IllegalArgumentException e) {
                throw refused("kind " + key + ": " + e.getMessage());
            }
        }
        Whose whose = choice(key, "whose", required(p, prefix + "whose"), Whose.class);
        boolean onByDefault = onOff(key, "default", required(p, prefix + "default"));
        boolean suggested = onOff(key, "suggested", required(p, prefix + "suggested"));
        boolean locked = flag(p, prefix + "locked", null);
        List<RedactionStyle> styles = styles(key, required(p, prefix + "styles"));
        if (locked && (!onByDefault || !suggested || !styles.equals(List.of(RedactionStyle.REMOVE_FULLY)))) {
            throw refused("locked kind " + key + " must be on, suggested on and removed in full only");
        }
        List<String> presets = list(p.getProperty(prefix + "presets", ""));
        return new Kind(key, required(p, prefix + "name"), group, detection, finders, proofs, List.copyOf(shapes),
                whose, onByDefault, suggested, locked, styles, List.copyOf(presets), dates(key, p.getProperty(prefix
                        + "dates", "")), list(p.getProperty(prefix + "page-words", "")),
                list(p.getProperty(prefix + "not-on-page", "")));
    }

    private static void checkStrayKeys(Properties p, List<String> kindOrder, List<String> presetOrder) {
        Set<String> kinds = new HashSet<>(kindOrder);
        Set<String> presets = new HashSet<>(presetOrder);
        for (String name : p.stringPropertyNames()) {
            if (name.equals("list.version") || name.equals("kinds.order") || name.equals("presets.order")
                    || name.equals(LABELS_OF_NO_KIND)) continue;
            String[] parts = name.split("\\.", -1);
            boolean known = parts.length == 3
                    && ((parts[0].equals("kind") && kinds.contains(parts[1]) && KIND_FIELDS.contains(parts[2]))
                    || (parts[0].equals("preset") && presets.contains(parts[1]) && PRESET_FIELDS.contains(parts[2])));
            if (!known) throw refused("key " + name + " is not part of the list (a typo, or a kind not in kinds.order)");
        }
    }

    private static DetectionMethod detection(String key, String value) {
        return switch (value) {
            case "ai-and-pattern" -> DetectionMethod.AI_AND_PATTERN;
            case "pattern" -> DetectionMethod.PATTERN;
            case "ai" -> DetectionMethod.AI;
            case "image" -> DetectionMethod.IMAGE;
            default -> throw refused("kind " + key + " has detection " + value);
        };
    }

    private static List<RedactionStyle> styles(String key, String value) {
        List<RedactionStyle> styles = new ArrayList<>();
        for (String style : list(value)) {
            RedactionStyle s = switch (style) {
                case "remove" -> RedactionStyle.REMOVE_FULLY;
                case "last-four" -> RedactionStyle.KEEP_LAST_FOUR;
                default -> throw refused("kind " + key + " has style " + style);
            };
            if (styles.contains(s)) throw refused("kind " + key + " lists style " + style + " twice");
            styles.add(s);
        }
        if (styles.isEmpty()) throw refused("kind " + key + " has no style");
        return List.copyOf(styles);
    }

    private static Map<String, List<DateOrder>> dates(String key, String value) {
        Map<String, List<DateOrder>> dates = new LinkedHashMap<>();
        for (String entry : list(value)) {
            String[] parts = entry.split(":", -1);
            if (parts.length != 2 || !COUNTRY.matcher(parts[0]).matches()) {
                throw refused("kind " + key + " has date entry " + entry + " (COUNTRY:ORDER, e.g. US:MDY)");
            }
            List<DateOrder> orders = new ArrayList<>();
            for (String order : parts[1].split(",", -1)) {
                orders.add(choice(key, "date order", order, DateOrder.class));
            }
            if (dates.put(parts[0], List.copyOf(orders)) != null) {
                throw refused("kind " + key + " lists country " + parts[0] + " twice");
            }
        }
        return Collections.unmodifiableMap(dates);
    }

    private static List<String> plugIns(String key, String what, String value) {
        List<String> names = list(value);
        if (names.isEmpty()) throw refused("kind " + key + " has no " + what);
        for (String name : names) {
            if (!PLUG_IN.matcher(name).matches()) throw refused("kind " + key + " has " + what + " name " + name);
        }
        if (new HashSet<>(names).size() != names.size()) throw refused("kind " + key + " repeats a " + what + " name");
        return List.copyOf(names);
    }

    private static <E extends Enum<E>> E choice(String key, String what, String value, Class<E> type) {
        try {
            return Enum.valueOf(type, value.strip().toUpperCase(Locale.ROOT));
        } catch (IllegalArgumentException e) {
            throw refused("kind " + key + " has " + what + " " + value);
        }
    }

    private static boolean onOff(String key, String what, String value) {
        return switch (value) {
            case "on" -> true;
            case "off" -> false;
            default -> throw refused("kind " + key + " has " + what + " " + value + " (on or off)");
        };
    }

    private static boolean flag(Properties p, String name, Boolean otherwise) {
        String value = p.getProperty(name);
        if (value == null) {
            if (otherwise == null) throw refused(name + " is missing");
            return otherwise;
        }
        return switch (value.strip()) {
            case "true" -> true;
            case "false" -> false;
            default -> throw refused(name + " is " + value + " (true or false)");
        };
    }

    private static String required(Properties p, String name) {
        String value = p.getProperty(name);
        if (value == null || value.isBlank()) throw refused(name + " is missing");
        return value.strip();
    }

    private static List<String> list(String value) {
        List<String> items = new ArrayList<>();
        for (String item : value.split("\\|", -1)) {
            if (!item.isBlank()) items.add(item.strip());
        }
        return items;
    }

    private static IllegalStateException refused(String why) {
        return new IllegalStateException("Kinds list refused: " + why);
    }
}
