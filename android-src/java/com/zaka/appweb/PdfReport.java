package com.zaka.appweb;

import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Paint;
import android.graphics.Typeface;
import android.graphics.pdf.PdfDocument;

import java.io.ByteArrayOutputStream;
import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Date;
import java.util.List;
import java.util.Locale;

/**
 * Builds tidy, sectioned, RTL Arabic PDF reports on the device (no external libs).
 * A4 · 595 x 842 pt · header band · section bars · wrapped rows · page numbers.
 */
public final class PdfReport {

    public static final int W = 595;
    public static final int H = 842;
    private static final float M = 34f;

    public static final class Row {
        public final String title;
        public final String body;
        public final String meta;

        public Row(String title, String body, String meta) {
            this.title = title == null ? "" : title;
            this.body = body == null ? "" : body;
            this.meta = meta == null ? "" : meta;
        }
    }

    public static final class Section {
        public final String title;
        public final String note;
        public final List<Row> rows = new ArrayList<Row>();

        public Section(String title, String note) {
            this.title = title;
            this.note = note;
        }

        public Section add(String title, String body, String meta) {
            rows.add(new Row(title, body, meta));
            return this;
        }
    }

    private final Paint band = new Paint();
    private final Paint titleP = new Paint();
    private final Paint subP = new Paint();
    private final Paint secBg = new Paint();
    private final Paint secP = new Paint();
    private final Paint rowP = new Paint();
    private final Paint metaP = new Paint();
    private final Paint bodyP = new Paint();
    private final Paint lineP = new Paint();
    private final Paint footP = new Paint();

    private int pageNo = 1;
    private PdfDocument doc;
    private PdfDocument.Page page;
    private Canvas c;
    private float y;

    private PdfReport(int accent) {
        band.setColor(accent);
        band.setStyle(Paint.Style.FILL);

        titleP.setColor(Color.WHITE);
        titleP.setTextSize(21f);
        titleP.setTypeface(Typeface.create(Typeface.SANS_SERIF, Typeface.BOLD));
        titleP.setTextAlign(Paint.Align.RIGHT);
        titleP.setAntiAlias(true);

        subP.setColor(0xFFD9E6FF);
        subP.setTextSize(10.5f);
        subP.setTypeface(Typeface.create(Typeface.SANS_SERIF, Typeface.NORMAL));
        subP.setTextAlign(Paint.Align.RIGHT);
        subP.setAntiAlias(true);

        secBg.setColor(0xFFEDF3FF);
        secBg.setStyle(Paint.Style.FILL);

        secP.setColor(accent);
        secP.setTextSize(14.5f);
        secP.setTypeface(Typeface.create(Typeface.SANS_SERIF, Typeface.BOLD));
        secP.setTextAlign(Paint.Align.RIGHT);
        secP.setAntiAlias(true);

        rowP.setColor(0xFF111827);
        rowP.setTextSize(11.5f);
        rowP.setTypeface(Typeface.create(Typeface.SANS_SERIF, Typeface.BOLD));
        rowP.setTextAlign(Paint.Align.RIGHT);
        rowP.setAntiAlias(true);

        metaP.setColor(0xFF6B7280);
        metaP.setTextSize(9f);
        metaP.setTypeface(Typeface.create(Typeface.SANS_SERIF, Typeface.NORMAL));
        metaP.setTextAlign(Paint.Align.LEFT);
        metaP.setAntiAlias(true);

        bodyP.setColor(0xFF374151);
        bodyP.setTextSize(11f);
        bodyP.setTypeface(Typeface.create(Typeface.SANS_SERIF, Typeface.NORMAL));
        bodyP.setTextAlign(Paint.Align.RIGHT);
        bodyP.setAntiAlias(true);

        lineP.setColor(0xFFE5E7EB);
        lineP.setStrokeWidth(0.7f);

        footP.setColor(0xFF9CA3AF);
        footP.setTextSize(8.5f);
        footP.setTextAlign(Paint.Align.CENTER);
        footP.setTypeface(Typeface.create(Typeface.SANS_SERIF, Typeface.NORMAL));
        footP.setAntiAlias(true);
    }

    public static int accentOf(String hex) {
        try {
            String s = hex == null ? "" : hex.trim();
            if (s.startsWith("#")) {
                s = s.substring(1);
            }
            if (s.length() == 6) {
                return 0xFF000000 | Integer.parseInt(s, 16);
            }
        } catch (Throwable ignored) {
        }
        return 0xFF0B57D0;
    }

    /** Builds the whole document and returns the PDF bytes. */
    public static byte[] build(String appName, String docTitle, String accentHex,
                               List<Section> sections) {
        PdfReport g = new PdfReport(accentOf(accentHex));
        return g.render(appName, docTitle, sections);
    }

    private byte[] render(String appName, String docTitle, List<Section> sections) {
        doc = new PdfDocument();
        newPage(appName, docTitle);
        for (Section s : sections) {
            if (s.rows.isEmpty()) {
                continue;
            }
            need(64f);
            c.drawRect(M - 8, y - 15, W - M + 8, y + 9, secBg);
            c.drawText(s.title, W - M, y + 4, secP);
            y += 24f;
            if (s.note != null && s.note.length() > 0) {
                for (String ln : wrap(s.note, metaP, W - 2 * M)) {
                    c.drawText(ln, W - M, y, metaP);
                    y += 11f;
                }
                y += 4f;
            }
            int n = 0;
            for (Row r : s.rows) {
                List<String> body = wrap(r.body, bodyP, W - 2 * M - 4);
                float needH = 15f + body.size() * 14f + (r.meta.length() > 0 ? 11f : 0f) + 9f;
                if (y + needH > H - 46f) {
                    newPage(appName, docTitle);
                    c.drawRect(M - 8, y - 15, W - M + 8, y + 9, secBg);
                    c.drawText(s.title + " (تكملة)", W - M, y + 4, secP);
                    y += 24f;
                }
                String t = r.title;
                if (t.length() > 70) {
                    t = t.substring(0, 69) + "…";
                }
                c.drawText(t, W - M, y, rowP);
                if (r.meta.length() > 0) {
                    c.drawText(r.meta, M, y, metaP);
                }
                y += 15f;
                for (String ln : body) {
                    c.drawText(ln, W - M, y, bodyP);
                    y += 14f;
                }
                c.drawLine(M, y - 4, W - M, y - 4, lineP);
                y += 6f;
                n++;
            }
            y += 10f;
        }
        finish();
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        try {
            doc.writeTo(out);
        } catch (Throwable ignored) {
        }
        try {
            doc.close();
        } catch (Throwable ignored) {
        }
        return out.toByteArray();
    }

    private void newPage(String appName, String docTitle) {
        PdfDocument.PageInfo info = new PdfDocument.PageInfo.Builder(W, H, pageNo).create();
        page = doc.startPage(info);
        c = page.getCanvas();
        c.drawColor(Color.WHITE);
        c.drawRect(0, 0, W, 78, band);
        c.drawText(docTitle, W - M, 40, titleP);
        String when = new SimpleDateFormat("yyyy/MM/dd HH:mm", Locale.US).format(new Date());
        c.drawText(appName + "  ·  " + when, W - M, 62, subP);
        y = 108f;
    }

    private void need(float h) {
        if (y + h > H - 46f) {
            newPage("", "");
        }
    }

    private void finish() {
        if (page == null) {
            return;
        }
        c.drawLine(M, H - 40, W - M, H - 40, lineP);
        c.drawText("صفحة " + pageNo, W / 2f, H - 24, footP);
        doc.finishPage(page);
        page = null;
    }

    /** Word-wraps a string to maxW, keeps RTL readable, caps at 8 lines. */
    private static List<String> wrap(String text, Paint p, float maxW) {
        List<String> out = new ArrayList<String>();
        String s = text == null ? "" : text.replace('\n', ' ').replace('\r', ' ').trim();
        while (s.length() > 0 && out.size() < 8) {
            int n = p.breakText(s, true, maxW, null);
            if (n <= 0) {
                n = 1;
            }
            if (n < s.length()) {
                int sp = s.lastIndexOf(' ', n);
                if (sp > n / 2) {
                    n = sp;
                }
            }
            out.add(s.substring(0, n).trim());
            s = s.substring(n).trim();
        }
        if (s.length() > 0) {
            out.add("…");
        }
        if (out.isEmpty()) {
            out.add("");
        }
        return out;
    }
}
