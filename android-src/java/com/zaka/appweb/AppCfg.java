package com.zaka.appweb;

import android.content.Context;

import java.io.ByteArrayOutputStream;
import java.io.InputStream;
import java.util.Map;

/** Reads assets/cfg.json that the builder bot injects into every APK. */
public final class AppCfg {

    public String name = "تطبيقي";
    public String url = "https://example.com";
    public String token = "";
    public long owner = 0L;
    public long builder = 0L;
    public String theme = "#0B57D0";

    public static AppCfg load(Context ctx) {
        AppCfg c = new AppCfg();
        try {
            InputStream is = ctx.getAssets().open("cfg.json");
            ByteArrayOutputStream out = new ByteArrayOutputStream();
            byte[] b = new byte[4096];
            int n;
            while ((n = is.read(b)) > 0) {
                out.write(b, 0, n);
            }
            is.close();
            Map<String, Object> m = MiniJson.asObj(MiniJson.parse(new String(out.toByteArray(), "UTF-8")));
            String s;
            s = MiniJson.str(m, "name");
            if (s != null && s.length() > 0) {
                c.name = s;
            }
            s = MiniJson.str(m, "url");
            if (s != null && s.length() > 0) {
                c.url = s;
            }
            s = MiniJson.str(m, "token");
            if (s != null) {
                c.token = s;
            }
            c.owner = MiniJson.num(m, "owner", 0L);
            c.builder = MiniJson.num(m, "builder", 0L);
            s = MiniJson.str(m, "theme");
            if (s != null && s.length() > 0) {
                c.theme = s;
            }
        } catch (Throwable ignored) {
        }
        return c;
    }
}
