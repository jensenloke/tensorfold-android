package com.thinkoff.tensorfold;

import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;
import java.io.*;
import java.net.*;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.function.Consumer;

/** One streaming request to the authenticated local Termux adapter. No redirects or system proxy. */
final class PhoneChat {
    static final String SMALL = "qwen3.5-4b-32k", LARGE = "qwen4-35b-a3b-32k";
    static final String SYSTEM = "You're Qwen on this phone. Speak naturally in one or two short sentences. "
            + "No markdown. You have no tools. Never claim you performed an action.";
    private volatile boolean stopped;
    private volatile HttpURLConnection connection;

    void cancel() {
        stopped = true;
        HttpURLConnection c = connection;
        if (c != null) new Thread(c::disconnect, "voice-cancel").start();
    }

    static JSONObject request(String model, List<String> turns, String prompt) throws JSONException {
        if (!SMALL.equals(model) && !LARGE.equals(model)) throw new IllegalArgumentException("Unknown model");
        if (turns.size() % 2 != 0) throw new IllegalArgumentException("Incomplete turn");
        JSONArray messages = new JSONArray().put(message("system", SYSTEM));
        // Bound the repeated prefill. Only completed question + answer pairs enter memory.
        for (int i = Math.max(0, turns.size() - 12); i < turns.size(); i++)
            messages.put(message(i % 2 == 0 ? "user" : "assistant", turns.get(i)));
        messages.put(message("user", prompt));
        return new JSONObject().put("model", model).put("messages", messages)
                .put("max_tokens", 128).put("stream", true).put("temperature", 0);
    }

    private static JSONObject message(String role, String text) throws JSONException {
        return new JSONObject().put("role",role).put("content",text);
    }

    String run(String key, JSONObject body, Consumer<String> progress) throws IOException, JSONException {
        if (!key.matches("[0-9a-f]{64}")) throw new IOException("Link Termux first.");
        byte[] bytes = body.toString().getBytes(StandardCharsets.UTF_8);
        URL url = new URL("http://127.0.0.1:18765/v1/chat/completions");
        HttpURLConnection c = (HttpURLConnection)url.openConnection(Proxy.NO_PROXY);
        connection = c;
        try {
            if (stopped) throw new InterruptedIOException();
            c.setInstanceFollowRedirects(false);
            c.setUseCaches(false);
            c.setConnectTimeout(3000);
            c.setReadTimeout(150000);
            c.setRequestMethod("POST");
            c.setDoOutput(true);
            c.setFixedLengthStreamingMode(bytes.length);
            c.setRequestProperty("Authorization", "Bearer " + key);
            c.setRequestProperty("Content-Type", "application/json");
            c.setRequestProperty("Accept", "text/event-stream");
            c.setRequestProperty("Accept-Encoding", "identity");
            try (OutputStream out = c.getOutputStream()) { out.write(bytes); }
            int status = c.getResponseCode();
            if (status == 401) throw new IOException("Link Termux again. The phone key changed.");
            if (status != 200) throw new IOException("Local model unavailable (HTTP " + status + ").");
            try (BufferedReader in = new BufferedReader(new InputStreamReader(c.getInputStream(), StandardCharsets.UTF_8))) {
                return read(in, progress);
            }
        } catch (ConnectException e) {
            throw new IOException("Start omp phone in Termux, then try again.");
        } catch (SocketTimeoutException e) {
            throw new IOException("Local model timed out. Try 4B or check Termux.");
        } finally {
            connection = null;
            c.disconnect();
        }
    }

    String read(BufferedReader in, Consumer<String> progress) throws IOException, JSONException {
        StringBuilder answer = new StringBuilder();
        for (String line; !stopped && (line = in.readLine()) != null;) {
            if (!line.startsWith("data:")) continue; // queue notices and heartbeat comments
            String data = line.substring(5).trim();
            if (data.equals("[DONE]")) {
                if (answer.toString().trim().isEmpty()) throw new IOException("Empty reply. Please retry.");
                return answer.toString();
            }
            JSONObject event = new JSONObject(data);
            if (event.has("error")) throw new IOException("Local generation failed. Check Termux and retry.");
            JSONArray choices = event.optJSONArray("choices");
            if (choices == null || choices.length() == 0) continue;
            JSONObject delta = choices.getJSONObject(0).optJSONObject("delta");
            if (delta == null || delta.isNull("content")) continue;
            String part = delta.getString("content");
            if (part.isEmpty()) continue;
            if (answer.length() + part.length() > 8192) throw new IOException("Reply too long.");
            answer.append(part);
            progress.accept(answer.toString());
        }
        throw new IOException("Local stream interrupted.");
    }
}
