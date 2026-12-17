"""Host-only checks of the private RPC transport with synthetic events."""
from pathlib import Path
import sys
import unittest
import io
import json
sys.path.insert(0,str(Path(__file__).resolve().parents[1]/"termux"))
import voice_agent as agent


class Peer:
    def __init__(self, allow=False):
        self.events=[]
        self.allow=allow

    def emit(self,**data):
        self.events.append(data)

    def confirm(self,detail):
        self.events.append(detail)
        return self.allow


class Sim(agent.Agent):
    def __init__(self,events):
        super().__init__()
        self.events=events
        self.stdin=io.BytesIO()
        self.proc=self

    def start(self,*_):
        return False

    def frames(self,peer):
        for event in self.events:
            yield event
        yield dict(type="prompt_result",status="completed",id=json.loads(self.stdin.getvalue().splitlines()[0])["id"])


class Tests(unittest.TestCase):
    request=dict(model=next(iter(agent.MODELS)),session="a"*32,question="My phone system")

    def test_normalize(self):
        for phrase in ["My phone system","Can you access my phone system?", "Show me my phone's stats"]:
            self.assertEqual(agent.canonical(phrase),"Show my phone stats")
        for phrase in ["don't check my phone stats", "How would I check my phone stats?", "My phone system and email"]:
            self.assertEqual(agent.canonical(phrase),phrase)
        for text in ["!ls", " /login", "Show stats\n/sh", "@secrets"]:
            with self.assertRaises(ValueError): agent.canonical(text)

    def test_hidden_ack(self):
        p=Peer()
        Sim([dict(type="tool_execution_start",toolName="workbench"),
             dict(type="message_update",assistantMessageEvent=dict(type="text_delta",delta="OK")),
             dict(type="message_end",message=dict(role="assistant",stopReason="stop",content=[dict(type="text",text="99% charged")]))]).ask(p,self.request)
        self.assertFalse(any("delta" in row for row in p.events))
        self.assertEqual(p.events[-1],dict(answer="99% charged",tools=1))

    def test_approve_once(self):
        frame=dict(type="extension_ui_request",method="select",approval=True,id="id",title="Allow Bash",options=["Approve Once","Approve session","Deny"])
        for allow in [False,True]:
            sim=Sim([frame])
            with self.assertRaises(RuntimeError): sim.ask(Peer(allow),self.request)
            records=sim.stdin.getvalue().splitlines()
            if allow:
                self.assertEqual(json.loads(records[-1]),dict(type="extension_ui_response",id="id",value="Approve Once"))
            else:
                self.assertEqual(len(records),1)
        with self.assertRaises(RuntimeError): Sim([{**frame,"options":["Approve session","Deny"]}]).ask(Peer(True),self.request)


if __name__=="__main__":
    unittest.main()
