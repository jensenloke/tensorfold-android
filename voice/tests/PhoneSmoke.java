package com.thinkoff.tensorfold;
import java.nio.file.Files;
import java.nio.file.Paths;

/** Run from native Termux. Never authorize actions on behalf of the user. */
public class PhoneSmoke {
    public static void main(String[] args) throws Exception {
        String key = new String(Files.readAllBytes(Paths.get(args[0]))).trim();
        for (String model : new String[]{PhoneChat.SMALL,PhoneChat.LARGE}) {
            String session=PhoneChat.session();
            for (String q : new String[]{"My phone system","What is my battery percentage?","How much storage do I have left?"}) {
                long start=System.nanoTime();
                PhoneChat turn=new PhoneChat();
                String answer=turn.run(key,session,model,q,new PhoneChat.Events() {
                    public void status(String text,boolean fresh) {}
                    public void progress(String text) {}
                    public boolean confirm(String detail) { return false; }
                });
                if (turn.tools!=1 || !(answer.contains("Android") || answer.contains("Shared storage")))
                    throw new AssertionError("Missing tool receipt for "+q);
                System.out.println(model+" "+q+" "+(System.nanoTime()-start)/1000000+" ms, one verified read");
            }
        }
    }
}
