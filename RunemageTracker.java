package runemage;

import com.mythicscape.batclient.interfaces.BatClientPlugin;
import com.mythicscape.batclient.interfaces.BatWindow;
import com.mythicscape.batclient.interfaces.ClientGUI;

import javax.swing.BorderFactory;
import javax.swing.Box;
import javax.swing.BoxLayout;
import javax.swing.ButtonGroup;
import javax.swing.DefaultListModel;
import javax.swing.JButton;
import javax.swing.JComboBox;
import javax.swing.JComponent;
import javax.swing.JLabel;
import javax.swing.JList;
import javax.swing.JPanel;
import javax.swing.JScrollPane;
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
import java.util.ArrayList;
import java.util.Deque;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;

/**
 * Runemage chant tracker for the BatMUD client (Batclient).
 *
 * Steps through every base rune (separate tabs) + 3 other runes combination (order does not
 * matter I hope), lets you mark each as no effect / works / skipped, saves after every
 * action, and can send the chant to the game when YOU press "Send chant".
 * It never sends anything on its own.
 *
 * The save file (runemage_progress.json) has the same format as my earlier 
 * Python tracker, so progress can be shared between the two.
 * 
 * This code is based on a previous python project by me and
 * Claude AI helped me convert it to Java.
 *
 * This program lacks rune meanings (eg. runeX=fire, runeY=area) which makes
 *  research slower.
 * The runes are stored in variables (BASES, RUNES), so you need to replace
 * those with your own before building.
 */
public class RunemageTracker extends BatClientPlugin {

    static final String[] BASES = {"Ean", "Imoe", "Zkalyne"};
    static final String[] RUNES = {
        "Axia", "Brethane", "Carr", "Cera", "Damar", "Drylousp", "Dun", "Dym",
        "Eequex", "Ezry", "Frayronal", "Gedan", "Haed", "Hafr", "Ialiath", "Iasp",
        "Ienush", "Jar", "Lydra", "Mychen", "Mygho", "Namar", "Nevy", "Nye", "Nyr",
        "Ofywop", "Oodra", "Pax", "Pechies", "Pleana", "Qeo", "Qzaekwark",
        "Raekhyma", "Tacie", "Tayraen", "Torysh", "Velotraz", "Via", "Vozy",
        "Weixian", "Ylir", "Ymana"};
    static final int[][] COMBOS;
    static final Map<Integer, Integer> INDEX = new HashMap<Integer, Integer>();
    static final int TOTAL;

    static {
        List<int[]> l = new ArrayList<int[]>();
        int n = RUNES.length;
        for (int a = 0; a < n; a++)
            for (int b = a + 1; b < n; b++)
                for (int c = b + 1; c < n; c++) {
                    INDEX.put(key(a, b, c), l.size());
                    l.add(new int[]{a, b, c});
                }
        COMBOS = l.toArray(new int[0][]);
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
        Object b = root.get("base");
        for (int i = 0; i < BASES.length; i++) if (BASES[i].equals(b)) base = i;
        Object t = root.get("template");
        if (t instanceof String && ((String) t).length() > 0) template = (String) t;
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
        return sb.append("}}").toString();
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
        int i = cur[base];
        hist.push(new Object[]{base, i, res.get(base).get(i)});
        res.get(base).put(i, new Rec(st, st == 'w' ? note.trim() : ""));
        int nf = nextFree(base, i + 1);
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

    /** Sends the current chant to the game, once, because the player pressed the button. */
    void sendChant() {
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
    private void buildUi() {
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
                int n = nextFree(base, cur[base] + 1);
                if (n >= 0) {
                    cur[base] = n;
                    save();
                }
            }
        }));
        root.add(jumpBtns);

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
            window.newTab("Runes", outer);
            window.setVisible(true);
        } catch (Throwable t) {
            status = "Could not create window: " + t;
        }
        refresh();
    }

    private void goTo() {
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
