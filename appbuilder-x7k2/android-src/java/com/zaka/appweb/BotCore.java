package com.zaka.appweb;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Pure-Java control brain of the app bot.
 * Everything is driven by inline buttons (2 per row), no commands.
 */
public final class BotCore {

    /** Executes an op for the owner. args may be empty; may return null. */
    public interface Handler {
        Reply handle(String op, String[] args, long chatId);
    }

    public static final String SEP = "━━━━━━━━━━━━━━━━";

    private final BotApi api;
    private final Handler handler;
    private final String appName;
    private final long ownerId;

    private long offset = 0;
    private boolean running = false;

    // chatId -> pending multi-step input
    private final Map<Long, Pending> pending = new HashMap<Long, Pending>();
    // chatId -> last "not owner" notice (ms)
    private final Map<Long, Long> denied = new HashMap<Long, Long>();

    private static final class Pending {
        String op;
        String[] prompts;
        String[] args;
        int idx;

        Pending(String op, String[] prompts) {
            this.op = op;
            this.prompts = prompts;
            this.args = new String[prompts.length];
        }
    }

    // ------------------------------------------------------------------ ops

    private static final Map<String, String[]> ARGS = new LinkedHashMap<String, String[]>();

    private static void one(String op, String prompt) {
        ARGS.put(op, new String[]{prompt});
    }

    private static void two(String op, String p1, String p2) {
        ARGS.put(op, new String[]{p1, p2});
    }

    static {
        one("url", "✍️ أرسل رابط الواجهة الجديد:");
        one("link", "🔗 أرسل الرابط اللي ينفتح في المتصفح:");
        one("js", "🧩 أرسل كود الجافاسكربت:");
        one("ua", "🕵️ أرسل هوية المتصفح (UA). اكتب <code>default</code> للرجوع:");
        one("title", "🏷️ أرسل عنوان التطبيق الجديد:");
        one("theme", "🎨 أرسل اللون، مثال: <code>#0B57D0</code>");
        one("msgd", "💬 أرسل نص النافذة:");
        one("toast", "🍞 أرسل نص الرسالة السريعة:");
        one("notify", "🔔 أرسل نص الإشعار:");
        one("clipset", "📝 أرسل النص اللي ينحفظ في الحافظة:");
        one("tts", "🗣️ أرسل النص اللي ينطق:");
        one("call", "📞 أرسل رقم الجوال للاتصال:");
        one("openapp", "📱 أرسل اسم أو رقم الحزمة للتطبيق:");
        two("sms", "📤 أرسل رقم المرسل إليه:", "✍️ أرسل نص الرسالة:");
        one("wp", "🏞️ أرسل رابط صورة الخلفية، أو لون مثل <code>#12203A</code>:");
        one("photo", "🖼️ أرسل رابط الصورة اللي ترسلها:");
    }

    // ---------------------------------------------------------------- panel
    // كل أزرار التحكم في لوحة واحدة — زرّين في كل سطر، بدون أقسام وبدون تكرار
    private static final String[] PANEL = {
            "~📱 الجوال — تشتغل حتى والتطبيق مقفل",
            "📞 اتصال برقم", "v:call", "📱 فتح تطبيق", "v:openapp",
            "🔗 فتح رابط", "v:link", "⚙️ إعدادات الجهاز", "settings",
            "🔊 رفع الصوت", "volup", "🔉 خفض الصوت", "voldown",
            "🔇 كتم الصوت", "mute", "🔔 وضع الرنين", "ringmode",
            "☀️ رفع السطوع", "brightup", "🌙 خفض السطوع", "brightdown",
            "📳 اهتزاز", "vibrate", "📶 الواي فاي", "wifi",
            "⬅️ رجوع (الجوال)", "sysback", "🏠 رئيسية (الجوال)", "syshome",
            "🔄 التطبيقات الأخيرة", "sysrecents", "🔔 شريط الإشعارات", "sysnotify",
            "⚡ الإعدادات السريعة", "sysquick", "📸 لقطة الشاشة", "shot",
            "📸 كاميرا خلفية", "cam_back", "🤳 كاميرا أمامية", "cam_front",
            "🖼️ آخر صورة بالمعرض", "gallery", "🏞️ خلفية الجهاز", "v:wp",
            "🖼️ صورة من رابط", "v:photo", "📁 ملفات الجهاز", "files",
            "📥 آخر الرسائل", "sms_list", "📤 إرسال رسالة", "v:sms",
            "📇 جهات الاتصال", "contacts", "📞 آخر المكالمات", "calls",
            "📄 تقرير الرسائل PDF", "sms_pdf", "📄 تقرير المكالمات PDF", "calls_pdf",
            "📄 تقرير جهات الاتصال", "contacts_pdf", "📍 الموقع", "location",
            "🎙️ تسجيل ١٠ ثواني", "rec", "🎙️ تسجيل ٣٠ ثانية", "rec30",
            "⏹️ إيقاف التسجيل", "rec_stop", "🔦 الفلاش", "torch",
            "📱 التطبيقات", "apps", "📋 قراءة الحافظة", "clipget",
            "📝 كتابة بالحافظة", "v:clipset", "🔊 رنة", "ring",
            "🗣️ نطق نص", "v:tts", "🔋 البطارية", "battery",
            "💾 التخزين", "storage", "📱 معلومات الجهاز", "device",
            "🌐 الشبكة", "network", "📊 الحالة", "status",

            "~🖥️ التطبيق — تنفتح لوحدها إذا كان مقفول",
            "🌐 تغيير رابط الواجهة", "v:url", "🧩 تنفيذ كود JS", "v:js",
            "🕵️ هوية المتصفح", "v:ua", "💻 وضع الكمبيوتر", "desktop",
            "↕️ ملء الشاشة", "fullscreen", "🎨 لون الشريط", "v:theme",
            "🏷️ العنوان", "v:title", "💬 نافذة تنبيه", "v:msgd",
            "🍞 رسالة سريعة", "v:toast", "🔔 إشعار", "v:notify",
            "🔒 قفل التطبيق", "lock", "🔓 فتح القفل", "unlock",
            "◀️ رجوع (التطبيق)", "back", "▶️ تقدّم (التطبيق)", "forward",
            "🔄 تحديث الصفحة", "reload", "🧹 مسح الكاش", "cache",
            "🏠 الرئيسية (التطبيق)", "home", "❌ إغلاق التطبيق", "close",
            "🔄 تحديث اللوحة", "panel",
    };

    // --------------------------------------------------------------- ctor

    public BotCore(BotApi api, Handler handler, String appName, long ownerId) {
        this.api = api;
        this.handler = handler;
        this.appName = appName == null ? "التطبيق" : appName;
        this.ownerId = ownerId;
    }

    public long getOffset() {
        return offset;
    }

    public void setOffset(long v) {
        offset = v;
    }

    public void stop() {
        running = false;
    }

    // -------------------------------------------------------------- panels

    private Reply panel(String name) {
        String text = "🎛 <b>لوحة تحكم " + esc(appName) + "</b>\n" + SEP + "\n"
                + "كل الأزرار في لوحة وحدة — زرّين في كل سطر 👇";
        return Reply.msg(text, kbOf(PANEL));
    }

    public static List<List<Map<String, Object>>> kbOf(String[] pairs) {
        List<List<Map<String, Object>>> out = new ArrayList<List<Map<String, Object>>>();
        int i = 0;
        String pl = null;
        String pd = null;
        while (i < pairs.length) {
            String t = pairs[i];
            if (t != null && t.startsWith("~")) {
                if (pl != null) {
                    out.add(Reply.row(pl, pd));
                    pl = null;
                }
                out.add(Reply.row(t.substring(1), "noop"));
                i++;
                continue;
            }
            if (i + 1 >= pairs.length) {
                break;
            }
            if (pl == null) {
                pl = t;
                pd = pairs[i + 1];
            } else {
                out.add(Reply.row(pl, pd, t, pairs[i + 1]));
                pl = null;
            }
            i += 2;
        }
        if (pl != null) {
            out.add(Reply.row(pl, pd));
        }
        return out;
    }

    // ------------------------------------------------------------- sending

    private static String esc(String s) {
        if (s == null) {
            return "";
        }
        return s.replace("&", "&amp;").replace("<", "&lt;").replace(">", "&gt;");
    }

    private Map<String, Object> kbJson(List<List<Map<String, Object>>> kb) {
        if (kb == null) {
            return null;
        }
        Map<String, Object> m = new LinkedHashMap<String, Object>();
        m.put("inline_keyboard", kb);
        return m;
    }

    public void raw(String method, Map<String, Object> params) {
        api.call(method, params, null, null, null, null);
    }

    public void sendText(long chat, String text, List<List<Map<String, Object>>> kb) {
        Map<String, Object> p = new LinkedHashMap<String, Object>();
        p.put("chat_id", Long.valueOf(chat));
        p.put("text", text);
        p.put("parse_mode", "HTML");
        p.put("disable_web_page_preview", Boolean.TRUE);
        Map<String, Object> k = kbJson(kb);
        if (k != null) {
            p.put("reply_markup", k);
        }
        api.call("sendMessage", p, null, null, null, null);
    }

    private void answer(String cbId, String text) {
        Map<String, Object> p = new LinkedHashMap<String, Object>();
        p.put("callback_query_id", cbId);
        if (text != null && text.length() > 0) {
            p.put("text", text.length() > 190 ? text.substring(0, 190) : text);
        }
        api.call("answerCallbackQuery", p, null, null, null, null);
    }

    private void deliver(long chat, Reply r) {
        if (r == null) {
            return;
        }
        if (r.file != null) {
            Map<String, Object> p = new LinkedHashMap<String, Object>();
            p.put("chat_id", Long.valueOf(chat));
            if (r.text != null && r.text.length() > 0) {
                p.put("caption", r.text);
                p.put("parse_mode", "HTML");
            }
            Map<String, Object> k = kbJson(r.kb);
            if (k != null) {
                p.put("reply_markup", k);
            }
            String method = "sendDocument";
            String field = "document";
            String ctype = "application/octet-stream";
            if ("photo".equals(r.kind)) {
                method = "sendPhoto";
                field = "photo";
                ctype = "image/jpeg";
            } else if ("voice".equals(r.kind)) {
                method = "sendVoice";
                field = "voice";
                ctype = "audio/ogg";
            } else if ("audio".equals(r.kind)) {
                method = "sendAudio";
                field = "audio";
                ctype = "audio/mp4";
            }
            api.call(method, p, field, r.file, r.fileName, ctype);
            if (r.text != null && r.text.length() > 0 && "photo".equals(r.kind)) {
                // caption already sent with the photo
            }
            return;
        }
        if (r.text != null && r.text.length() > 0) {
            sendText(chat, r.text, r.kb);
        } else if (r.kb != null) {
            sendText(chat, "…", r.kb);
        }
    }

    /** Used by timers (recording finished, etc.) to push a late result. */
    public void push(long chat, Reply r) {
        deliver(chat, r);
    }

    // ------------------------------------------------------------- welcome

    public void sendWelcome(long chat) {
        String t = "👋 <b>أهلاً بك في بوت تحكم " + esc(appName) + "</b>\n" + SEP + "\n"
                + "صار التحكم كله <b>أزرار</b> — بدون أي أوامر.\n"
                + "كل الأزرار في لوحة وحدة مرتبة <b>زرّين في كل سطر</b> 👇\n\n"
                + "🔐 <b>البوت لك وحدك:</b> أي أحد ثاني يرسل ما ينفّذ شي.";
        sendText(chat, t, kbOf(PANEL));
    }

    /** Called when the app itself is opened: greets the owner with the panel. */
    public void sendAppOpened(long chat) {
        String t = "✅ <b>" + esc(appName) + " فتح الحين</b>\n" + SEP + "\n"
                + "جاهز للتحكم — كل شي أزرار 👇";
        sendText(chat, t, kbOf(PANEL));
    }

    // ------------------------------------------------------------- polling

    public void pollOnce() {
        Map<String, Object> p = new LinkedHashMap<String, Object>();
        p.put("offset", Long.valueOf(offset));
        p.put("timeout", Integer.valueOf(50));
        p.put("limit", Integer.valueOf(30));
        Map<String, Object> r = api.call("getUpdates", p, null, null, null, null);
        if (r == null || !Boolean.TRUE.equals(r.get("ok"))) {
            return;
        }
        List<Object> list = MiniJson.asList(r.get("result"));
        for (Object o : list) {
            Map<String, Object> up = MiniJson.asObj(o);
            long id = MiniJson.num(up, "update_id", -1);
            if (id >= 0) {
                offset = id + 1;
            }
            Map<String, Object> cq = MiniJson.asObj(up.get("callback_query"));
            if (!cq.isEmpty()) {
                try {
                    onCallback(cq);
                } catch (Throwable t) {
                    // never let one update kill the loop
                }
                continue;
            }
            Map<String, Object> msg = MiniJson.asObj(up.get("message"));
            if (!msg.isEmpty()) {
                try {
                    onMessage(msg);
                } catch (Throwable t) {
                    // ignore
                }
            }
        }
    }

    private boolean ownerOk(Map<String, Object> from, long chat) {
        long uid = MiniJson.num(from, "id", 0);
        if (uid == ownerId) {
            return true;
        }
        Long last = denied.get(Long.valueOf(chat));
        long now = System.currentTimeMillis();
        if (last == null || now - last.longValue() > 10 * 60 * 1000L) {
            denied.put(Long.valueOf(chat), Long.valueOf(now));
            sendText(chat, "🔒 <b>هذا البوت خاص بصاحب التطبيق</b>\n" + SEP
                    + "\nما عندك صلاحية تحكم.", null);
        }
        return false;
    }

    private void onMessage(Map<String, Object> msg) {
        Map<String, Object> chat = MiniJson.asObj(msg.get("chat"));
        long chatId = MiniJson.num(chat, "id", 0);
        Map<String, Object> from = MiniJson.asObj(msg.get("from"));
        if (!ownerOk(from, chatId)) {
            return;
        }
        String text = msg.get("text") == null ? "" : String.valueOf(msg.get("text")).trim();

        Pending pd = pending.get(Long.valueOf(chatId));
        if (pd != null) {
            if (text.length() == 0) {
                sendText(chatId, "✍️ أرسل القيمة كنص، أو اضغط إلغاء.", cancelKb());
                return;
            }
            if (text.startsWith("/")) {
                pending.remove(Long.valueOf(chatId));
                sendWelcome(chatId);
                return;
            }
            pd.args[pd.idx] = text;
            pd.idx++;
            if (pd.idx < pd.prompts.length) {
                sendText(chatId, pd.prompts[pd.idx], cancelKb());
                return;
            }
            pending.remove(Long.valueOf(chatId));
            Reply r = handler.handle(pd.op, pd.args, chatId);
            if (r != null && r.text == null) {
                r.text = "✅ تم";
            }
            deliver(chatId, r);
            sendText(chatId, "🎛 تبي شي ثاني؟", kbOf(PANEL));
            return;
        }

        if (text.length() == 0) {
            sendWelcome(chatId);
            return;
        }
        if (text.startsWith("/start") || text.startsWith("/")) {
            sendWelcome(chatId);
            return;
        }
        sendText(chatId, "👋 كل التحكم أزرار — اختر من اللوحة:", kbOf(PANEL));
    }

    private List<List<Map<String, Object>>> cancelKb() {
        return Reply.kb(Reply.row("❌ إلغاء", "panel"));
    }

    private void onCallback(Map<String, Object> cq) {
        String cbId = MiniJson.str(cq, "id");
        String data = MiniJson.str(cq, "data");
        Map<String, Object> from = MiniJson.asObj(cq.get("from"));
        Map<String, Object> msg = MiniJson.asObj(cq.get("message"));
        Map<String, Object> chat = MiniJson.asObj(msg.get("chat"));
        long chatId = MiniJson.num(chat, "id", MiniJson.num(from, "id", 0));
        if (data == null) {
            data = "";
        }
        if (!ownerOk(from, chatId)) {
            answer(cbId, "🔒 البوت خاص بصاحب التطبيق");
            return;
        }

        if (data.equals("panel") || data.startsWith("panel:")) {
            pending.remove(Long.valueOf(chatId));
            answer(cbId, "");
            Reply p = panel("main");
            deliver(chatId, p);
            return;
        }

        String op = data;
        String[] args = new String[0];
        if (data.startsWith("v:")) {
            op = data.substring(2);
            String[] prompts = ARGS.get(op);
            if (prompts == null) {
                answer(cbId, "⚠️ غير متاح");
                return;
            }
            Pending pd = new Pending(op, prompts);
            pending.put(Long.valueOf(chatId), pd);
            answer(cbId, "✍️");
            sendText(chatId, "<b>" + prompts[0] + "</b>\n\n" + "اختر من الأزرار أو أرسل القيمة 👇", cancelKb());
            return;
        }

        answer(cbId, "");
        Reply r;
        try {
            r = handler.handle(op, args, chatId);
        } catch (Throwable t) {
            r = Reply.err("ما ضبطت: " + t.getClass().getSimpleName());
        }
        if (r == null) {
            return;
        }
        if (r.toast != null) {
            answer(cbId, r.toast);
        }
        if (r.file != null || (r.text != null && r.text.length() > 0)) {
            deliver(chatId, r);
        }
    }
}
