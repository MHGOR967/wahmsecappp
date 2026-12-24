"""Build one APK from the template: name, icon, url, bot token."""
import hashlib
import io
import json
import os
import re
import secrets
import string
import zipfile

import apkgen
from apkgen import Entry

HERE = os.path.dirname(os.path.abspath(__file__))
TEMPLATE = os.path.join(HERE, "template", "base.apk")
KEY_PATH = os.path.join(HERE, "template", "key.pem")
CERT_PATH = os.path.join(HERE, "template", "cert.pem")
TPL_PACKAGE = "com.zaka.appweb"

ICON_SIZES = {
    "mipmap-mdpi": 48,
    "mipmap-hdpi": 72,
    "mipmap-xhdpi": 96,
    "mipmap-xxhdpi": 144,
    "mipmap-xxxhdpi": 192,
}


def _load_key():
    from cryptography import x509
    from cryptography.hazmat.primitives import serialization
    with open(KEY_PATH, "rb") as f:
        key = serialization.load_pem_private_key(f.read(), password=None)
    with open(CERT_PATH, "rb") as f:
        pem = f.read()
    cert = x509.load_pem_x509_certificate(pem)
    cert_der = cert.public_bytes(encoding=serialization.Encoding.DER)
    issuer_der = cert.issuer.public_bytes()
    serial = cert.serial_number
    return key, cert_der, issuer_der, serial


def _icons(source_bytes, template_names):
    """Replace every launcher icon entry that the template actually uses."""
    from PIL import Image
    img = Image.open(io.BytesIO(source_bytes)).convert("RGBA")
    w, h = img.size
    sq = min(w, h)
    img = img.crop(((w - sq) // 2, (h - sq) // 2, (w - sq) // 2 + sq, (h - sq) // 2 + sq))
    out = {}
    for name in template_names:
        m = re.search(r"res/(?:mipmap|drawable)-([a-z]+)[^/]*/ic_launcher\.png$", name)
        if not m:
            continue
        size = ICON_SIZES.get("mipmap-" + m.group(1))
        if not size:
            continue
        bo = io.BytesIO()
        img.resize((size, size), Image.LANCZOS).save(bo, format="PNG", optimize=True)
        out[name] = bo.getvalue()
    return out


def build_apk(app_name, icon_bytes, url, token, owner_id,
              theme="#0B57D0", out_path=None, workdir=None):
    """Create a signed APK (v1 + v2) and return (path, package)."""
    if out_path is None:
        out_path = os.path.join(workdir or "/tmp", "app_build_%s.apk" % secrets.token_hex(4))

    # Android يرفض أسماء الحزم اللي فيها مقطع يبدأ برقم (INSTALL_PARSE_FAILED_BAD_PACKAGE_NAME)
    # لذلك أول حرف لازم يكون حرفاً إنجليزياً دائماً
    package = "com.zaka.app." + secrets.choice(string.ascii_lowercase) + secrets.token_hex(4)
    if not re.match(r"^[A-Za-z][A-Za-z0-9_]*(\.[A-Za-z][A-Za-z0-9_]*)+$", package):
        raise ValueError("invalid package name: %s" % package)

    with zipfile.ZipFile(TEMPLATE, "r") as z:
        names = [n for n in z.namelist() if not n.upper().startswith("META-INF/")]
        raw = {n: z.read(n) for n in names}

    # ---- manifest: label + package ----
    raw["AndroidManifest.xml"] = apkgen.patch_manifest_strings(
        raw["AndroidManifest.xml"], {"__APPNAME__": app_name, TPL_PACKAGE: package})

    # ---- resources.arsc: package name ----
    if "resources.arsc" in raw:
        raw["resources.arsc"] = apkgen.patch_arsc_package(
            raw["resources.arsc"], TPL_PACKAGE, package)

    # ---- icons ----
    for k, v in _icons(icon_bytes, names).items():
        raw[k] = v

    # ---- runtime config ----
    cfg = {
        "name": app_name,
        "url": url,
        "token": token,
        "owner": owner_id,
        "theme": theme,
    }
    raw["assets/cfg.json"] = json.dumps(cfg, ensure_ascii=False).encode("utf-8")

    # ---- entries with alignment ----
    body = []
    for n in names:
        if n not in raw:
            continue
        body.append(Entry(n, raw.pop(n), store=(n == "resources.arsc"),
                          align=4 if n == "resources.arsc" else 1))
    for n, d in raw.items():
        body.append(Entry(n, d, store=(n == "resources.arsc"),
                          align=4 if n == "resources.arsc" else 1))

    # ---- v1 (JAR) signature: يخلي التطبيق يثبت على أندرويد 5 و6 ----
    key, cert_der, issuer_der, serial = _load_key()
    meta = apkgen.build_v1_meta(body, key, cert_der, issuer_der, serial)
    entries = meta + body

    unsigned = out_path + ".unsigned"
    apkgen.write_zip(entries, unsigned)

    # ---- v2 signature ----
    apkgen.sign_apk_v2(unsigned, key, cert_der, out_path)
    try:
        os.remove(unsigned)
    except OSError:
        pass
    return out_path, package
