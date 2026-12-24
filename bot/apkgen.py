"""
Zaka App Builder — APK generator core.
Pure python: patch template APK (label / package / icons / config), rebuild zip
with proper alignment, and sign with APK Signature Scheme v2.

No Android SDK / java needed at runtime.
"""
import hashlib
import io
import struct
import zipfile

# --------------------------------------------------------------------------
# Binary XML (AXML) string pool patching
# --------------------------------------------------------------------------

RES_XML_TYPE = 0x0003
RES_STRING_POOL_TYPE = 0x0001
RES_TABLE_TYPE = 0x0002
RES_TABLE_PACKAGE_TYPE = 0x0200

UTF8_FLAG = 0x100


def _read_pool_strings(data, chunk_off):
    (_t, header_size, size, count, style_count, flags,
     strings_start, styles_start) = struct.unpack_from("<HHIIIIII", data, chunk_off)
    utf8 = bool(flags & UTF8_FLAG)
    offsets = struct.unpack_from("<%dI" % count, data, chunk_off + header_size)
    base = chunk_off + strings_start
    out = []
    for off in offsets:
        p = base + off
        if utf8:
            # utf16 length
            n1 = data[p]
            if n1 & 0x80:
                n1 = ((n1 & 0x7F) << 8) | data[p + 1]
                p += 2
            else:
                p += 1
            n2 = data[p]
            if n2 & 0x80:
                n2 = ((n2 & 0x7F) << 8) | data[p + 1]
                p += 2
            else:
                p += 1
            raw = data[p:p + n2]
            out.append(raw.decode("utf-8", "replace"))
        else:
            n = struct.unpack_from("<H", data, p)[0]
            if n & 0x8000:
                n = ((n & 0x7FFF) << 16) | struct.unpack_from("<H", data, p + 2)[0]
                p += 4
            else:
                p += 2
            out.append(data[p:p + n * 2].decode("utf-16-le", "replace"))
    return out, header_size, size, style_count, flags


def _encode_utf8(s):
    b = s.encode("utf-8")
    n = len(s.encode("utf-16-le")) // 2
    out = b""
    if n > 0x7F:
        out += bytes([(n >> 8) | 0x80, n & 0xFF])
    else:
        out += bytes([n])
    lb = len(b)
    if lb > 0x7F:
        out += bytes([(lb >> 8) | 0x80, lb & 0xFF])
    else:
        out += bytes([lb])
    return out + b + b"\x00"


def _encode_utf16(s):
    b = s.encode("utf-16-le")
    n = len(b) // 2
    if n > 0x7FFF:
        return struct.pack("<I", (n >> 16) | 0x8000) [0:2] + struct.pack("<H", n & 0xFFFF) + b + b"\x00\x00"
    return struct.pack("<H", n) + b + b"\x00\x00"


def _build_pool(strings, style_count=0, flags=0):
    utf8 = bool(flags & UTF8_FLAG)
    enc = [_encode_utf8(x) if utf8 else _encode_utf16(x) for x in strings]
    offsets = []
    body = b""
    for e in enc:
        offsets.append(len(body))
        body += e
    while len(body) % 4:
        body += b"\x00"
    header_size = 28
    styles = b"\x00" * (4 * style_count)
    strings_start = header_size + 4 * len(strings) + 4 * style_count
    total = strings_start + len(body)
    head = struct.pack("<HHIIIIII", RES_STRING_POOL_TYPE, header_size, total,
                       len(strings), style_count, flags, strings_start,
                       strings_start + len(styles) if style_count else 0)
    return head + struct.pack("<%dI" % len(offsets), *offsets) + styles + body


def patch_manifest_strings(data, replacements):
    """Replace strings inside the binary AndroidManifest string pool (in place, same index)."""
    t, hs, size = struct.unpack_from("<HHI", data, 0)
    if t != RES_XML_TYPE:
        raise ValueError("not a binary xml")
    pool_off = 8
    strings, phs, psize, style_count, flags = _read_pool_strings(data, pool_off)
    changed = False
    for i, s in enumerate(strings):
        if s in replacements:
            strings[i] = replacements[s]
            changed = True
    if not changed:
        return data
    new_pool = _build_pool(strings, style_count, flags)
    rest = data[pool_off + psize:]
    body = new_pool + rest
    return struct.pack("<HHI", RES_XML_TYPE, hs, 8 + len(body)) + body


def patch_arsc_package(data, old_name, new_name):
    """Rewrite the package name inside resources.arsc (fixed 128 utf-16 field)."""
    encoded = new_name.encode("utf-16-le")
    if len(encoded) > 254:
        raise ValueError("package too long")
    pos = 0
    n = len(data)
    while pos + 8 <= n:
        t, hs, size = struct.unpack_from("<HHI", data, pos)
        if size <= 0:
            break
        if t == RES_TABLE_TYPE:
            sub = hs
            while sub + 8 <= size:
                st, shs, ssize = struct.unpack_from("<HHI", data, pos + sub)
                if ssize <= 0:
                    break
                if st == RES_TABLE_PACKAGE_TYPE:
                    name = data[pos + sub + 12: pos + sub + 12 + 256].decode("utf-16-le").split("\x00")[0]
                    if old_name is None or name == old_name:
                        field = encoded + b"\x00" * (256 - len(encoded))
                        pkg_off = pos + sub + 12
                        return data[:pkg_off] + field + data[pkg_off + 256:]
                sub += ssize
            break
        pos += size
    return data


# --------------------------------------------------------------------------
# Zip writing with alignment
# --------------------------------------------------------------------------

class Entry:
    __slots__ = ("name", "data", "store", "align")

    def __init__(self, name, data, store=False, align=1):
        self.name = name
        self.data = data
        self.store = store
        # كل ملف غير مضغوط لازم يكون متراصّ على 4 بايت
        self.align = 4 if store else align


def write_zip(entries, out_path):
    with zipfile.ZipFile(out_path, "w") as zf:
        for e in entries:
            zi = zipfile.ZipInfo(e.name, date_time=(2026, 1, 1, 0, 0, 0))
            zi.compress_type = zipfile.ZIP_STORED if e.store else zipfile.ZIP_DEFLATED
            zi.external_attr = 0o644 << 16
            if e.store and e.align > 1:
                pos = zf.fp.tell()
                base = pos + 30 + len(e.name.encode("utf-8")) + 4
                pad = (e.align - (base % e.align)) % e.align
                body = b"\x00" * pad
                zi.extra = struct.pack("<HH", 0xD935, len(body)) + body
            zf.writestr(zi, e.data, compress_type=zi.compress_type)


# --------------------------------------------------------------------------
# APK Signature Scheme v2
# --------------------------------------------------------------------------

V2_BLOCK_ID = 0x7109871A
ALGO_RSA_PKCS1_SHA256 = 0x0103


def _lp(b):
    return struct.pack("<I", len(b)) + b


def _chunked_digest(sections):
    chunk_digests = []
    for sec in sections:
        for i in range(0, len(sec), 1024 * 1024):
            c = sec[i:i + 1024 * 1024]
            chunk_digests.append(hashlib.sha256(b"\xa5" + struct.pack("<I", len(c)) + c).digest())
    return hashlib.sha256(b"\x5a" + struct.pack("<I", len(chunk_digests)) + b"".join(chunk_digests)).digest()


def sign_apk_v2(apk_path, key, cert_der, out_path):
    from cryptography.hazmat.primitives import hashes, serialization
    from cryptography.hazmat.primitives.asymmetric import padding

    with open(apk_path, "rb") as f:
        data = f.read()

    eocd_off = data.rfind(b"PK\x05\x06")
    if eocd_off < 0:
        raise ValueError("no EOCD")
    cd_size, cd_off = struct.unpack_from("<II", data, eocd_off + 12)
    contents = data[:cd_off]
    cd = data[cd_off:cd_off + cd_size]
    eocd = bytearray(data[eocd_off:])

    pub = key.public_key().public_bytes(
        encoding=serialization.Encoding.DER,
        format=serialization.PublicFormat.SubjectPublicKeyInfo)

    eocd_for_digest = bytearray(eocd)
    struct.pack_into("<I", eocd_for_digest, 16, cd_off)
    digest = _chunked_digest([contents, cd, bytes(eocd_for_digest)])

    digests_seq = _lp(struct.pack("<I", ALGO_RSA_PKCS1_SHA256) + _lp(digest))
    certs_seq = _lp(cert_der)
    attrs_seq = b""
    signed_data = _lp(digests_seq) + _lp(certs_seq) + _lp(attrs_seq)

    sig = key.sign(signed_data, padding.PKCS1v15(), hashes.SHA256())
    sig_item = struct.pack("<I", ALGO_RSA_PKCS1_SHA256) + _lp(sig)
    signatures_seq = _lp(sig_item)

    signer = _lp(signed_data) + _lp(signatures_seq) + _lp(pub)
    value = _lp(_lp(signer))

    pair = struct.pack("<QI", 4 + len(value), V2_BLOCK_ID) + value
    size = len(pair) + 8 + 16
    block = struct.pack("<Q", size) + pair + struct.pack("<Q", size) + b"APK Sig Block 42"

    eocd_final = bytearray(eocd)
    struct.pack_into("<I", eocd_final, 16, cd_off + len(block))

    with open(out_path, "wb") as f:
        f.write(contents)
        f.write(block)
        f.write(cd)
        f.write(bytes(eocd_final))
    return out_path


# --------------------------------------------------------------------------
# APK Signature Scheme v1 (JAR signing) — لازم للأجهزة الأقدم من أندرويد 7
# --------------------------------------------------------------------------

import base64

OID_DATA = "1.2.840.113549.1.7.1"
OID_SIGNED_DATA = "1.2.840.113549.1.7.2"
OID_SHA256 = "2.16.840.1.101.3.4.2.1"
OID_RSA = "1.2.840.113549.1.1.1"


def _der_len(n):
    if n < 0x80:
        return bytes([n])
    b = n.to_bytes((n.bit_length() + 7) // 8, "big")
    return bytes([0x80 | len(b)]) + b


def _der(tag, body):
    return bytes([tag]) + _der_len(len(body)) + body


def _der_seq(*items):
    return _der(0x30, b"".join(items))


def _der_set(*items):
    return _der(0x31, b"".join(items))


def _der_int(v):
    if v == 0:
        return _der(0x02, b"\x00")
    b = v.to_bytes((v.bit_length() + 7) // 8, "big")
    if b[0] & 0x80:
        b = b"\x00" + b
    return _der(0x02, b)


def _der_octet(b):
    return _der(0x04, b)


def _der_null():
    return b"\x05\x00"


def _der_oid(dotted):
    parts = [int(x) for x in dotted.split(".")]
    out = bytes([40 * parts[0] + parts[1]])
    for p in parts[2:]:
        chunk = [p & 0x7F]
        p >>= 7
        while p:
            chunk.append((p & 0x7F) | 0x80)
            p >>= 7
        out += bytes(reversed(chunk))
    return _der(0x06, out)


def _der_alg(oid):
    return _der_seq(_der_oid(oid), _der_null())


def _der_ctx0_explicit(body):
    # [0] EXPLICIT
    return _der(0xA0, body)


def _der_ctx0_implicit(body):
    # [0] IMPLICIT (certificates SET)
    return _der(0xA0, body)


def _pkcs7_sign(data, key, cert_der, issuer_der, serial):
    """PKCS#7 detached SignedData over `data` with SHA-256 / RSA (شهادة واحدة)."""
    from cryptography.hazmat.primitives import hashes
    from cryptography.hazmat.primitives.asymmetric import padding

    sig = key.sign(data, padding.PKCS1v15(), hashes.SHA256())

    signer_info = _der_seq(
        _der_int(1),
        _der_seq(issuer_der, _der_int(serial)),
        _der_alg(OID_SHA256),
        _der_alg(OID_RSA),
        _der_octet(sig),
    )
    signed_data = _der_seq(
        _der_int(1),
        _der_set(_der_alg(OID_SHA256)),
        _der_seq(_der_oid(OID_DATA)),
        _der_ctx0_implicit(cert_der),
        _der_set(signer_info),
    )
    return _der_seq(_der_oid(OID_SIGNED_DATA), _der_ctx0_explicit(signed_data))


def _b64(b):
    return base64.b64encode(b).decode("ascii")


def build_v1_meta(entries, key, cert_der, issuer_der, serial,
                  sf_name="CERT"):
    """يبني META-INF/MANIFEST.MF + .SF + .RSA لكل الملفات (عدا META-INF)."""
    man = ["Manifest-Version: 1.0\r\n", "Created-By: Zaka App Builder\r\n", "\r\n"]
    man_sections = []
    for e in entries:
        if e.name.upper().startswith("META-INF/"):
            continue
        sec = ("Name: %s\r\nSHA-256-Digest: %s\r\n\r\n"
               % (e.name, _b64(hashlib.sha256(e.data).digest())))
        man.append(sec)
        man_sections.append(sec)
    manifest = "".join(man).encode("utf-8")

    sf = ["Signature-Version: 1.0\r\n",
          "Created-By: Zaka App Builder\r\n",
          "SHA-256-Digest-Manifest: %s\r\n\r\n"
          % _b64(hashlib.sha256(manifest).digest())]
    for sec in man_sections:
        name = sec.split("\r\n", 1)[0]
        sf.append("%s\r\nSHA-256-Digest: %s\r\n\r\n"
                  % (name, _b64(hashlib.sha256(sec.encode("utf-8")).digest())))
    sf_bytes = "".join(sf).encode("utf-8")

    rsa = _pkcs7_sign(sf_bytes, key, cert_der, issuer_der, serial)

    return [
        Entry("META-INF/MANIFEST.MF", manifest, store=True),
        Entry("META-INF/%s.SF" % sf_name, sf_bytes, store=True),
        Entry("META-INF/%s.RSA" % sf_name, rsa, store=True),
    ]
