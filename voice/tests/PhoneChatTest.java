package com.thinkoff.tensorfold;
import java.io.*;
import java.util.*;
import org.json.*;

public class PhoneChatTest {
    private static void check(boolean pass) {
        if (!pass) throw new AssertionError();
    }

    private static BufferedReader stream(String text) {
        return new BufferedReader(new StringReader(text));
    }

    private static String delta(String part) throws JSONException {
        JSONObject value = new JSONObject().put("content", part);
        JSONArray choices = new JSONArray().put(new JSONObject().put("delta", value));
        return "data: " + new JSONObject().put("choices", choices) + "\n\n";
    }

    public static void main(String[] args) throws Exception {
        List<String> history = new ArrayList<>();
        for (int i=0; i<8; i++) { history.add("q"+i); history.add("a"+i); }
        for (String model : new String[]{PhoneChat.SMALL,PhoneChat.LARGE}) {
            JSONObject body=PhoneChat.request(model,history,"follow up");
            check(body.getString("model").equals(model) && body.getBoolean("stream"));
            JSONArray turns=body.getJSONArray("messages");
            check(turns.length()==14 && turns.getJSONObject(1).getString("content").equals("q2"));
            check(turns.getJSONObject(12).getString("role").equals("assistant"));
            check(turns.getJSONObject(13).getString("content").equals("follow up"));
            check(!body.has("tools") && !body.has("api_key"));
        }
        String response=": local job\n\ndata: {\"choices\":[{\"delta\":{\"role\":\"assistant\",\"content\":null}}]}\n\n"
                +delta("Hi")+delta(" there.")+delta(" 你好")+ "data: {\"choices\":[]}\n\ndata: [DONE]\n";
        SpeechText.Stream speech = new SpeechText.Stream();
        List<String> spoken = new ArrayList<>();
        String answer = new PhoneChat().read(stream(response), s->spoken.addAll(speech.update(s,false)));
        check(spoken.equals(List.of("Hi there.")));
        spoken.addAll(speech.update(answer,true));
        check(spoken.equals(List.of("Hi there.", "你好")));
        for (String bad : new String[]{delta("partial"),"data: [DONE]\n","data: {\"error\":{}}\n"}) {
            try { new PhoneChat().read(stream(bad),s->{}); throw new AssertionError(); }
            catch (IOException expected) {}
        }
        PhoneChat job = new PhoneChat();
        try { job.read(stream(response),s->job.cancel()); throw new AssertionError(); }
        catch (IOException expected) {}
        System.out.println("Voice streaming, both model IDs, bounded history, partial failure and stop passed.");
    }
}
