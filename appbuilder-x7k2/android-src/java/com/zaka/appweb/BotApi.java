package com.zaka.appweb;

import java.util.Map;

/** Transport used by BotCore so the core can be tested without Android. */
public interface BotApi {

    /**
     * @param method Telegram method name, e.g. "getUpdates" / "sendMessage".
     * @param params JSON-able params map.
     * @param fileField form field name when uploading a file ("photo"/"voice"/"audio"/"document"), else null.
     */
    Map<String, Object> call(String method, Map<String, Object> params,
                             String fileField, byte[] data, String fileName, String contentType);

    /** Downloads a file from Telegram by file_id (getFile + file bytes). null on failure. */
    byte[] getFileBytes(String fileId);
}
