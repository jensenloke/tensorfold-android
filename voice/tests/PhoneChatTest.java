package com.thinkoff.tensorfold;
import java.io.*;
import java.util.*;
import org.json.*;

public class PhoneChatTest {
    private static void check(boolean pass) { if (!pass) throw new AssertionError(); }
    private static class Fake implements PhoneChat.Events {
        String text="", status="";
        boolean allowed;
        public void status(String value,boolean fresh){status=value;}
        public void progress(String part){text=part;}
        public boolean confirm(String detail){return allowed;}
    }

    public static void main(String[] args) throws Exception {
        Fake host=new Fake();
        StringWriter response=new StringWriter();
        String stream="{\"status\":\"Checking phone…\"}\n{\"approval\":\"Sample\",\"id\":\"token\"}\n"+
            "{\"delta\":\"Hi\"}\n{\"delta\":\" there.\"}\n{\"answer\":\"Hi there.\",\"tools\":1}\n";
        PhoneChat job=new PhoneChat();
        String result=job.replies(new BufferedReader(new StringReader(stream)),response,host);
        check(result.equals("Hi there.") && host.text.equals(result) && job.tools==1);
        check(host.status.equals("Checking phone…"));
        JSONObject denial=new JSONObject(response.toString());
        check(!denial.getBoolean("allow") && denial.getString("id").equals("token"));
        check(PhoneChat.session().matches("[0-9a-f]{32}"));
        check(PhoneChat.proof("a".repeat(64),"test").equals("136464c2df07527656416b854b09b34a5c82fa5dd59cbaf93c18b3648302f14c"));
        for (String bad : new String[]{"{\"delta\":\"partial\"}\n","{\"error\":\"timeout\"}\n","{\"answer\":\"\",\"tools\":0}\n"}) {
            try { new PhoneChat().replies(new BufferedReader(new StringReader(bad)),response,host); throw new AssertionError(); }
            catch (IOException expected) {}
        }
        job.cancel();
        try { job.replies(new BufferedReader(new StringReader(stream)),response,host); throw new AssertionError(); }
        catch (InterruptedIOException expected) {}
        System.out.println("OMP protocol, authentication, approval, partial failure and stop passed.");
    }
}
