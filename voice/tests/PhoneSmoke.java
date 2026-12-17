package com.thinkoff.tensorfold;
import java.nio.file.Files;
import java.nio.file.Paths;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.atomic.AtomicLong;
/** Execute via app_process from private Termux storage. No mic, spoken output or persistent chat. */
public class PhoneSmoke {
    public static void main(String[] args) throws Exception {
        String key = new String(Files.readAllBytes(Paths.get(args[0]))).trim();
        for (String model : new String[]{PhoneChat.SMALL,PhoneChat.LARGE}) {
            List<String> turns = new ArrayList<>();
            for (String q : new String[]{"My fictional dog is called Pepper. What is my dog's name?", "Spell that name one letter at a time."}) {
                long start = System.nanoTime();
                AtomicLong first = new AtomicLong(), segment = new AtomicLong();
                SpeechText.Stream speech = new SpeechText.Stream();
                String answer = new PhoneChat().run(key, PhoneChat.request(model, turns, q), text -> {
                    first.compareAndSet(0, System.nanoTime());
                    if (!speech.update(text, false).isEmpty()) segment.compareAndSet(0, System.nanoTime());
                });
                if (!speech.update(answer,true).isEmpty()) segment.compareAndSet(0,System.nanoTime());
                System.out.println(model+" first="+(first.get()-start)/1000000+"ms speakable="+(segment.get()-start)/1000000+
                        "ms complete="+(System.nanoTime()-start)/1000000+"ms "+answer.substring(0, Math.min(answer.length(), 140)));
                turns.add(q);
                turns.add(answer);
            }
        }
    }
}
