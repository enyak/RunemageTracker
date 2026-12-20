package runemage;

import com.mythicscape.batclient.interfaces.BatClientPlugin;
import com.mythicscape.batclient.interfaces.BatClientPluginTrigger;
import com.mythicscape.batclient.interfaces.ParsedResult;
import com.mythicscape.batclient.interfaces.BatWindow;
import com.mythicscape.batclient.interfaces.ClientGUI;

import javax.swing.BorderFactory;
import javax.swing.Box;
import javax.swing.BoxLayout;
import javax.swing.ButtonGroup;
import javax.swing.DefaultListModel;
import javax.swing.JButton;
import javax.swing.JComboBox;
import javax.swing.JCheckBox;
import javax.swing.JComponent;
import javax.swing.JFrame;
import javax.swing.JLabel;
import javax.swing.JList;
import javax.swing.JPanel;
import javax.swing.JScrollPane;
import javax.swing.JTextArea;
import javax.swing.JTextField;
import javax.swing.JToggleButton;
import javax.swing.SwingUtilities;
import java.awt.Color;
import java.awt.FlowLayout;
import java.awt.Font;
import java.io.File;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.StandardCopyOption;
import java.util.ArrayDeque;
import java.util.Arrays;
import java.util.HashSet;
import java.util.Iterator;
import java.util.Set;
import java.util.TreeSet;
import java.util.ArrayList;
import java.util.Deque;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Runemage chant tracker for the BatMUD client (Batclient).
 *
 * Steps through every base rune + 3 other runes combination (order does not
 * matter), lets you mark each as no effect / works / skipped, saves after every
 * action, and can send the chant to the game when YOU press "Send chant".
 * It never sends anything on its own.
 *
 * The save file (runemage_progress.json) has the same format as the Python
 * tracker, so progress can be shared between the two.
 */
public class RunemageTracker extends BatClientPlugin implements BatClientPluginTrigger {

    /** The names the tracker was first written with. Used for old save files that do not store names. */
    static final String[] LEGACY_BASES = {"Ean", "Imoe", "Zkalyne"};
    static final String[] LEGACY_RUNES = {
        "Axia", "Brethane", "Carr", "Cera", "Damar", "Drylousp", "Dun", "Dym",
        "Eequex", "Ezry", "Frayronal", "Gedan", "Haed", "Hafr", "Ialiath", "Iasp",
        "Ienush", "Jar", "Lydra", "Mychen", "Mygho", "Namar", "Nevy", "Nye", "Nyr",
        "Ofywop", "Oodra", "Pax", "Pechies", "Pleana", "Qeo", "Qzaekwark",
        "Raekhyma", "Tacie", "Tayraen", "Torysh", "Velotraz", "Via", "Vozy",
        "Weixian", "Ylir", "Ymana"};

    // The player's own rune names (set on the Setup tab and stored in the save file).
    // RUNES is always sorted alphabetically; a combination's number depends on that order.
    static String[] BASES = {"Base 1", "Base 2", "Base 3"};
    static String[] RUNES = new String[0];
    static int[][] COMBOS = new int[0][];
    static Map<Integer, Integer> INDEX = new HashMap<Integer, Integer>();
    static int TOTAL = 0;

    static void setNames(String[] bases, String[] runes) {
        BASES = bases.clone();
        RUNES = runes.clone();
        buildCombos();
    }

    static void buildCombos() {
        List<int[]> l = new ArrayList<int[]>();
        Map<Integer, Integer> idx = new HashMap<Integer, Integer>();
        int n = RUNES.length;
        for (int a = 0; a < n; a++)
            for (int b = a + 1; b < n; b++)
                for (int c = b + 1; c < n; c++) {
                    idx.put(key(a, b, c), l.size());
                    l.add(new int[]{a, b, c});
                }
        COMBOS = l.toArray(new int[0][]);
        INDEX = idx;
        TOTAL = COMBOS.length;
    }

    static int key(int a, int b, int c) {
        return a * 10000 + b * 100 + c;
    }

    /** One marked combination: s is 'n' (no effect), 'w' (works) or 's' (skipped). */
    static final class Rec {
        final char s;
        final String note;

        Rec(char s, String note) {
            this.s = s;
            this.note = note == null ? "" : note;
        }
    }

    // ---------- state ----------
    int base = 0;
    final int[] cur = new int[3];
    final List<Map<Integer, Rec>> res = new ArrayList<Map<Integer, Rec>>();
    String template = "chant {chant}";
    private final Deque<Object[]> hist = new ArrayDeque<Object[]>();
    File file;
    private String status = "";

    // ---------- automatic "no effect" detection ----------
    /** The line the game prints when you chant; group 1 is the runes. */
    static final Pattern DECLARE = Pattern.compile("You declare with a booming voice '([^']+)'");
    /** If the line after a chant contains one of these, the chant is logged as "no effect". */
    static final String[] NO_EFFECT = {"but nothing happens"};
    private int pendingBase = -1, pendingIdx = -1, pendingAge = 0;

    // ---------- known runes ----------
    /** Spell recipes for the defensive and neutral bases: name | base role | the three rune roles. */
    static final String[] TEMPLATES = {
        "Blurred image|def|prot,single,weak", "Displacement|def|prot,single,medium",
        "Shield of protection|def|prot,single,strong", "Heal self|def|prot,single,heal",
        "Invisibility|def|prot,single,invisible", "Mirror image|def|prot,single,mirror",
        "Iron will|def|prot,ironwill,strong",
        "Resist disintegrate|def|disintegrate,single,resist", "Resist dispel|def|dispel,single,resist",
        "Resist entropy|def|entropy,single,resist", "Resist gaseous form|def|gaseous,single,resist",
        "Darkness|neu|dark,orb,weak", "Greater darkness|neu|dark,orb,strong",
        "Light|neu|light,orb,weak", "Greater light|neu|light,orb,strong",
        "Feather weight|neu|floating,single,weight", "Floating|neu|floating,weight,orb",
        "Floating disc|neu|floating,weight,info", "Heavy weight|neu|tele,heavy,single",
        "Identify|neu|info,id,single", "Moon sense|neu|single,id,moon",
        "Relocate|neu|tele,info,single", "Summon|neu|single,orb,tele",
        "Teleport with error|neu|tele,info,weak", "Teleport without error|neu|tele,info,strong",
        "Word of recall|neu|tele,prot,single"};
    static final String[] ROLE_OPTS = {"", "off", "def", "neu", "weak", "medium", "strong", "area", "target",
        "single", "fire", "lightning", "cold", "acid", "poison", "magic", "vacuum", "physical", "prot", "heal",
        "invisible", "mirror", "ironwill", "disintegrate", "dispel", "entropy", "gaseous", "resist", "dark",
        "light", "orb", "floating", "weight", "heavy", "tele", "info", "id", "moon"};
    static final String[][] DEFAULT_ROLES = {{"Ean", "off"}, {"Brethane", "fire"}, {"Iasp", "lightning"},
        {"Namar", "cold"}, {"Nevy", "acid"}, {"Nyr", "poison"}, {"Qeo", "magic"}, {"Torysh", "vacuum"},
        {"Vozy", "physical"}, {"Pleana", "area"}, {"Ymana", "target"}, {"Ialiath", "weak"},
        {"Velotraz", "medium"}, {"Via", "strong"}};
    /** Runes that only the offensive base uses, so they are excluded from other searches by default. */
    static final String[] OFFENSE_ONLY = {"Brethane", "Iasp", "Namar", "Nevy", "Nyr", "Qeo", "Torysh", "Vozy",
        "Pleana", "Ymana"};

    final Map<String, String> roles = new LinkedHashMap<String, String>();
    final Set<String> skip = new HashSet<String>();
    String mustInclude = "";
    String mustInclude2 = "";
    boolean filterOn = true;
    boolean rolesLoaded = false;
    /** True while the save file has no rune names (an old file): the built-in names and defaults apply. */
    boolean legacy = false;
    private String setupNote = "";
    private String confirmedSig = "";
    private boolean setupApplied;
    private JLabel setupMsg;

    // ---------- UI ----------
    private BatWindow window;
    private JToggleButton[] tabs;
    private JLabel chantLbl, metaLbl, freqLbl, statusLbl;
    private JLabel[] progLbl;
    private JTextField noteFld, tmplFld;
    private JComboBox<String>[] jump;
    private JList<String> workList;
    private DefaultListModel<String> workModel;
    private List<Integer> workIdx = new ArrayList<Integer>();
    private JCheckBox filterBox;
    private JComboBox<String> mustBox, mustBox2;
    private JList<String> predList;
    private DefaultListModel<String> predModel;
    private List<Integer> predIdx = new ArrayList<Integer>();
    private boolean uiBusy;
    private JFrame rolesFrame;

    private static final Color BG = new Color(0x1e1e24);
    private static final Color FG = new Color(0xe8e8ee);
    private static final Color ACC = new Color(0x9a85ff);
    private static final Color MUTE = new Color(0x9a9aa8);

    public RunemageTracker() {
        for (int i = 0; i < BASES.length; i++) res.add(new TreeMap<Integer, Rec>());
    }

    @Override
    public String getName() {
        return "RunemageTracker";
    }

    @Override
    public void loadPlugin() {
        file = locate();
        load();
        ensureDefaults();
        inferRoles();
        SwingUtilities.invokeLater(new Runnable() {
            public void run() {
                buildUi();
            }
        });
    }

    /** Typing $RunemageTracker on the client command line brings the window back. */
    @Override
    public void process(Object data) {
        SwingUtilities.invokeLater(new Runnable() {
            public void run() {
                buildUi();
            }
        });
    }

    // ---------- persistence ----------
    private File locate() {
        String[] dirs = new String[2];
        try {
            dirs[0] = getBaseDirectory();
        } catch (Throwable t) {
            dirs[0] = null;
        }
        dirs[1] = System.getProperty("user.home");
        for (String d : dirs) {
            if (d == null) continue;
            File f = new File(d, "runemage_progress.json");
            try {
                if (f.exists() ? f.canWrite() : (f.getParentFile().canWrite())) return f;
            } catch (SecurityException e) {
                // try the next one
            }
        }
        return new File("runemage_progress.json");
    }

    void load() {
        if (file == null || !file.exists()) return;
        try {
            String text = new String(Files.readAllBytes(file.toPath()), StandardCharsets.UTF_8);
            applyJson(text);
            status = "Loaded " + file.getPath();
        } catch (Exception e) {
            status = "Could not read save file: " + e;
        }
    }

    @SuppressWarnings("unchecked")
    void applyJson(String text) {
        Map<String, Object> root = (Map<String, Object>) new Json(text).parse();
        if (root.get("baseNames") instanceof List && root.get("runeNames") instanceof List
                && ((List<Object>) root.get("baseNames")).size() == 3) {
            setNames(strings(root.get("baseNames")), strings(root.get("runeNames")));
            legacy = false;
        } else {
            setNames(LEGACY_BASES, LEGACY_RUNES);
            legacy = true;
        }
        Object b = root.get("base");
        for (int i = 0; i < BASES.length; i++) if (BASES[i].equals(b)) base = i;
        Object t = root.get("template");
        if (t instanceof String && ((String) t).length() > 0) template = (String) t;
        if (root.get("roles") instanceof Map) {
            rolesLoaded = true;
            roles.clear();
            for (Map.Entry<String, Object> e : ((Map<String, Object>) root.get("roles")).entrySet()) {
                if (e.getValue() != null && e.getValue().toString().trim().length() > 0)
                    roles.put(e.getKey(), e.getValue().toString().trim());
            }
            skip.clear();
            if (root.get("skip") instanceof List) {
                for (Object o : (List<Object>) root.get("skip")) skip.add(String.valueOf(o));
            }
            Object mi = root.get("mustInclude");
            mustInclude = mi instanceof String ? (String) mi : "";
            Object mi2 = root.get("mustInclude2");
            mustInclude2 = mi2 instanceof String ? (String) mi2 : "";
            Object fl = root.get("filter");
            filterOn = !(fl instanceof Boolean) || ((Boolean) fl).booleanValue();
        }
        Map<String, Object> c = (Map<String, Object>) root.get("cur");
        Map<String, Object> r = (Map<String, Object>) root.get("res");
        for (int i = 0; i < BASES.length; i++) {
            res.get(i).clear();
            cur[i] = 0;
            if (c != null && c.get(BASES[i]) instanceof Number) {
                int v = ((Number) c.get(BASES[i])).intValue();
                cur[i] = (v >= 0 && v < TOTAL) ? v : 0;
            }
            Map<String, Object> m = r == null ? null : (Map<String, Object>) r.get(BASES[i]);
            if (m == null) continue;
            for (Map.Entry<String, Object> e : m.entrySet()) {
                try {
                    int idx = Integer.parseInt(e.getKey());
                    Map<String, Object> v = (Map<String, Object>) e.getValue();
                    String s = String.valueOf(v.get("s"));
                    if (idx >= 0 && idx < TOTAL && ("n".equals(s) || "w".equals(s) || "s".equals(s))) {
                        Object note = v.get("note");
                        res.get(i).put(idx, new Rec(s.charAt(0), note == null ? "" : note.toString()));
                    }
                } catch (RuntimeException ex) {
                    // skip a malformed entry
                }
            }
        }
    }

    String toJson() {
        StringBuilder sb = new StringBuilder();
        sb.append("{\"base\":").append(q(BASES[base]));
        sb.append(",\"template\":").append(q(template));
        sb.append(",\"baseNames\":").append(strArr(BASES));
        sb.append(",\"runeNames\":").append(strArr(RUNES));
        sb.append(",\"cur\":{");
        for (int i = 0; i < BASES.length; i++) {
            if (i > 0) sb.append(',');
            sb.append(q(BASES[i])).append(':').append(cur[i]);
        }
        sb.append("},\"res\":{");
        for (int i = 0; i < BASES.length; i++) {
            if (i > 0) sb.append(',');
            sb.append(q(BASES[i])).append(":{");
            boolean first = true;
            for (Map.Entry<Integer, Rec> e : res.get(i).entrySet()) {
                if (!first) sb.append(',');
                first = false;
                sb.append('"').append(e.getKey()).append("\":{\"s\":\"").append(e.getValue().s)
                        .append("\",\"note\":").append(q(e.getValue().note)).append('}');
            }
            sb.append('}');
        }
        sb.append('}');
        sb.append(",\"roles\":{");
        boolean f = true;
        for (Map.Entry<String, String> e : roles.entrySet()) {
            if (!f) sb.append(',');
            f = false;
            sb.append(q(e.getKey())).append(':').append(q(e.getValue()));
        }
        sb.append("},\"skip\":[");
        f = true;
        for (String r : new TreeSet<String>(skip)) {
            if (!f) sb.append(',');
            f = false;
            sb.append(q(r));
        }
        sb.append("],\"mustInclude\":").append(q(mustInclude)).append(",\"mustInclude2\":").append(q(mustInclude2)).append(",\"filter\":").append(filterOn).append('}');
        return sb.toString();
    }

    static String q(String s) {
        StringBuilder sb = new StringBuilder("\"");
        for (int i = 0; i < s.length(); i++) {
            char c = s.charAt(i);
            switch (c) {
                case '"': sb.append("\\\""); break;
                case '\\': sb.append("\\\\"); break;
                case '\n': sb.append("\\n"); break;
                case '\r': sb.append("\\r"); break;
                case '\t': sb.append("\\t"); break;
                default:
                    if (c < 0x20) sb.append(String.format("\\u%04x", (int) c));
                    else sb.append(c);
            }
        }
        return sb.append('"').toString();
    }

    void save() {
        if (file == null) return;
        try {
            File tmp = new File(file.getPath() + ".tmp");
            Files.write(tmp.toPath(), toJson().getBytes(StandardCharsets.UTF_8));
            Files.move(tmp.toPath(), file.toPath(), StandardCopyOption.REPLACE_EXISTING);
            status = "Saved to " + file.getPath();
        } catch (IOException e) {
            status = "SAVE FAILED: " + e.getMessage();
        }
    }

    // ---------- logic ----------
    String chantText(int b, int i) {
        int[] c = COMBOS[i];
        return BASES[b] + " " + RUNES[c[0]] + " " + RUNES[c[1]] + " " + RUNES[c[2]];
    }

    int nextFree(int b, int start) {
        Map<Integer, Rec> r = res.get(b);
        for (int k = 0; k < TOTAL; k++) {
            int i = (start + k) % TOTAL;
            if (!r.containsKey(i)) return i;
        }
        return -1;
    }

    int[] counts(int b) {
        int[] t = new int[3]; // n, w, s
        for (Rec r : res.get(b).values()) t[r.s == 'n' ? 0 : r.s == 'w' ? 1 : 2]++;
        return t;
    }

    void mark(char st, String note) {
        if (TOTAL == 0) return;
        int i = cur[base];
        hist.push(new Object[]{base, i, res.get(base).get(i)});
        String n = st == 'w' ? note.trim() : "";
        if (st == 'w' && n.isEmpty()) {
            String pn = predicted(base).get(i);
            if (pn != null) n = pn;
        }
        res.get(base).put(i, new Rec(st, n));
        if (st == 'w') inferRoles();
        int nf = nextSearch(base, i + 1);
        if (nf >= 0) cur[base] = nf;
        save();
    }

    void undo() {
        if (hist.isEmpty()) return;
        Object[] h = hist.pop();
        int b = (Integer) h[0], i = (Integer) h[1];
        if (h[2] == null) res.get(b).remove(i);
        else res.get(b).put(i, (Rec) h[2]);
        base = b;
        cur[b] = i;
        save();
    }

    // ---------- known runes: roles, filter, predictions ----------
    void ensureDefaults() {
        if (rolesLoaded || !legacy) return;
        for (String[] d : DEFAULT_ROLES) roles.put(d[0], d[1]);
        skip.addAll(Arrays.asList(OFFENSE_ONLY));
        rolesLoaded = true;
    }

    /** The role of a rune without a trailing "?" (which marks a guess). */
    String roleOf(String rune) {
        String r = roles.get(rune);
        if (r == null) return "";
        r = r.trim();
        return r.endsWith("?") ? r.substring(0, r.length() - 1).trim() : r;
    }

    int runeWithRole(String role) {
        for (int i = 0; i < RUNES.length; i++) if (roleOf(RUNES[i]).equalsIgnoreCase(role)) return i;
        return -1;
    }

    /** Combinations of base b that the known roles predict, with the spell name. */
    Map<Integer, String> predicted(int b) {
        Map<Integer, String> out = new LinkedHashMap<Integer, String>();
        String br = roleOf(BASES[b]);
        if (br.isEmpty()) return out;
        for (String t : TEMPLATES) {
            String[] p = t.split("\\|");
            if (!p[1].equals(br)) continue;
            String[] rr = p[2].split(",");
            int[] x = new int[3];
            boolean ok = true;
            for (int k = 0; k < 3; k++) {
                x[k] = runeWithRole(rr[k]);
                if (x[k] < 0) ok = false;
            }
            if (!ok || x[0] == x[1] || x[1] == x[2] || x[0] == x[2]) continue;
            Arrays.sort(x);
            out.put(INDEX.get(key(x[0], x[1], x[2])), p[0]);
        }
        return out;
    }

    private String[] templateFor(String note) {
        String low = note.toLowerCase();
        String[] best = null;
        for (String t : TEMPLATES) {
            String[] p = t.split("\\|");
            if (low.contains(p[0].toLowerCase()) && (best == null || p[0].length() > best[0].length())) best = p;
        }
        return best;
    }

    /**
     * Learns rune roles from logged working spells whose note is a known spell name.
     * Each spell says which roles its three runes cover, and combining several spells narrows
     * every rune down. Runes that stay ambiguous between two roles get a guess marked with "?".
     */
    void inferRoles() {
        Iterator<Map.Entry<String, String>> it = roles.entrySet().iterator();
        while (it.hasNext()) {
            if (it.next().getValue().trim().endsWith("?")) it.remove(); // guesses are recomputed
        }
        List<int[]> combos = new ArrayList<int[]>();
        List<List<String>> needs = new ArrayList<List<String>>();
        for (int b = 0; b < BASES.length; b++) {
            for (Map.Entry<Integer, Rec> e : res.get(b).entrySet()) {
                if (e.getValue().s != 'w') continue;
                String[] t = templateFor(e.getValue().note);
                if (t == null) continue;
                if (roleOf(BASES[b]).isEmpty()) roles.put(BASES[b], t[1]);
                if (!roleOf(BASES[b]).equals(t[1])) continue;
                combos.add(COMBOS[e.getKey()]);
                needs.add(Arrays.asList(t[2].split(",")));
            }
        }
        fillLastBase();
        Map<Integer, Set<String>> cand = new HashMap<Integer, Set<String>>();
        boolean changed = true;
        for (int guard = 0; changed && guard < 30; guard++) {
            changed = false;
            for (int k = 0; k < combos.size(); k++) {
                List<String> rem = new ArrayList<String>(needs.get(k));
                List<Integer> unk = new ArrayList<Integer>();
                boolean bad = false;
                for (int x : combos.get(k)) {
                    String r = roleOf(RUNES[x]);
                    if (r.isEmpty()) unk.add(x);
                    else if (!rem.remove(r)) bad = true;
                }
                if (bad || unk.isEmpty()) continue;
                for (int x : unk) {
                    Set<String> c = cand.get(x);
                    if (c == null) {
                        cand.put(x, new HashSet<String>(rem));
                        changed = true;
                    } else if (c.retainAll(rem)) {
                        changed = true;
                    }
                }
                for (int x : unk) {
                    if (!roleOf(RUNES[x]).isEmpty()) continue;
                    Set<String> c = cand.get(x);
                    for (String r : new ArrayList<String>(c)) {
                        int owner = runeWithRole(r);
                        if (owner >= 0 && owner != x) {
                            c.remove(r);
                            changed = true;
                        }
                    }
                    if (c.size() == 1) {
                        roles.put(RUNES[x], c.iterator().next());
                        changed = true;
                    }
                }
                for (String r : rem) {
                    if (runeWithRole(r) >= 0) continue;
                    int only = -1, n = 0;
                    for (int x : unk) {
                        if (roleOf(RUNES[x]).isEmpty() && cand.get(x).contains(r)) {
                            only = x;
                            n++;
                        }
                    }
                    if (n == 1) {
                        roles.put(RUNES[only], r);
                        changed = true;
                    }
                }
            }
        }
        for (int k = 0; k < combos.size(); k++) { // two runes, two roles, cannot tell which: guess
            List<String> rem = new ArrayList<String>(needs.get(k));
            List<Integer> unk = new ArrayList<Integer>();
            boolean bad = false;
            for (int x : combos.get(k)) {
                String r = roleOf(RUNES[x]);
                if (r.isEmpty()) unk.add(x);
                else if (!rem.remove(r)) bad = true;
            }
            if (bad || unk.size() != 2 || rem.size() != 2) continue;
            roles.put(RUNES[unk.get(0)], rem.get(0) + "?");
            roles.put(RUNES[unk.get(1)], rem.get(1) + "?");
        }
    }

    /** With two base roles known, the third base gets the remaining one. */
    private void fillLastBase() {
        List<String> left = new ArrayList<String>(Arrays.asList("off", "def", "neu"));
        int unknown = -1, cnt = 0;
        for (int b = 0; b < BASES.length; b++) {
            if (roleOf(BASES[b]).isEmpty()) {
                unknown = b;
                cnt++;
            } else {
                left.remove(roleOf(BASES[b]));
            }
        }
        if (cnt == 1 && left.size() == 1) roles.put(BASES[unknown], left.get(0));
    }

    /** Roles that the spells of a defensive or neutral base use; null for other bases. */
    private Set<String> usedRoles(String baseRole) {
        if (!baseRole.equals("def") && !baseRole.equals("neu")) return null;
        Set<String> out = new HashSet<String>();
        for (String t : TEMPLATES) {
            String[] p = t.split("\\|");
            if (p[1].equals(baseRole)) out.addAll(Arrays.asList(p[2].split(",")));
        }
        return out;
    }

    private static boolean matches(int i, boolean[] sk, int[] mi) {
        boolean has1 = mi[0] < 0, has2 = mi[1] < 0;
        for (int x : COMBOS[i]) {
            if (sk[x]) return false;
            if (x == mi[0]) has1 = true;
            if (x == mi[1]) has2 = true;
        }
        return has1 && has2;
    }

    /** Runes to leave out for base b: ticked ones, and runes whose known role the base's spells never use. */
    private boolean[] skipArray(int b, int[] miOut) {
        boolean[] sk = new boolean[RUNES.length];
        miOut[0] = -1;
        miOut[1] = -1;
        if (!filterOn) return sk;
        Set<String> used = usedRoles(roleOf(BASES[b]));
        for (int i = 0; i < RUNES.length; i++) {
            String r = roleOf(RUNES[i]);
            sk[i] = skip.contains(RUNES[i]) || (used != null && !r.isEmpty() && !used.contains(r));
            if (RUNES[i].equals(mustInclude)) miOut[0] = i;
            if (RUNES[i].equals(mustInclude2)) miOut[1] = i;
        }
        return sk;
    }

    /** Next untested combination that passes the search filter, or -1. */
    int nextSearch(int b, int start) {
        int[] mi = new int[2];
        boolean[] sk = skipArray(b, mi);
        Map<Integer, Rec> r = res.get(b);
        for (int k = 0; k < TOTAL; k++) {
            int i = (start + k) % TOTAL;
            if (!r.containsKey(i) && matches(i, sk, mi)) return i;
        }
        return -1;
    }

    int searchCount(int b) {
        int[] mi = new int[2];
        boolean[] sk = skipArray(b, mi);
        int n = 0;
        for (int i = 0; i < TOTAL; i++) if (!res.get(b).containsKey(i) && matches(i, sk, mi)) n++;
        return n;
    }

    private void showRolesWindow() {
        try {
            if (rolesFrame != null) rolesFrame.dispose();
            rolesFrame = new JFrame("Known runes");
            JPanel list = new JPanel();
            list.setLayout(new BoxLayout(list, BoxLayout.Y_AXIS));
            list.add(new JLabel("Pick or type what each rune does (a trailing ? means a guess)."));
            List<String> names = new ArrayList<String>(Arrays.asList(BASES));
            names.addAll(Arrays.asList(RUNES));
            for (final String n : names) {
                JPanel row = new JPanel(new FlowLayout(FlowLayout.LEFT, 6, 1));
                row.setAlignmentX(0f);
                JLabel l = new JLabel(n);
                l.setPreferredSize(new java.awt.Dimension(90, 22));
                row.add(l);
                final JComboBox<String> cb = new JComboBox<String>(ROLE_OPTS);
                cb.setEditable(true);
                cb.setSelectedItem(roles.containsKey(n) ? roles.get(n) : "");
                cb.addActionListener(new java.awt.event.ActionListener() {
                    public void actionPerformed(java.awt.event.ActionEvent e) {
                        Object v = cb.getSelectedItem();
                        String s = v == null ? "" : v.toString().trim();
                        if (s.isEmpty()) roles.remove(n);
                        else roles.put(n, s);
                        save();
                        refresh();
                    }
                });
                row.add(cb);
                if (!Arrays.asList(BASES).contains(n)) {
                    final JCheckBox sk = new JCheckBox("exclude from search", skip.contains(n));
                    sk.addActionListener(new java.awt.event.ActionListener() {
                        public void actionPerformed(java.awt.event.ActionEvent e) {
                            if (sk.isSelected()) skip.add(n);
                            else skip.remove(n);
                            save();
                            refresh();
                        }
                    });
                    row.add(sk);
                }
                list.add(row);
            }
            JPanel bottom = new JPanel(new FlowLayout(FlowLayout.LEFT));
            JButton infer = new JButton("Learn roles from logged spells");
            infer.addActionListener(new java.awt.event.ActionListener() {
                public void actionPerformed(java.awt.event.ActionEvent e) {
                    inferRoles();
                    save();
                    refresh();
                    showRolesWindow();
                }
            });
            bottom.add(infer);
            rolesFrame.getContentPane().add(new JScrollPane(list), java.awt.BorderLayout.CENTER);
            rolesFrame.getContentPane().add(bottom, java.awt.BorderLayout.SOUTH);
            rolesFrame.setSize(460, 620);
            rolesFrame.setLocationByPlatform(true);
            rolesFrame.setVisible(true);
        } catch (Throwable t) {
            status = "Could not open the Known runes window: " + t;
        }
    }

    /** Sends the current chant to the game, once, because the player pressed the button. */
    void sendChant() {
        if (TOTAL == 0) return;
        String cmd = template.replace("{chant}", chantText(base, cur[base])).trim();
        if (cmd.isEmpty()) return;
        try {
            ClientGUI gui = getClientGUI();
            gui.doCommand(cmd);
            status = "Sent: " + cmd;
        } catch (Throwable t) {
            status = "Could not send: " + t;
        }
    }

    /** Called by the client for every line received from the game. Only reads text, never sends. */
    @Override
    public ParsedResult trigger(ParsedResult input) {
        try {
            final String line = input.getStrippedText();
            if (line != null) {
                SwingUtilities.invokeLater(new Runnable() {
                    public void run() {
                        onLine(line);
                    }
                });
            }
        } catch (Throwable t) {
            // never disturb the client's text flow
        }
        return input;
    }

    void onLine(String line) {
        Matcher m = DECLARE.matcher(line);
        if (m.find()) {
            pendingBase = -1;
            pendingIdx = -1;
            pendingAge = 0;
            String[] w = m.group(1).trim().split("\\s+");
            if (w.length != 4) return;
            int b = indexOf(BASES, w[0]);
            int[] r = new int[3];
            for (int k = 0; k < 3; k++) r[k] = indexOf(RUNES, w[k + 1]);
            if (b < 0 || r[0] < 0 || r[1] < 0 || r[2] < 0) return;
            java.util.Arrays.sort(r);
            if (r[0] == r[1] || r[1] == r[2]) return;
            pendingBase = b;
            pendingIdx = INDEX.get(key(r[0], r[1], r[2]));
            return;
        }
        if (pendingIdx < 0 || line.trim().isEmpty()) return;
        for (String s : NO_EFFECT) {
            if (line.contains(s)) {
                autoMarkNoEffect();
                return;
            }
        }
        if (++pendingAge >= 3) {
            status = "No 'nothing happens' message after " + chantText(pendingBase, pendingIdx)
                    + " - check the result and mark it yourself.";
            pendingBase = -1;
            pendingIdx = -1;
            refresh();
        }
    }

    private static int indexOf(String[] a, String x) {
        for (int i = 0; i < a.length; i++) if (a[i].equalsIgnoreCase(x)) return i;
        return -1;
    }

    void autoMarkNoEffect() {
        int b = pendingBase, i = pendingIdx;
        pendingBase = -1;
        pendingIdx = -1;
        String chant = chantText(b, i);
        if (res.get(b).containsKey(i)) {
            status = "Auto: " + chant + " was already marked, left as it is.";
        } else {
            hist.push(new Object[]{b, i, null});
            res.get(b).put(i, new Rec('n', ""));
            if (cur[b] == i) {
                int nf = nextSearch(b, i + 1);
                if (nf >= 0) cur[b] = nf;
            }
            save();
            status = "Auto-marked no effect: " + chant;
        }
        refresh();
    }

    // ---------- setup: the player's own rune names ----------
    private static String[] strings(Object o) {
        List<Object> l = (List<Object>) o;
        String[] out = new String[l.size()];
        for (int i = 0; i < out.length; i++) out[i] = String.valueOf(l.get(i));
        return out;
    }

    private static String strArr(String[] a) {
        StringBuilder sb = new StringBuilder("[");
        for (int i = 0; i < a.length; i++) {
            if (i > 0) sb.append(',');
            sb.append(q(a[i]));
        }
        return sb.append(']').toString();
    }

    private static String joinNames(String[] a) {
        StringBuilder sb = new StringBuilder();
        for (String x : a) sb.append(sb.length() > 0 ? " " : "").append(x);
        return sb.toString();
    }

    /** Splits typed text into rune names: separated by spaces, commas, semicolons or new lines. */
    static List<String> tokens(String s) {
        List<String> out = new ArrayList<String>();
        for (String t : s.trim().split("[\\s,;]+")) if (!t.isEmpty()) out.add(t);
        return out;
    }

    /** Returns an error message if the names cannot be used, or null if they are fine. */
    static String validateNames(String[] bases, List<String> runes) {
        if (bases.length != 3) return "Enter three base runes.";
        List<String> all = new ArrayList<String>();
        for (String b : bases) {
            if (b == null || b.trim().isEmpty()) return "Enter all three base runes.";
            all.add(b.trim());
        }
        all.addAll(runes);
        for (String n : all) {
            if (!n.matches("[^\\s'\"`]+")) return "Names cannot contain spaces or quote marks: " + n;
        }
        Set<String> seen = new HashSet<String>();
        List<String> dup = new ArrayList<String>();
        for (String n : all) if (!seen.add(n.toLowerCase(java.util.Locale.ROOT))) dup.add(n);
        if (!dup.isEmpty()) {
            return "Each rune can only be listed once, and not as both a base and another rune: " + dup;
        }
        if (runes.size() < 3) return "Enter at least three other runes.";
        if (runes.size() > 99) return "Too many runes: the limit is 99 other runes.";
        return null;
    }

    /**
     * Switches to new base and rune names (the runes must already be sorted). Saved results for runes
     * that are still in the list are kept. Returns how many results are dropped (or would be, for a dry run).
     */
    int applyNames(String[] newBases, String[] newRunes, boolean dryRun) {
        java.util.Locale lc = java.util.Locale.ROOT;
        Map<String, Integer> nb = new HashMap<String, Integer>();
        for (int i = 0; i < newBases.length; i++) nb.put(newBases[i].toLowerCase(lc), i);
        Map<String, Integer> nr = new HashMap<String, Integer>();
        for (int i = 0; i < newRunes.length; i++) nr.put(newRunes[i].toLowerCase(lc), i);
        List<Object[]> kept = new ArrayList<Object[]>();
        int dropped = 0;
        for (int b = 0; b < BASES.length; b++) {
            Integer b2 = nb.get(BASES[b].toLowerCase(lc));
            for (Map.Entry<Integer, Rec> e : res.get(b).entrySet()) {
                int[] c = COMBOS[e.getKey()];
                int[] n = new int[3];
                boolean ok = b2 != null;
                for (int k = 0; k < 3 && ok; k++) {
                    Integer r2 = nr.get(RUNES[c[k]].toLowerCase(lc));
                    if (r2 == null) ok = false;
                    else n[k] = r2;
                }
                if (ok) Arrays.sort(n);
                if (!ok || n[0] == n[1] || n[1] == n[2]) {
                    dropped++;
                    continue;
                }
                kept.add(new Object[]{b2, n, e.getValue()});
            }
        }
        if (dryRun) return dropped;

        Map<String, String> spelling = new HashMap<String, String>();
        for (String x : newBases) spelling.put(x.toLowerCase(lc), x);
        for (String x : newRunes) spelling.put(x.toLowerCase(lc), x);
        Map<String, String> oldRoles = new LinkedHashMap<String, String>(roles);
        Set<String> oldSkip = new HashSet<String>(skip);
        String mi1 = mustInclude, mi2 = mustInclude2;

        setNames(newBases, newRunes);
        for (Map<Integer, Rec> m : res) m.clear();
        for (Object[] k : kept) {
            int[] n = (int[]) k[1];
            res.get((Integer) k[0]).put(INDEX.get(key(n[0], n[1], n[2])), (Rec) k[2]);
        }
        roles.clear();
        for (Map.Entry<String, String> e : oldRoles.entrySet()) {
            String nm = spelling.get(e.getKey().toLowerCase(lc));
            if (nm != null) roles.put(nm, e.getValue());
        }
        skip.clear();
        for (String x : oldSkip) {
            String nm = spelling.get(x.toLowerCase(lc));
            if (nm != null) skip.add(nm);
        }
        mustInclude = spelling.containsKey(mi1.toLowerCase(lc)) ? spelling.get(mi1.toLowerCase(lc)) : "";
        mustInclude2 = spelling.containsKey(mi2.toLowerCase(lc)) ? spelling.get(mi2.toLowerCase(lc)) : "";
        for (int b = 0; b < BASES.length; b++) {
            cur[b] = 0;
            int nf = nextFree(b, 0);
            if (nf >= 0) cur[b] = nf;
        }
        hist.clear();
        pendingBase = -1;
        pendingIdx = -1;
        legacy = false;
        inferRoles();
        return dropped;
    }

    /** Handles the Setup tab's Apply button. Returns the message to show; setupApplied tells if it was applied. */
    String submitSetup(String[] bases, String text) {
        setupApplied = false;
        String[] nb = new String[bases.length];
        for (int i = 0; i < nb.length; i++) nb[i] = bases[i] == null ? "" : bases[i].trim();
        List<String> toks = tokens(text);
        String err = validateNames(nb, toks);
        if (err != null) return err;
        String[] nr = toks.toArray(new String[0]);
        Arrays.sort(nr, String.CASE_INSENSITIVE_ORDER);
        String sig = joinNames(nb) + "|" + joinNames(nr);
        int dropped = applyNames(nb, nr, true);
        if (dropped > 0 && !sig.equals(confirmedSig)) {
            confirmedSig = sig;
            return dropped + " saved results use runes that are not in this list and would be dropped"
                    + " (a backup copy of your progress file is kept as .bak). Press Apply again to confirm.";
        }
        if (dropped > 0 && file != null) {
            save();
            try {
                Files.copy(file.toPath(), new File(file.getPath() + ".bak").toPath(),
                        StandardCopyOption.REPLACE_EXISTING);
            } catch (IOException e) {
                // the backup is a courtesy; carry on
            }
        }
        applyNames(nb, nr, false);
        confirmedSig = "";
        save();
        setupApplied = true;
        return "Saved " + nr.length + " runes" + (nr.length != 42 ? " (the game normally has 42 besides the bases)" : "")
                + (dropped > 0 ? "; " + dropped + " results were dropped." : ".");
    }

    private static String htmlMsg(String m) {
        return "<html><body style='width:340px'>" + m.replace("&", "&amp;").replace("<", "&lt;").replace(">", "&gt;")
                + "</body></html>";
    }

    private JPanel buildSetup() {
        JPanel p = style(new JPanel());
        p.setLayout(new BoxLayout(p, BoxLayout.Y_AXIS));
        p.setBorder(BorderFactory.createEmptyBorder(8, 8, 8, 8));
        JLabel h = style(new JLabel("Your runes"));
        h.setFont(h.getFont().deriveFont(Font.BOLD, 16f));
        h.setForeground(ACC);
        p.add(h);
        p.add(style(new JLabel("<html><body style='width:340px'>Rune names are different for every player. "
                + "Type yours here: the three base runes, then all the other runes, separated by spaces, "
                + "commas or new lines. They are sorted alphabetically. If you change the list later, "
                + "results for runes that are still in it are kept.</body></html>")));
        p.add(Box.createVerticalStrut(8));
        JPanel br = row();
        br.add(style(new JLabel("Base runes:")));
        final JTextField[] bf = new JTextField[3];
        for (int k = 0; k < 3; k++) {
            bf[k] = new JTextField(TOTAL > 0 ? BASES[k] : "", 9);
            br.add(bf[k]);
        }
        p.add(br);
        p.add(style(new JLabel("Other runes:")));
        final JTextArea area = new JTextArea(TOTAL > 0 ? joinNames(RUNES) : "", 12, 32);
        area.setLineWrap(true);
        area.setWrapStyleWord(true);
        JScrollPane sp = new JScrollPane(area);
        sp.setAlignmentX(0f);
        p.add(sp);
        final JLabel count = style(new JLabel(" "));
        count.setForeground(MUTE);
        final Runnable upd = new Runnable() {
            public void run() {
                count.setText(tokens(area.getText()).size() + " other runes entered");
            }
        };
        area.getDocument().addDocumentListener(new javax.swing.event.DocumentListener() {
            public void insertUpdate(javax.swing.event.DocumentEvent e) {
                upd.run();
            }

            public void removeUpdate(javax.swing.event.DocumentEvent e) {
                upd.run();
            }

            public void changedUpdate(javax.swing.event.DocumentEvent e) {
                upd.run();
            }
        });
        upd.run();
        p.add(count);
        JPanel ar = row();
        JButton apply = new JButton("Apply");
        apply.setFocusable(false);
        apply.addActionListener(new java.awt.event.ActionListener() {
            public void actionPerformed(java.awt.event.ActionEvent e) {
                setupNote = submitSetup(new String[]{bf[0].getText(), bf[1].getText(), bf[2].getText()},
                        area.getText());
                if (setupApplied) buildUi();
                else setupMsg.setText(htmlMsg(setupNote));
            }
        });
        ar.add(apply);
        p.add(ar);
        setupMsg = style(new JLabel(setupNote.isEmpty() ? " " : htmlMsg(setupNote)));
        setupMsg.setForeground(MUTE);
        p.add(setupMsg);
        return p;
    }

    // ---------- UI ----------
    private static <T extends JComponent> T style(T c) {
        c.setBackground(BG);
        c.setForeground(FG);
        c.setAlignmentX(0f);
        return c;
    }

    private static JPanel row() {
        JPanel p = style(new JPanel(new FlowLayout(FlowLayout.LEFT, 4, 2)));
        return p;
    }

    private JButton button(String text, final Runnable action) {
        JButton b = new JButton(text);
        b.setFocusable(false);
        b.addActionListener(new java.awt.event.ActionListener() {
            public void actionPerformed(java.awt.event.ActionEvent e) {
                action.run();
                refresh();
            }
        });
        return b;
    }

    @SuppressWarnings("unchecked")
    void buildUi() {
        if (window != null) {
            try {
                window.close();
            } catch (Throwable t) {
                // ignore
            }
        }
        JPanel root = style(new JPanel());
        root.setLayout(new BoxLayout(root, BoxLayout.Y_AXIS));
        root.setBorder(BorderFactory.createEmptyBorder(8, 8, 8, 8));

        JPanel tabRow = row();
        ButtonGroup grp = new ButtonGroup();
        tabs = new JToggleButton[BASES.length];
        for (int i = 0; i < BASES.length; i++) {
            final int bi = i;
            tabs[i] = new JToggleButton(BASES[i]);
            tabs[i].setFocusable(false);
            tabs[i].addActionListener(new java.awt.event.ActionListener() {
                public void actionPerformed(java.awt.event.ActionEvent e) {
                    base = bi;
                    save();
                    refresh();
                }
            });
            grp.add(tabs[i]);
            tabRow.add(tabs[i]);
        }
        root.add(tabRow);

        chantLbl = style(new JLabel(" "));
        chantLbl.setFont(chantLbl.getFont().deriveFont(Font.BOLD, 18f));
        chantLbl.setForeground(ACC);
        root.add(chantLbl);
        metaLbl = style(new JLabel(" "));
        metaLbl.setForeground(MUTE);
        root.add(metaLbl);

        JPanel noteRow = row();
        noteRow.add(style(new JLabel("Note:")));
        noteFld = new JTextField(24);
        noteRow.add(noteFld);
        root.add(noteRow);

        JPanel btnRow = row();
        btnRow.add(button("Send chant", new Runnable() {
            public void run() {
                sendChant();
            }
        }));
        root.add(btnRow);
        JPanel markRow = row();
        markRow.add(button("No effect", new Runnable() {
            public void run() {
                mark('n', "");
                noteFld.setText("");
            }
        }));
        markRow.add(button("Works", new Runnable() {
            public void run() {
                mark('w', noteFld.getText());
                noteFld.setText("");
            }
        }));
        markRow.add(button("Skip", new Runnable() {
            public void run() {
                mark('s', "");
                noteFld.setText("");
            }
        }));
        markRow.add(button("Undo", new Runnable() {
            public void run() {
                undo();
            }
        }));
        root.add(markRow);

        JPanel tmplRow = row();
        tmplRow.add(style(new JLabel("Command:")));
        tmplFld = new JTextField(template, 20);
        tmplFld.setToolTipText("{chant} is replaced by the base rune plus three runes");
        tmplFld.addFocusListener(new java.awt.event.FocusAdapter() {
            public void focusLost(java.awt.event.FocusEvent e) {
                if (tmplFld.getText().trim().length() > 0) {
                    template = tmplFld.getText().trim();
                    save();
                }
            }
        });
        tmplRow.add(tmplFld);
        root.add(tmplRow);

        root.add(Box.createVerticalStrut(6));
        JPanel jumpRow = row();
        jump = new JComboBox[3];
        for (int k = 0; k < 3; k++) {
            jump[k] = new JComboBox<String>(RUNES);
            jumpRow.add(jump[k]);
        }
        root.add(jumpRow);
        JPanel jumpBtns = row();
        jumpBtns.add(button("Go to combination", new Runnable() {
            public void run() {
                goTo();
            }
        }));
        jumpBtns.add(button("Next untested", new Runnable() {
            public void run() {
                int n = nextSearch(base, cur[base] + 1);
                if (n >= 0) {
                    cur[base] = n;
                    save();
                }
            }
        }));
        root.add(jumpBtns);

        JPanel fRow = row();
        filterBox = style(new JCheckBox("Search filter: skip excluded and other-base runes; must include", filterOn));
        filterBox.setFocusable(false);
        filterBox.addActionListener(new java.awt.event.ActionListener() {
            public void actionPerformed(java.awt.event.ActionEvent e) {
                filterOn = filterBox.isSelected();
                save();
                refresh();
            }
        });
        fRow.add(filterBox);
        root.add(fRow);
        JPanel fRow2 = row();
        String[] mo = new String[RUNES.length + 1];
        mo[0] = "(any)";
        System.arraycopy(RUNES, 0, mo, 1, RUNES.length);
        mustBox = new JComboBox<String>(mo);
        mustBox.addActionListener(new java.awt.event.ActionListener() {
            public void actionPerformed(java.awt.event.ActionEvent e) {
                if (uiBusy) return;
                int s = mustBox.getSelectedIndex();
                mustInclude = s <= 0 ? "" : RUNES[s - 1];
                save();
                refresh();
            }
        });
        fRow2.add(mustBox);
        fRow2.add(style(new JLabel("and")));
        mustBox2 = new JComboBox<String>(mo);
        mustBox2.addActionListener(new java.awt.event.ActionListener() {
            public void actionPerformed(java.awt.event.ActionEvent e) {
                if (uiBusy) return;
                int s = mustBox2.getSelectedIndex();
                mustInclude2 = s <= 0 ? "" : RUNES[s - 1];
                save();
                refresh();
            }
        });
        fRow2.add(mustBox2);
        root.add(fRow2);
        JPanel fRow3 = row();
        fRow3.add(button("Known runes...", new Runnable() {
            public void run() {
                showRolesWindow();
            }
        }));
        root.add(fRow3);

        root.add(Box.createVerticalStrut(6));
        root.add(style(new JLabel("Predicted spells (current base rune):")));
        predModel = new DefaultListModel<String>();
        predList = new JList<String>(predModel);
        JScrollPane psp = new JScrollPane(predList);
        psp.setAlignmentX(0f);
        psp.setPreferredSize(new java.awt.Dimension(380, 110));
        root.add(psp);
        JPanel pBtns = row();
        pBtns.add(button("Open selected", new Runnable() {
            public void run() {
                int s = predList.getSelectedIndex();
                if (s >= 0 && s < predIdx.size()) {
                    cur[base] = predIdx.get(s);
                    save();
                }
            }
        }));
        root.add(pBtns);
        root.add(Box.createVerticalStrut(6));
        progLbl = new JLabel[BASES.length];
        for (int i = 0; i < BASES.length; i++) {
            progLbl[i] = style(new JLabel(" "));
            root.add(progLbl[i]);
        }

        root.add(Box.createVerticalStrut(6));
        root.add(style(new JLabel("Working spells (current base rune):")));
        workModel = new DefaultListModel<String>();
        workList = new JList<String>(workModel);
        JScrollPane sp = new JScrollPane(workList);
        sp.setAlignmentX(0f);
        sp.setPreferredSize(new java.awt.Dimension(380, 110));
        root.add(sp);
        JPanel wBtns = row();
        wBtns.add(button("Open selected", new Runnable() {
            public void run() {
                int s = workList.getSelectedIndex();
                if (s >= 0 && s < workIdx.size()) {
                    cur[base] = workIdx.get(s);
                    save();
                }
            }
        }));
        wBtns.add(button("Unmark selected", new Runnable() {
            public void run() {
                int s = workList.getSelectedIndex();
                if (s >= 0 && s < workIdx.size()) {
                    res.get(base).remove(workIdx.get(s));
                    save();
                }
            }
        }));
        root.add(wBtns);
        freqLbl = style(new JLabel(" "));
        freqLbl.setForeground(MUTE);
        root.add(freqLbl);
        statusLbl = style(new JLabel(" "));
        statusLbl.setForeground(MUTE);
        root.add(statusLbl);

        JScrollPane outer = new JScrollPane(root);
        outer.setBorder(null);
        try {
            window = getClientGUI().createBatWindow("Runemage tracker", 40, 40, 460, 640);
            JPanel wrap = new JPanel(new java.awt.BorderLayout());
            wrap.add(outer, java.awt.BorderLayout.CENTER);
            JPanel setupWrap = new JPanel(new java.awt.BorderLayout());
            JScrollPane setupScroll = new JScrollPane(buildSetup());
            setupScroll.setBorder(null);
            setupWrap.add(setupScroll, java.awt.BorderLayout.CENTER);
            if (window.getTabCount() > 0) {
                window.setPanelAtTab(0, "Runes", wrap);     // use the empty default tab
                while (window.getTabCount() > 1) {           // drop any extra tabs
                    window.removeTabAt(window.getTabCount() - 1);
                }
            } else {
                window.newTab("Runes", wrap);                // no default tab: add one
            }
            window.newTab("Setup", setupWrap);
            window.setVisible(true);
        } catch (Throwable t) {
            status = "Could not create window: " + t;
        }
        refresh();
    }

    private void goTo() {
        if (TOTAL == 0) return;
        int[] v = {jump[0].getSelectedIndex(), jump[1].getSelectedIndex(), jump[2].getSelectedIndex()};
        java.util.Arrays.sort(v);
        if (v[0] == v[1] || v[1] == v[2]) {
            status = "Pick three different runes.";
            return;
        }
        cur[base] = INDEX.get(key(v[0], v[1], v[2]));
        save();
    }

    void refresh() {
        if (tabs == null) return;
        if (jump != null && jump[0].getItemCount() != RUNES.length) return; // names changed: the window is about to be rebuilt
        if (TOTAL == 0) {
            for (int b = 0; b < BASES.length; b++) {
                tabs[b].setText(BASES[b]);
                tabs[b].setSelected(b == base);
                progLbl[b].setText(" ");
            }
            chantLbl.setText("No runes yet");
            metaLbl.setText("Open the Setup tab and enter your runes.");
            workModel.clear();
            predModel.clear();
            freqLbl.setText(" ");
            statusLbl.setText(status.isEmpty() ? " " : status);
            return;
        }
        int i = cur[base];
        for (int b = 0; b < BASES.length; b++) {
            int[] t = counts(b);
            int d = t[0] + t[1] + t[2];
            tabs[b].setText(BASES[b] + " (" + d + ", " + t[1] + " working)");
            tabs[b].setSelected(b == base);
            progLbl[b].setText(String.format("%s: %d of %d (%.1f%%)  -  %d no effect, %d working, %d skipped",
                    BASES[b], d, TOTAL, d * 100.0 / TOTAL, t[0], t[1], t[2]));
        }
        chantLbl.setText(chantText(base, i));
        Rec r = res.get(base).get(i);
        String meta = "Combination #" + (i + 1) + " of " + TOTAL;
        if (r != null) {
            meta += " - already marked " + (r.s == 'n' ? "no effect" : r.s == 'w' ? "works" : "skipped")
                    + (r.note.isEmpty() ? "" : " (" + r.note + ")");
        }
        if (nextFree(base, 0) < 0) meta += " | every combination for " + BASES[base] + " is marked";
        else if (filterOn) meta += " | " + searchCount(base) + " untested match the filter";
        String pn = predicted(base).get(i);
        if (pn != null) meta += " | predicted: " + pn;
        metaLbl.setText(meta);
        for (int k = 0; k < 3; k++) jump[k].setSelectedIndex(COMBOS[i][k]);
        workIdx = new ArrayList<Integer>();
        workModel.clear();
        int[] freq = new int[RUNES.length];
        for (Map.Entry<Integer, Rec> e : res.get(base).entrySet()) {
            if (e.getValue().s != 'w') continue;
            workIdx.add(e.getKey());
            String note = e.getValue().note;
            workModel.addElement(chantText(base, e.getKey()) + (note.isEmpty() ? "" : "  -  " + note));
            for (int x : COMBOS[e.getKey()]) freq[x]++;
        }
        StringBuilder top = new StringBuilder();
        for (int n = 0; n < 8; n++) {
            int best = -1;
            for (int x = 0; x < freq.length; x++) if (freq[x] > 0 && (best < 0 || freq[x] > freq[best])) best = x;
            if (best < 0) break;
            top.append(top.length() > 0 ? ", " : "").append(RUNES[best]).append(" x").append(freq[best]);
            freq[best] = 0;
        }
        freqLbl.setText(top.length() > 0 ? "Common in working spells: " + top : "Common runes appear after your first working spell.");
        uiBusy = true;
        filterBox.setSelected(filterOn);
        int mIdx = 0;
        for (int k = 0; k < RUNES.length; k++) if (RUNES[k].equals(mustInclude)) mIdx = k + 1;
        mustBox.setSelectedIndex(mIdx);
        int mIdx2 = 0;
        for (int k = 0; k < RUNES.length; k++) if (RUNES[k].equals(mustInclude2)) mIdx2 = k + 1;
        mustBox2.setSelectedIndex(mIdx2);
        uiBusy = false;
        predIdx = new ArrayList<Integer>();
        predModel.clear();
        Map<Integer, String> pr = predicted(base);
        for (int pass = 0; pass < 2; pass++) {
            for (Map.Entry<Integer, String> e : pr.entrySet()) {
                Rec pr2 = res.get(base).get(e.getKey());
                if ((pass == 0) != (pr2 == null)) continue;
                predIdx.add(e.getKey());
                predModel.addElement(e.getValue() + "  -  " + chantText(base, e.getKey())
                        + (pr2 == null ? "" : pr2.s == 'w' ? "  [found]" : pr2.s == 'n' ? "  [no effect]" : "  [skipped]"));
            }
        }
        if (pr.isEmpty()) predModel.addElement("(none yet - fill in Known runes, or log a defensive/neutral spell)");
        statusLbl.setText(status.isEmpty() ? " " : status);
    }

    // ---------- tiny JSON reader (no external libraries) ----------
    static final class Json {
        private final String s;
        private int p;

        Json(String s) {
            this.s = s;
        }

        Object parse() {
            Object v = val();
            ws();
            return v;
        }

        private void ws() {
            while (p < s.length() && Character.isWhitespace(s.charAt(p))) p++;
        }

        private void expect(char c) {
            if (s.charAt(p) != c) throw new IllegalStateException("bad JSON at " + p);
            p++;
        }

        private Object val() {
            ws();
            char c = s.charAt(p);
            if (c == '{') {
                p++;
                Map<String, Object> m = new LinkedHashMap<String, Object>();
                ws();
                if (s.charAt(p) == '}') {
                    p++;
                    return m;
                }
                while (true) {
                    ws();
                    String k = str();
                    ws();
                    expect(':');
                    m.put(k, val());
                    ws();
                    char d = s.charAt(p++);
                    if (d == '}') break;
                    if (d != ',') throw new IllegalStateException("bad JSON at " + p);
                }
                return m;
            }
            if (c == '[') {
                p++;
                List<Object> l = new ArrayList<Object>();
                ws();
                if (s.charAt(p) == ']') {
                    p++;
                    return l;
                }
                while (true) {
                    l.add(val());
                    ws();
                    char d = s.charAt(p++);
                    if (d == ']') break;
                    if (d != ',') throw new IllegalStateException("bad JSON at " + p);
                }
                return l;
            }
            if (c == '"') return str();
            if (s.startsWith("true", p)) {
                p += 4;
                return Boolean.TRUE;
            }
            if (s.startsWith("false", p)) {
                p += 5;
                return Boolean.FALSE;
            }
            if (s.startsWith("null", p)) {
                p += 4;
                return null;
            }
            int st = p;
            while (p < s.length() && "+-0123456789.eE".indexOf(s.charAt(p)) >= 0) p++;
            return Double.valueOf(s.substring(st, p));
        }

        private String str() {
            expect('"');
            StringBuilder sb = new StringBuilder();
            while (true) {
                char c = s.charAt(p++);
                if (c == '"') break;
                if (c == '\\') {
                    char e = s.charAt(p++);
                    switch (e) {
                        case 'n': sb.append('\n'); break;
                        case 'r': sb.append('\r'); break;
                        case 't': sb.append('\t'); break;
                        case 'b': sb.append('\b'); break;
                        case 'f': sb.append('\f'); break;
                        case 'u':
                            sb.append((char) Integer.parseInt(s.substring(p, p + 4), 16));
                            p += 4;
                            break;
                        default: sb.append(e);
                    }
                } else {
                    sb.append(c);
                }
            }
            return sb.toString();
        }
    }
}
