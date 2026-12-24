package com.zaka.appweb;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;

/** Result of one control action, ready to be rendered into Telegram. */
public final class Reply {

    public String toast;                       // popup on the button
    public String text;                        // message text (optional)
    public List<List<Map<String, Object>>> kb; // inline keyboard rows (optional)
    public byte[] file;                        // file to upload (optional)
    public String fileName;
    public String kind = "doc";                // photo | voice | audio | doc

    public Reply() {
    }

    public static Reply toast(String t) {
        Reply r = new Reply();
        r.toast = t;
        return r;
    }

    public static Reply msg(String t) {
        Reply r = new Reply();
        r.text = t;
        return r;
    }

    public static Reply msg(String t, List<List<Map<String, Object>>> kb) {
        Reply r = new Reply();
        r.text = t;
        r.kb = kb;
        return r;
    }

    public static Reply file(byte[] data, String name, String kind, String caption) {
        Reply r = new Reply();
        r.file = data;
        r.fileName = name;
        r.kind = kind;
        r.text = caption;
        return r;
    }

    public static Reply err(String t) {
        Reply r = new Reply();
        r.toast = "⚠️ " + t;
        r.text = "⚠️ " + t;
        return r;
    }

    // ---- keyboard helpers -------------------------------------------------

    public static List<Map<String, Object>> row(String label, String op) {
        List<Map<String, Object>> r = new ArrayList<Map<String, Object>>();
        r.add(btn(label, op));
        return r;
    }

    public static List<Map<String, Object>> row(String l1, String o1, String l2, String o2) {
        List<Map<String, Object>> r = new ArrayList<Map<String, Object>>();
        r.add(btn(l1, o1));
        r.add(btn(l2, o2));
        return r;
    }

    public static Map<String, Object> btn(String label, String op) {
        Map<String, Object> b = new java.util.LinkedHashMap<String, Object>();
        b.put("text", label);
        b.put("callback_data", op);
        return b;
    }

    public static List<List<Map<String, Object>>> kb(List<Map<String, Object>>... rows) {
        List<List<Map<String, Object>>> out = new ArrayList<List<Map<String, Object>>>();
        for (List<Map<String, Object>> r : rows) {
            if (r != null && !r.isEmpty()) {
                out.add(r);
            }
        }
        return out;
    }
}
