package com.thinkoff.tensorfold;

import java.io.*;
import java.net.*;
import java.nio.charset.StandardCharsets;
import java.security.*;
import java.util.UUID;
import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;
import org.json.*;

/** One turn in a persistent, authenticated local OMP RPC session. No raw RPC from Android. */
final class PhoneChat {
    static final String SMALL = "qwen3.5-4b-32k", LARGE = "qwen4-35b-a3b-32k";
    interface Events {
        void status(String text, boolean fresh);
        void progress(String text);
        boolean confirm(String detail);
    }
    private final Socket socket = new Socket(Proxy.NO_PROXY);
    private volatile boolean cancelled;
    int tools;
    static String session() { return UUID.randomUUID().toString().replace("-",""); }
    static String proof(String key,String data) throws GeneralSecurityException {
        Mac hmac=Mac.getInstance("HmacSHA256");
        hmac.init(new SecretKeySpec(key.getBytes(StandardCharsets.US_ASCII),"HmacSHA256"));
        byte[] hash=hmac.doFinal(("omp-voice-1:"+data).getBytes(StandardCharsets.US_ASCII));
        StringBuilder b=new StringBuilder();
        for (byte x:hash) b.append(Integer.toHexString(256+(x&255)).substring(1));
        return b.toString();
    }
    void cancel() {
        cancelled=true;
        try { socket.close(); } catch (IOException ignored) {}
    }
    static void send(Writer out,JSONObject frame) throws IOException {
        out.write(frame.toString()); out.write("\n"); out.flush();
    }
    static JSONObject read(BufferedReader in) throws IOException,JSONException {
        StringBuilder line=new StringBuilder();
        for (int value; (value=in.read())!=-1 && line.length()<=65536;) {
            if(value=='\n') return new JSONObject(line.toString());
            line.append((char)value);
        }
        throw new IOException("OMP disconnected. Try again.");
    }
    String run(String key,String session,String model,String q,Events events) throws Exception {
        if (!key.matches("[0-9a-f]{64}") || !session.matches("[0-9a-f]{32}") ||
                (!SMALL.equals(model) && !LARGE.equals(model))) throw new IOException("Invalid voice settings.");
        try (Socket c=socket) {
            c.connect(new InetSocketAddress("127.0.0.1",18766),3000);
            c.setSoTimeout(8000);
            c.setTcpNoDelay(true);
            BufferedReader in=new BufferedReader(new InputStreamReader(c.getInputStream(),StandardCharsets.UTF_8));
            Writer out=new OutputStreamWriter(c.getOutputStream(),StandardCharsets.UTF_8);
            String nonce=read(in).getString("nonce");
            if (!nonce.matches("[0-9a-f]{64}")) throw new IOException("Invalid OMP handshake.");
            String client=session()+session();
            send(out,new JSONObject().put("client",client).put("proof",proof(key,"client:"+nonce+client)));
            String expected=proof(key,"server:"+client+nonce);
            if (!MessageDigest.isEqual(expected.getBytes(StandardCharsets.US_ASCII),
                    read(in).getString("proof").getBytes(StandardCharsets.US_ASCII)))
                throw new IOException("Termux authentication failed.");
            c.setSoTimeout(30000);
            send(out,new JSONObject().put("session",session).put("model",model).put("question",q));
            return replies(in,out,events);
        } catch (ConnectException e) {
            throw new IOException("Start omp phone in Termux, then retry.");
        } catch (SocketTimeoutException e) {
            throw new IOException("OMP timed out. Please try again.");
        }
    }

    String replies(BufferedReader in,Writer out,Events events) throws Exception {
        StringBuilder text=new StringBuilder();
        while (!cancelled) {
            JSONObject frame=read(in);
            if (frame.has("error")) throw new IOException(frame.getString("error"));
            if (frame.has("approval")) {
                boolean ok=events.confirm(frame.getString("approval"));
                send(out,new JSONObject().put("id",frame.getString("id")).put("allow",ok && !cancelled));
            } else if (frame.has("status")) {
                events.status(frame.getString("status"),frame.optBoolean("fresh"));
            } else if (frame.has("delta")) {
                text.append(frame.getString("delta"));
                if (text.length()>8192) throw new IOException("Reply too long.");
                events.progress(text.toString());
            } else if (frame.has("answer")) {
                String answer=frame.getString("answer");
                tools=frame.getInt("tools");
                if (answer.trim().isEmpty() || answer.length()>8192) throw new IOException("Invalid OMP reply.");
                return answer;
            }
        }
        throw new InterruptedIOException();
    }
}
