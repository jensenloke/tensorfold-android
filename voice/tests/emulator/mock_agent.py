import sys, time, tempfile, threading
from pathlib import Path
sys.path.insert(0,str(Path(__file__).resolve().parents[2]/"termux"))
import voice_agent as a
class Fake:
 lock=threading.Lock()
 proc=None
 def ask(self,peer,request):
  peer.emit(status="Test",fresh=False)
  for word in ["Hello"," from"," the phone."]:
   peer.emit(delta=word)
   time.sleep(.1)
  peer.emit(answer="Hello from the phone.",tools=0)
with tempfile.TemporaryDirectory() as root:
 a.ROOT=Path(root)
 (a.ROOT/"omp.key").write_text("a"*64)
 a.AGENT=Fake()
 with a.Server(("127.0.0.1",0),a.Peer) as s:
  print(s.server_address[1],flush=True)
  s.serve_forever()
