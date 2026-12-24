#!/usr/bin/env python3
# -*- coding: utf-8 -*-
"""
Zaka App Builder Bot
يبني تطبيق أندرويد (APK) من: الاسم + الأيقونة + رابط الواجهة + توكن البوت.
الأيقونة والتوكن يبقيان في الذاكرة، وملف الـ APK يُحفظ بعد البناء عشان تقدر ترسله مرة ثانية.
"""
import json
import os
import random
import re
import shutil
import string
import sys
import tempfile
import threading
import time
import traceback
import urllib.error
import urllib.parse
import urllib.request
import uuid
from http.server import BaseHTTPRequestHandler, HTTPServer

HERE = os.path.dirname(os.path.abspath(__file__))
sys.path.insert(0, HERE)

import apkbuild  # noqa: E402

TOKEN = os.environ.get("BOT_TOKEN", "").strip()
if not TOKEN:
    env_path = os.path.join(HERE, "bot.env")
    if os.path.exists(env_path):
        for line in open(env_path, encoding="utf-8"):
            line = line.strip()
            if line.startswith("BOT_TOKEN="):
                TOKEN = line.split("=", 1)[1].strip().strip('"').strip("'")
API = "https://api.telegram.org/bot%s/" % TOKEN

SESSIONS = {}          # uid -> dict
SESS_LOCK = threading.Lock()
TEMP_DIR = tempfile.mkdtemp(prefix="zaka_builder_")
BUILDS_DIR = os.path.join(HERE, "builds")
os.makedirs(BUILDS_DIR, exist_ok=True)


# --------------------------------------------------------------------------
# Telegram helpers
# --------------------------------------------------------------------------
def _post(method, params, files=None, timeout=70):
    if files is None:
        data = json.dumps(params).encode("utf-8")
        req = urllib.request.Request(API + method, data=data,
                                     headers={"Content-Type": "application/json"})
    else:
        boundary = "----zaka" + uuid.uuid4().hex
        body = b""
        for k, v in params.items():
            body += ("--%s\r\nContent-Disposition: form-data; name=\"%s\"\r\n\r\n%s\r\n"
                     % (boundary, k, v)).encode("utf-8")
        for k, (fname, fbytes, ctype) in files.items():
            body += ("--%s\r\nContent-Disposition: form-data; name=\"%s\"; filename=\"%s\"\r\n"
                     "Content-Type: %s\r\n\r\n" % (boundary, k, fname, ctype)).encode("utf-8")
            body += fbytes + b"\r\n"
        body += ("--%s--\r\n" % boundary).encode("utf-8")
        req = urllib.request.Request(API + method, data=body,
                                     headers={"Content-Type":
                                              "multipart/form-data; boundary=" + boundary})
    try:
        with urllib.request.urlopen(req, timeout=timeout) as r:
            return json.loads(r.read().decode("utf-8"))
    except urllib.error.HTTPError as e:
        try:
            return json.loads(e.read().decode("utf-8"))
        except Exception:
            return {"ok": False, "description": str(e)}
    except Exception as e:
        return {"ok": False, "description": str(e)}


def send(chat_id, text, kb=None, md="HTML"):
    p = {"chat_id": chat_id, "text": text, "parse_mode": md,
         "disable_web_page_preview": True}
    if kb is not None:
        p["reply_markup"] = {"inline_keyboard": kb}
    return _post("sendMessage", p)


def edit(chat_id, msg_id, text, kb=None):
    p = {"chat_id": chat_id, "message_id": msg_id, "text": text,
         "parse_mode": "HTML", "disable_web_page_preview": True}
    if kb is not None:
        p["reply_markup"] = {"inline_keyboard": kb}
    return _post("editMessageText", p)


def answer_cb(cb_id, text=""):
    return _post("answerCallbackQuery", {"callback_query_id": cb_id, "text": text})


def get_file_bytes(file_id):
    r = _post("getFile", {"file_id": file_id})
    if not r.get("ok"):
        return None
    path = r["result"]["file_path"]
    url = ("https://api.telegram.org/file/bot%s/%s" % (TOKEN, path))
    try:
        with urllib.request.urlopen(url, timeout=60) as f:
            return f.read()
    except Exception:
        return None


def delete_message(chat_id, msg_id):
    _post("deleteMessage", {"chat_id": chat_id, "message_id": msg_id})


# --------------------------------------------------------------------------
# UI texts
# --------------------------------------------------------------------------
B = "━━━━━━━━━━━━━━━━"

WELCOME = (
    "🏗️ <b>بوت بناء التطبيقات</b>\n" + B + "\n"
    "أحوّل أي موقع أو رابط إلى <b>تطبيق أندرويد كامل</b> خلال دقيقة ✅\n\n"
    "👋 <b>أهلاً بك</b>\n"
    "١ اضغط زر البناء\n"
    "٢ اسم التطبيق\n"
    "٣ الأيقونة\n"
    "٤ رابط الواجهة\n"
    "٥ توكن بوتك من @BotFather\n\n"
    "🎛 <b>وبعد التثبيت</b> تتحكم بالجوال كله من بوتك:\n"
    "كل شي <b>أزرار مرتبة</b> — زرّين في كل سطر، بدون أي أوامر، وتشتغل حتى والتطبيق مقفل:\n"
    "📞 اتصال · 📱 فتح تطبيق · 🔗 فتح رابط · ⚙️ إعدادات الجهاز\n"
    "🔊 الصوت · ☀️ السطوع · 📳 اهتزاز · 📶 الواي فاي · 🔔 الرنين\n"
    "⬅️ رجوع ورئيسية والتطبيقات الأخيرة (أزرار الجوال نفسها)\n"
    "📸 كاميرا · 📁 ملفات · 🎙️ تسجيل صوت · ✉️ رسائل · 📇 جهات اتصال · 📍 موقع\n\n"
    "🔐 <b>البوت لك وحدك:</b> أي أحد ثاني ما ينفّذ شي.\n"
    "🔑 أول ما تفتح التطبيق يعطيك الصلاحيات — اضغط «سماح» + الظهور فوق التطبيقات + تعديل إعدادات النظام + إمكانية الوصول."
)

BTN_AGAIN = [
    [{"text": "🏗️ تطبيق جديد", "callback_data": "new"},
     {"text": "📱 تطبيقاتي", "callback_data": "apps"}],
    [{"text": "🎛 كيف أتحكم", "callback_data": "cmds"},
     {"text": "❓ طريقة الاستخدام", "callback_data": "help"}],
]


def kb_cancel(back=None):
    row = []
    if back:
        row.append({"text": "⬅️ رجوع", "callback_data": "back"})
    row.append({"text": "❌ إلغاء", "callback_data": "cancel"})
    return [row]


HELP = (
    "🧭 <b>طريقة الاستخدام</b>\n" + B + "\n"
    "اضغط زر «بناء تطبيق جديد» 👇\n"
    "بعدها يطلب منك أربع أشياء بالترتيب:\n"
    "١ اسم التطبيق\n"
    "٢ صورة الأيقونة\n"
    "٣ رابط الموقع\n"
    "٤ توكن بوتك من @BotFather\n\n"
    "بعد البناء تستلم ملف APK جاهز للتثبيت 📦\n"
    "أول ما تفتح التطبيق: يعطيك <b>كل الصلاحيات</b> — اضغط «سماح» لكل واحدة.\n\n"
    "🎛 <b>التحكم داخل التطبيق كله أزرار</b> — بدون أوامر."
)


def cmds_text():
    return (
        "🎛 <b>التحكم صار أزرار بس</b>\n" + B + "\n"
        "افتح بوت تطبيقك واكتب /start — تطلع لك اللوحة:\n\n"
        "🌐 <b>التصفح</b> — تغيير الرابط · فتح رابط · رجوع وتقدّم · تحديث · الرئيسية\n"
        "🎨 <b>الشكل</b> — العنوان · لون الشريط · نافذة تنبيه · رسالة سريعة · إشعار\n"
        "📱 <b>الجوال (تشتغل برا التطبيق)</b> — اتصال · فتح تطبيق · فتح رابط · جهات الاتصال · كاميرا · ملفات\n"
        "🔊 <b>أزرار الجوال</b> — رفع وخفض الصوت · كتم · رنين · رفع وخفض السطوع · اهتزاز · واي فاي · إعدادات\n"
        "⬅️ <b>أزرار النظام</b> — رجوع · رئيسية · التطبيقات الأخيرة · شريط الإشعارات\n"
        "✉️ <b>الرسائل</b> — آخر الرسائل · إرسال رسالة · جهات الاتصال · اتصال · نطق · موقع\n"
        "🔔 <b>التحكم</b> — قفل وفتح · لقطة شاشة · حالة التطبيق\n"
        "📊 <b>النظام</b> — بطارية · تخزين · شبكة · معلومات الجهاز\n\n"
        "✨ كل زر زرّين في السطر، مرتبين، وبدون حفظ أي أمر."
    )


# --------------------------------------------------------------------------
# Flow
# --------------------------------------------------------------------------
def get_sess(uid):
    with SESS_LOCK:
        s = SESSIONS.get(uid)
        if s is None:
            s = {"step": "idle", "name": None, "icon": None, "url": None,
                 "token": None, "bot_user": None, "theme": "#0B57D0",
                 "msg_id": None, "apps": []}
            SESSIONS[uid] = s
        return s


def reset_sess(uid):
    with SESS_LOCK:
        s = SESSIONS.get(uid)
        if s:
            s.update({"step": "idle", "name": None, "icon": None, "url": None,
                      "token": None, "bot_user": None})
            return s
        return get_sess(uid)


def step_name(uid, chat_id):
    s = get_sess(uid)
    s["step"] = "name"
    send(chat_id,
         "1️⃣ <b>اسم التطبيق</b>\n" + B + "\n"
         "اكتب الاسم اللي يظهر تحت الأيقونة في الجهاز.\n"
         "مثال: <code>متجر النور</code>", kb_cancel())


def ask_icon(uid, chat_id):
    get_sess(uid)["step"] = "icon"
    send(chat_id,
         "2️⃣ <b>أيقونة التطبيق</b>\n" + B + "\n"
         "أرسل الصورة الآن كـ <b>صورة</b> (مربعة أفضل شي).\n"
         "بأي مقاس، أنا أقصّها وأجهزها لكل الأحجام.", kb_cancel(True))


def ask_url(uid, chat_id):
    get_sess(uid)["step"] = "url"
    send(chat_id,
         "3️⃣ <b>رابط الواجهة</b>\n" + B + "\n"
         "أرسل رابط الموقع اللي يفتح داخل التطبيق.\n"
         "مثال: <code>https://mysite.com</code>", kb_cancel(True))


def ask_token(uid, chat_id):
    get_sess(uid)["step"] = "token"
    send(chat_id,
         "4️⃣ <b>توكن البوت</b>\n" + B + "\n"
         "افتح @BotFather ← /mybots ← اختر بوتك ← API Token\n"
         "والصق التوكن هنا.\n\n"
         "🔑 هذا البوت هو اللي يتحكم بالتطبيق بعد التثبيت.\n"
         "⚠️ التوكن يُستخدم وقت البناء فقط ولا يُخزَّن عندي.", kb_cancel(True))


def review(chat_id, s):
    s["step"] = "confirm"
    txt = ("5️⃣ <b>مراجعة أخيرة</b>\n" + B + "\n"
           "📱 الاسم: <b>%s</b>\n"
           "🌐 الرابط: <code>%s</code>\n"
           "🤖 البوت: <b>%s</b>\n"
           "🎨 اللون: <code>%s</code>\n\n"
           "كل شي تمام؟ اضغط بناء 👇" % (s["name"], s["url"],
                                          s.get("bot_user") or "—", s["theme"]))
    kb = [
        [{"text": "🚀 ابني التطبيق الآن", "callback_data": "build"}],
        [{"text": "✏️ الاسم", "callback_data": "edit_name"},
         {"text": "🖼 الأيقونة", "callback_data": "edit_icon"}],
        [{"text": "🌐 الرابط", "callback_data": "edit_url"},
         {"text": "🔑 التوكن", "callback_data": "edit_token"}],
        [{"text": "❌ إلغاء", "callback_data": "cancel"}],
    ]
    send(chat_id, txt, kb)


def do_build(chat_id, uid, msg_id):
    s = get_sess(uid)
    if not all([s.get("name"), s.get("icon"), s.get("url"), s.get("token")]):
        send(chat_id, "⚠️ في بيانات ناقصة، خلينا نعيد من البداية.", BTN_START)
        reset_sess(uid)
        return
    s["step"] = "building"
    try:
        edit(chat_id, msg_id,
             "⚙️ <b>جاري البناء…</b>\n" + B + "\n"
             "▰▰▱▱▱▱▱▱ 25% — تجهيز الموارد")
    except Exception:
        pass

    out = os.path.join(BUILDS_DIR, "app_%s_%s.apk" % (uid, uuid.uuid4().hex[:8]))
    try:
        edit(chat_id, msg_id,
             "⚙️ <b>جاري البناء…</b>\n" + B + "\n"
             "▰▰▰▰▱▱▱▱ 50% — تجميع التطبيق وتوقيعه")
    except Exception:
        pass

    try:
        path, pkg = apkbuild.build_apk(
            s["name"], s["icon"], s["url"], s["token"], uid,
            theme=s.get("theme", "#0B57D0"), out_path=out, workdir=TEMP_DIR)
    except Exception:
        traceback.print_exc()
        send(chat_id, "⚠️ صار خطأ أثناء البناء. جرّب مرة ثانية بأمر /new")
        s["step"] = "idle"
        return

    try:
        edit(chat_id, msg_id,
             "⚙️ <b>جاري البناء…</b>\n" + B + "\n"
             "▰▰▰▰▰▰▰▰ 90% — إرسال الملف")
    except Exception:
        pass

    fname = re.sub(r"[^\w\u0600-\u06FF\- ]+", "", s["name"]).strip() or "app"
    fname = fname.replace(" ", "_")[:40] + ".apk"
    with open(path, "rb") as f:
        data = f.read()

    caption = (
        "✅ <b>تطبيقك جاهز</b>\n" + B + "\n"
        "📱 %s\n"
        "📦 الحزمة: <code>%s</code>\n"
        "💾 الحجم: %.1f كيلوبايت\n\n"
        "📲 ثبّته على الجهاز (فعّل «تثبيت من مصادر غير معروفة»)\n\n"
        "🎛 <b>التحكم:</b> افتح محادثة <b>%s</b> واضغط /start\n"
        "تطلع لك لوحة أزرار مرتبة — زرّين في كل سطر، <b>بدون أي أوامر</b>:\n"
        "📸 كاميرا · 📁 ملفات · 🎙️ تسجيل · ✉️ رسائل · 📍 موقع · 🔦 فلاش …\n\n"
        "🔑 أول ما تفتح التطبيق يعطيك كل الصلاحيات — اضغط «سماح» لكل واحدة.\n"
        "🔐 البوت ما ينفّذ شي إلا لك أنت."
        % (s["name"], pkg, len(data) / 1024.0, s.get("bot_user") or "بوتك"))

    r = _post("sendDocument",
              {"chat_id": chat_id, "caption": caption, "parse_mode": "HTML",
               "reply_markup": json.dumps({"inline_keyboard": BTN_AGAIN})},
              files={"document": (fname, data, "application/vnd.android.package-archive")})

    # ---- الملف يبقى محفوظ (ما ينحذف) عشان تقدر ترسله مرة ثانية ----
    s["icon"] = None
    s["token"] = None
    s["step"] = "idle"
    s["last_apk"] = path
    s.setdefault("apps", []).append({"name": s["name"], "pkg": pkg,
                                     "at": int(time.time()), "path": path})

    try:
        edit(chat_id, msg_id, "✅ تم البناء والإرسال. الملف محفوظ، وتقدر تطلبه بزر «تطبيقاتي».")
    except Exception:
        pass

    if not r.get("ok"):
        send(chat_id, "⚠️ الملف اتبنى لكن الإرسال تعطّل، أرسل /new وأعيد المحاولة.")


# --------------------------------------------------------------------------
# Update handling
# --------------------------------------------------------------------------
def send_apps(chat_id, uid):
    """Resend the last built APK (kept on disk) with its info."""
    s = get_sess(uid)
    apps = [a for a in (s.get("apps") or []) if os.path.isfile(a.get("path", ""))]
    if not apps:
        send(chat_id, "📂 ما عندي تطبيقات محفوظة لك حالياً.", BTN_AGAIN)
        return
    last = apps[-1]
    send(chat_id, "📂 <b>تطبيقاتك</b>\n" + B + "\n"
         + "\n".join("• %s — <code>%s</code>" % (a["name"], a["pkg"]) for a in apps[-10:]), BTN_AGAIN)
    with open(last["path"], "rb") as f:
        data = f.read()
    fname = (re.sub(r"[^\w\u0600-\u06FF\- ]+", "", last["name"]).strip() or "app")
    _post("sendDocument",
          {"chat_id": chat_id, "caption": "📦 %s" % last["name"]},
          files={"document": (fname.replace(" ", "_")[:40] + ".apk", data,
                              "application/vnd.android.package-archive")})


def handle_message(msg):
    chat_id = msg["chat"]["id"]
    uid = msg["from"]["id"]
    text = msg.get("text") or ""
    s = get_sess(uid)

    if text.startswith("/"):
        cmd = text.split()[0].lower()
        if cmd in ("/start", "/new"):
            reset_sess(uid)
            send(chat_id, WELCOME, BTN_START)
            return
        if cmd == "/cancel":
            reset_sess(uid)
            send(chat_id, "✅ تم الإلغاء. /new لتبدأ من جديد.", BTN_START)
            return
        if cmd == "/help":
            send(chat_id, HELP, BTN_START)
            return
        if cmd in ("/cmds", "/commands", "/panel"):
            send(chat_id, cmds_text(), BTN_AGAIN)
            return
        if cmd in ("/myapps", "/apps"):
            send_apps(chat_id, uid)
            return
        send(chat_id, "🤖 استخدم /start لبناء تطبيق، أو /help للمساعدة.")
        return

    if s["step"] == "name" and text:
        name = text.strip()[:40]
        if len(name) < 2:
            send(chat_id, "⚠️ الاسم قصير جداً، اكتب اسماً من حرفين على الأقل.")
            return
        s["name"] = name
        ask_icon(uid, chat_id)
        return

    if s["step"] == "url" and text:
        u = text.strip()
        if not re.match(r"^https?://", u, re.I):
            u = "https://" + u
        if "." not in u.split("//", 1)[-1]:
            send(chat_id, "⚠️ الرابط غير صحيح. مثال: https://mysite.com")
            return
        s["url"] = u
        ask_token(uid, chat_id)
        return

    if s["step"] == "token" and text:
        tok = text.strip()
        if not re.match(r"^\d{6,}:[A-Za-z0-9_\-]{30,}$", tok):
            send(chat_id, "⚠️ شكل التوكن غير صحيح. يبدأ بأرقام ثم : ثم حروف.\n"
                          "خذه من @BotFather ← /mybots ← API Token")
            return
        # منع استخدام توكن بوت الصانع نفسه (يصير تعارض ويضيع /start)
        if tok == TOKEN:
            send(chat_id, "⚠️ هذا توكن <b>بوت الصانع نفسه</b> — ما ينفع.\n"
                          "سوّ بوت جديد خاص بتطبيقك من @BotFather ← /newbot،"
                          " وخذ التوكن منه وحطه هنا.")
            return
        # تحقق فعلي من التوكن
        global API
        old_api = API
        API = "https://api.telegram.org/bot%s/" % tok
        r = _post("getMe", {})
        API = old_api
        if not r.get("ok"):
            send(chat_id, "⚠️ التوكن ما اشتغل. تأكد إنك نسخته كامل من @BotFather.")
            return
        # لو في نسخة ثانية ساحبة على نفس التوكن (تطبيق مبني سابق) نوضح للمستخدم
        API2 = "https://api.telegram.org/bot%s/" % tok
        old2 = API
        API = API2
        chk = _post("getUpdates", {"timeout": 0, "limit": 1}, timeout=20)
        API = old2
        if not chk.get("ok") and "409" in str(chk.get("description", "")) \
                or "terminated by other getUpdates" in str(chk.get("description", "")):
            send(chat_id, "⚠️ هذا التوكن شغّال عليه بوت ثاني الحين (تطبيق مبني سابق).\n"
                          "سوّ بوت جديد من @BotFather ولا استخدم توكن بوت الصانع.")
            return
        s["token"] = tok
        s["bot_user"] = "@" + r["result"].get("username", "bot")
        review(chat_id, s)
        return

    if s["step"] == "icon":
        send(chat_id, "🖼 أرسل الأيقونة كصورة من فضلك.")
        return

    send(chat_id, "🤖 اضغط /start لبناء تطبيق.", BTN_START)


def handle_photo(msg):
    chat_id = msg["chat"]["id"]
    uid = msg["from"]["id"]
    s = get_sess(uid)
    if s["step"] != "icon":
        send(chat_id, "🖼 نستقبل الصور فقط أثناء خطوة الأيقونة. /start للبدء.")
        return
    photos = msg.get("photo")
    if not photos:
        return
    data = get_file_bytes(photos[-1]["file_id"])
    if not data:
        send(chat_id, "⚠️ تعذّر تنزيل الصورة، جرّب ترسلها مرة ثانية.")
        return
    if len(data) > 8 * 1024 * 1024:
        send(chat_id, "⚠️ الصورة كبيرة، أرسلها بمقاس أصغر.")
        return
    s["icon"] = data
    send(chat_id, "✅ استلمت الأيقونة.")
    ask_url(uid, chat_id)


def handle_callback(cq):
    uid = cq["from"]["id"]
    chat_id = cq["message"]["chat"]["id"]
    mid = cq["message"]["message_id"]
    data = cq.get("data", "")
    s = get_sess(uid)
    answer_cb(cq["id"])

    if data == "new":
        reset_sess(uid)
        step_name(uid, chat_id)
    elif data == "cmds":
        send(chat_id, cmds_text(), BTN_AGAIN)
    elif data == "help":
        send(chat_id, HELP, BTN_AGAIN)
    elif data == "apps":
        send_apps(chat_id, uid)
    elif data == "cancel":
        reset_sess(uid)
        edit(chat_id, mid, "❌ تم إلغاء العملية.", BTN_AGAIN)
    elif data == "build":
        do_build(chat_id, uid, mid)
    elif data == "edit_name":
        s["step"] = "name"
        send(chat_id, "✏️ أرسل الاسم الجديد:", kb_cancel())
    elif data == "edit_icon":
        s["step"] = "icon"
        send(chat_id, "🖼 أرسل الصورة الجديدة:", kb_cancel(True))
    elif data == "edit_url":
        s["step"] = "url"
        send(chat_id, "🌐 أرسل الرابط الجديد:", kb_cancel(True))
    elif data == "edit_token":
        s["step"] = "token"
        send(chat_id, "🔑 أرسل التوكن:", kb_cancel(True))
    elif data == "back":
        if s["step"] in ("icon",):
            s["step"] = "name"
            send(chat_id, "✏️ أرسل الاسم:", kb_cancel())
        elif s["step"] == "url":
            s["step"] = "icon"
            ask_icon(uid, chat_id)
        elif s["step"] == "token":
            s["step"] = "url"
            ask_url(uid, chat_id)
        else:
            step_name(uid, chat_id)


# --------------------------------------------------------------------------
# Health server (for Render / uptime checks)
# --------------------------------------------------------------------------
class Health(BaseHTTPRequestHandler):
    def do_GET(self):
        body = json.dumps({"ok": True, "service": "zaka-app-builder",
                           "sessions": len(SESSIONS)}).encode()
        self.send_response(200)
        self.send_header("Content-Type", "application/json")
        self.send_header("Content-Length", str(len(body)))
        self.end_headers()
        self.wfile.write(body)

    def log_message(self, *a):
        pass


def start_health():
    port = int(os.environ.get("PORT", "0") or 0)
    if not port:
        return
    try:
        srv = HTTPServer(("0.0.0.0", port), Health)
        threading.Thread(target=srv.serve_forever, daemon=True).start()
        print("health on %d" % port)
    except Exception as e:
        print("health failed:", e)


# --------------------------------------------------------------------------
# Main loop
# --------------------------------------------------------------------------
def cleanup_loop():
    while True:
        time.sleep(600)
        try:
            for d, age in ((TEMP_DIR, 1800), (BUILDS_DIR, 7 * 24 * 3600)):
                for f in os.listdir(d):
                    p = os.path.join(d, f)
                    if os.path.isfile(p) and os.path.getmtime(p) < time.time() - age:
                        os.remove(p)
        except Exception:
            pass


def main():
    if not TOKEN:
        print("no BOT_TOKEN")
        return
    start_health()
    threading.Thread(target=cleanup_loop, daemon=True).start()
    me = _post("getMe", {})
    if not me.get("ok"):
        print("bad token:", me)
        return
    print("running as @%s" % me["result"]["username"])

    offset = 0
    while True:
        try:
            r = _post("getUpdates", {"offset": offset, "timeout": 50, "limit": 30}, timeout=70)
            if not r.get("ok"):
                time.sleep(3)
                continue
            for up in r.get("result", []):
                offset = up["update_id"] + 1
                try:
                    if "message" in up:
                        m = up["message"]
                        if m.get("photo"):
                            handle_photo(m)
                        elif m.get("text"):
                            handle_message(m)
                    elif "callback_query" in up:
                        handle_callback(up["callback_query"])
                except Exception:
                    traceback.print_exc()
        except Exception:
            traceback.print_exc()
            time.sleep(3)


if __name__ == "__main__":
    main()
