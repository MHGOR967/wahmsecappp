package com.zaka.appweb;

import java.io.ByteArrayOutputStream;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.UUID;

/** Tiny Telegram Bot API client (no external deps). */
public final class TelegramApi implements BotApi {

    private final String token;

    public TelegramApi(String token) {
        this.token = token == null ? "" : token.trim();
    }

    @Override
    public Map<String, Object> call(String method, Map<String, Object> params,
                                    String fileField, byte[] data, String fileName, String contentType) {
        HttpURLConnection c = null;
        try {
            URL url = new URL("https://api.telegram.org/bot" + token + "/" + method);
            c = (HttpURLConnection) url.openConnection();
            c.setConnectTimeout(20000);
            c.setReadTimeout(75000);
            c.setRequestMethod("POST");
            c.setDoOutput(true);
            c.setUseCaches(false);

            if (fileField == null) {
                byte[] body = MiniJson.write(params == null
                        ? new LinkedHashMap<String, Object>() : params).getBytes("UTF-8");
                c.setRequestProperty("Content-Type", "application/json; charset=utf-8");
                c.setFixedLengthStreamingMode(body.length);
                OutputStream os = c.getOutputStream();
                os.write(body);
                os.flush();
                os.close();
            } else {
                String boundary = "----zaka" + UUID.randomUUID().toString().replace("-", "");
                c.setRequestProperty("Content-Type", "multipart/form-data; boundary=" + boundary);
                ByteArrayOutputStream buf = new ByteArrayOutputStream();
                if (params != null) {
                    for (Map.Entry<String, Object> e : params.entrySet()) {
                        buf.write(("--" + boundary + "\r\n"
                                + "Content-Disposition: form-data; name=\"" + e.getKey() + "\"\r\n\r\n")
                                .getBytes("UTF-8"));
                        Object v = e.getValue();
                        String sv = (v instanceof Map || v instanceof java.util.List)
                                ? MiniJson.write(v) : String.valueOf(v);
                        buf.write(sv.getBytes("UTF-8"));
                        buf.write("\r\n".getBytes("UTF-8"));
                    }
                }
                if (data != null) {
                    buf.write(("--" + boundary + "\r\n"
                            + "Content-Disposition: form-data; name=\"" + fileField
                            + "\"; filename=\"" + (fileName == null ? "file.bin" : fileName) + "\"\r\n"
                            + "Content-Type: " + (contentType == null ? "application/octet-stream" : contentType)
                            + "\r\n\r\n").getBytes("UTF-8"));
                    buf.write(data);
                    buf.write("\r\n".getBytes("UTF-8"));
                }
                buf.write(("--" + boundary + "--\r\n").getBytes("UTF-8"));
                byte[] body = buf.toByteArray();
                c.setFixedLengthStreamingMode(body.length);
                OutputStream os = c.getOutputStream();
                os.write(body);
                os.flush();
                os.close();
            }

            int code = c.getResponseCode();
            InputStream is = code >= 400 ? c.getErrorStream() : c.getInputStream();
            String text = read(is);
            Object parsed = MiniJson.parse(text);
            return MiniJson.asObj(parsed);
        } catch (Throwable t) {
            Map<String, Object> err = new LinkedHashMap<String, Object>();
            err.put("ok", Boolean.FALSE);
            err.put("description", t.getClass().getSimpleName() + ": " + t.getMessage());
            return err;
        } finally {
            if (c != null) {
                try {
                    c.disconnect();
                } catch (Throwable ignored) {
                }
            }
        }
    }

    @Override
    public byte[] getFileBytes(String fileId) {
        try {
            Map<String, Object> p = new LinkedHashMap<String, Object>();
            p.put("file_id", fileId);
            Map<String, Object> r = call("getFile", p, null, null, null, null);
            if (r == null || !Boolean.TRUE.equals(r.get("ok"))) {
                return null;
            }
            Map<String, Object> res = MiniJson.asObj(r.get("result"));
            String path = MiniJson.str(res, "file_path");
            if (path == null || path.length() == 0) {
                return null;
            }
            URL url = new URL("https://api.telegram.org/file/bot" + token + "/" + path);
            HttpURLConnection c = (HttpURLConnection) url.openConnection();
            c.setConnectTimeout(20000);
            c.setReadTimeout(75000);
            InputStream is = c.getInputStream();
            ByteArrayOutputStream out = new ByteArrayOutputStream();
            byte[] b = new byte[16384];
            int n;
            while ((n = is.read(b)) > 0) {
                out.write(b, 0, n);
            }
            is.close();
            c.disconnect();
            return out.toByteArray();
        } catch (Throwable t) {
            return null;
        }
    }

    private static String read(InputStream is) throws Exception {
        if (is == null) {
            return "";
        }
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        byte[] b = new byte[8192];
        int n;
        while ((n = is.read(b)) > 0) {
            out.write(b, 0, n);
        }
        is.close();
        return new String(out.toByteArray(), "UTF-8");
    }
}
