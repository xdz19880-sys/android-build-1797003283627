package com.titanai.offline;

import org.json.JSONArray;
import org.json.JSONObject;
import java.io.*;
import java.net.HttpURLConnection;
import java.net.URL;
import java.nio.charset.StandardCharsets;

/** Minimal Responses API client. Never writes credentials to logs. */
public final class OpenAiClient {
    private OpenAiClient() {}
    public static String ask(String apiKey, String model, String prompt, String instructions) {
        HttpURLConnection c = null;
        try {
            JSONObject body = new JSONObject();
            body.put("model", model == null || model.trim().isEmpty() ? "gpt-6.2-astra" : model.trim());
            body.put("instructions", instructions == null ? "" : instructions);
            body.put("input", prompt == null ? "" : prompt);
            body.put("store", false);
            c = (HttpURLConnection) new URL("https://api.openai.com/v1/responses").openConnection();
            c.setRequestMethod("POST");
            c.setConnectTimeout(20000);
            c.setReadTimeout(90000);
            c.setDoOutput(true);
            c.setRequestProperty("Authorization", "Bearer " + apiKey);
            c.setRequestProperty("Content-Type", "application/json; charset=utf-8");
            c.setRequestProperty("Accept", "application/json");
            byte[] bytes = body.toString().getBytes(StandardCharsets.UTF_8);
            c.setFixedLengthStreamingMode(bytes.length);
            try (OutputStream out = c.getOutputStream()) { out.write(bytes); }
            int code = c.getResponseCode();
            InputStream stream = code >= 200 && code < 300 ? c.getInputStream() : c.getErrorStream();
            String raw;
            try (InputStream in = stream; ByteArrayOutputStream out = new ByteArrayOutputStream()) {
                if (in == null) return "API_ERROR:استجابة فارغة من الخادم.";
                byte[] buf = new byte[8192]; int n;
                while ((n = in.read(buf)) != -1) {
                    if (out.size() + n > 2 * 1024 * 1024) break;
                    out.write(buf, 0, n);
                }
                raw = new String(out.toByteArray(), StandardCharsets.UTF_8);
            }
            JSONObject json = new JSONObject(raw);
            if (code < 200 || code >= 300) {
                JSONObject err = json.optJSONObject("error");
                String message = err == null ? ("HTTP " + code) : err.optString("message", "HTTP " + code);
                return "API_ERROR:" + message;
            }
            StringBuilder answer = new StringBuilder();
            JSONArray output = json.optJSONArray("output");
            if (output != null) {
                for (int i = 0; i < output.length(); i++) {
                    JSONObject item = output.optJSONObject(i);
                    if (item == null || !"message".equals(item.optString("type"))) continue;
                    JSONArray content = item.optJSONArray("content");
                    if (content == null) continue;
                    for (int j = 0; j < content.length(); j++) {
                        JSONObject part = content.optJSONObject(j);
                        if (part != null && "output_text".equals(part.optString("type"))) {
                            if (answer.length() > 0) answer.append("\n");
                            answer.append(part.optString("text", ""));
                        }
                    }
                }
            }
            if (answer.length() == 0) return "API_ERROR:لم يعثر التطبيق على نص في استجابة API.";
            return answer.toString().trim();
        } catch (java.net.SocketTimeoutException e) {
            return "API_ERROR:انتهت مهلة الاتصال. تحقق من الإنترنت وحاول مجدداً.";
        } catch (Exception e) {
            return "API_ERROR:" + (e.getMessage() == null ? "تعذر الاتصال بخدمة OpenAI." : e.getMessage());
        } finally {
            if (c != null) c.disconnect();
        }
    }
}
