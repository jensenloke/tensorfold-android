"""Authenticated on-device transport for one persistent OMP RPC session. No transcript logs."""
import hashlib
import hmac
import json
import os
from pathlib import Path
import re
import secrets
import select
import signal
import socket
import socketserver
import subprocess
import sys
import threading
import time

ROOT = Path.home() / ".local/share/local-ai-mobile"
HERE = Path(__file__).resolve().parent
ADDRESS = ("127.0.0.1", 18766)
MODELS = {"qwen3.5-4b-32k":"phone", "qwen4-35b-a3b-32k":"35b"}
VOICE = ("This is a hands-free conversation. Answer in one or two short spoken sentences in plain text. "
         "Use workbench for phone stats, battery, storage, app inventory and recent camera photos. "
         "Use actual results. Never invent a reading. No markdown or spoken tool instructions. "
         "Never retry a denied action. The user confirms shell commands on screen.")


def canonical(text):
    if not isinstance(text, str) or len(text) > 1200 or re.search(r"[\x00-\x1f]", text):
        raise ValueError("Please use one short question.")
    text = text.strip()
    if not text or text.startswith(("/", "!", "$", "@", "#", ">", "~", "\\")):
        raise ValueError("Use plain speech. Terminal shortcuts are disabled here.")
    q = " ".join(text.lower().replace("’", "'").split()).rstrip(" .?!")
    q = re.sub(r"^(?:please )?(?:(?:can|could|would) you |are you able to )?", "", q)
    q = re.sub(r" (?:right now|please|now)$", "", q)
    if re.fullmatch(r"(?:(?:check|access|show(?: me)?|tell me (?:more )?about|give me|what(?:'s| is| are)) )?"
                    r"(?:(?:my|this|the) )?(?:oppo|device|phone)(?:'s)? (?:system|system info(?:rmation)?|system stats|stats|details|status|specs|overview)", q):
        return "Show my phone stats"
    if re.fullmatch(r"(?:how much (?:charge|battery(?: life)?) (?:do i have|is) left|(?:what(?:'s| is)|check|tell me|show me)(?: my| the)?(?: phone(?:'s)?)? battery(?: (?:percentage|level|charge|status))?)", q):
        return "Check my battery"
    if re.fullmatch(r"how much (?:free )?(?:storage(?: space)?|space) (?:is (?:left|available)|do i have(?: left)?)(?: on my phone)?",q):
        return "Show my storage"
    if re.fullmatch(r"(?:how many|what|which) (?:apps|applications) (?:are installed|do i have(?: installed)?)(?: on my phone)?",q):
        return "How many apps do I have installed?"
    return text


def auth(key, data):
    return hmac.new(key, ("omp-voice-1:"+data).encode(),hashlib.sha256).hexdigest()


def send(stream, **fields):
    stream.write((json.dumps(fields,ensure_ascii=False)+"\n").encode())
    stream.flush()


def receive(stream):
    raw=stream.readline(65537)
    if not raw or len(raw)>65536 or not raw.endswith(b"\n"):
        raise ConnectionError()
    value=json.loads(raw)
    if not isinstance(value,dict):
        raise ConnectionError()
    return value


class Agent:
    def __init__(self):
        self.proc=None
        self.lock=threading.Lock()
        self.last=0
        self.identity=None

    def stop(self):
        p,self.proc=self.proc,None
        self.identity=None
        if p is None:
            return
        try:
            if p.poll() is None:
                os.killpg(p.pid,signal.SIGTERM)
                try:
                    p.wait(timeout=1)
                except subprocess.TimeoutExpired:
                    os.killpg(p.pid,signal.SIGKILL)
                    p.wait(timeout=2)
        except ProcessLookupError:
            pass
        p.stdin.close()
        p.stdout.close()

    def start(self, session, model):
        if self.proc and self.proc.poll() is None and self.identity==(session,model):
            return False
        self.stop()
        self.proc=subprocess.Popen(["bash",str(ROOT/"omp-termux"),MODELS[model],
            "--no-session","--mode","rpc","--append-system-prompt",VOICE,
            "-e",str(HERE/"gate.mjs")],cwd=ROOT,stdin=subprocess.PIPE,
            stdout=subprocess.PIPE,stderr=subprocess.DEVNULL,start_new_session=True)
        self.identity=(session,model)
        return True

    def frames(self, peer):
        pending=b""
        deadline=time.monotonic()+300
        fd=self.proc.stdout.fileno()
        while time.monotonic()<deadline:
            ready,_,_=select.select([fd,peer.connection],[],[],2)
            if peer.connection in ready:
                raise ConnectionError("Disconnected")
            if not ready:
                peer.emit(status="Working on device…")
                continue
            block=os.read(fd,65536)
            if not block:
                raise RuntimeError("OMP stopped. Please retry.")
            lines=(pending+block).split(b"\n")
            pending=lines.pop()
            if len(pending)>1048576:
                raise RuntimeError("OMP event too large.")
            for line in lines:
                if line.startswith(b"{"):
                    yield json.loads(line)
        raise RuntimeError("OMP timed out. Please try a shorter request.")

    def ask(self, peer, request):
        session,model=request.get("session"),request.get("model")
        if not isinstance(session,str) or not re.fullmatch("[a-f0-9]{32}",session) or model not in MODELS:
            raise ValueError("Invalid voice session.")
        q=canonical(request.get("question"))
        fresh=self.start(session, model)
        peer.emit(status="Starting OMP…" if fresh else "Asking OMP…", fresh=fresh)
        tag=secrets.token_hex(12)
        send(self.proc.stdin,type="prompt",id=tag,message=q)
        final=""
        tools=0
        denied=False
        streamed=""
        for e in self.frames(peer):
            event=e.get("type")
            if event=="response" and e.get("id")==tag and not e.get("success"):
                raise RuntimeError("OMP could not accept that prompt.")
            if event=="extension_ui_request":
                method=e.get("method")
                if method not in ("select","confirm","input","editor","custom"):
                    continue
                if denied:
                    raise RuntimeError("Action declined.")
                choice=next((v for v in e.get("options",[]) if v in ("Approve Once","Approve")),None)
                allowed=(method=="select" and e.get("approval") and choice) or (
                    method=="confirm" and e.get("title")=="Confirm phone-lab operation")
                detail="\n".join(filter(None,[e.get("title"),e.get("message")]))
                if not allowed or not detail or len(detail)>3500:
                    raise RuntimeError("This action requires the Termux interface.")
                approved=peer.confirm(detail)
                if not approved:
                    raise RuntimeError("Action declined. No approval was sent.")
                data={"value":choice} if method=="select" else {"confirmed":True}
                send(self.proc.stdin,type="extension_ui_response",id=e["id"],**data)
            if event=="tool_execution_start":
                tools+=1
                if tools>6:
                    raise RuntimeError("Stopped after six tool calls.")
                peer.emit(status="Checking phone…" if e.get("toolName")=="workbench" else "Running approved command…")
            if event=="tool_execution_end" and e.get("isError"):
                denied=True
            if event=="message_update" and not tools:
                delta=e.get("assistantMessageEvent",{})
                if delta.get("type")=="text_delta":
                    part=delta.get("delta","")
                    streamed+=part
                    if len(streamed)>8192:
                        raise RuntimeError("Reply too long.")
                    if part:
                        peer.emit(delta=part)
            if event=="message_end":
                msg=e.get("message",{})
                if msg.get("role")=="assistant" and msg.get("stopReason") in ("stop","length"):
                    final="".join(c.get("text","") for c in msg.get("content",[]) if c.get("type")=="text")
            if event=="prompt_result" and e.get("id")==tag:
                if e.get("status")!="completed" or not final.strip() or len(final)>8192:
                    raise RuntimeError("No complete reply from OMP. Please retry.")
                peer.emit(answer=final,tools=tools)
                return


AGENT=Agent()


class Peer(socketserver.StreamRequestHandler):
    def emit(self,**fields):
        send(self.wfile,**fields)

    def confirm(self,detail):
        token=secrets.token_hex(12)
        self.emit(approval=detail,id=token)
        self.connection.settimeout(75)
        response=receive(self.rfile)
        return response.get("id")==token and response.get("allow") is True

    def handle(self):
        self.connection.settimeout(5)
        try:
            nonce=secrets.token_hex(32)
            key=(ROOT/"omp.key").read_bytes().strip()
            self.emit(nonce=nonce)
            hello=receive(self.rfile)
            client=hello.get("client","")
            if not re.fullmatch("[0-9a-f]{64}",client) or not hmac.compare_digest(
                    auth(key,"client:"+nonce+client),hello.get("proof","")):
                return
            self.emit(proof=auth(key,"server:"+client+nonce))
            request=receive(self.rfile)
            if not AGENT.lock.acquire(False):
                self.emit(error="Another voice request is running.")
                return
            try:
                try:
                    AGENT.ask(self,request)
                except Exception as e:
                    AGENT.stop()
                    self.emit(error=str(e) if type(e) in (ValueError,RuntimeError) else "OMP connection interrupted.")
                finally:
                    AGENT.last=time.monotonic()
            finally:
                AGENT.lock.release()
        except (OSError,ValueError,TypeError):
            return


class Server(socketserver.ThreadingTCPServer):
    allow_reuse_address=True
    daemon_threads=True
    def handle_error(self,request,client_address):
        pass # never log voice or agent frames
    def service_actions(self):
        if AGENT.proc and time.monotonic()-AGENT.last>900 and AGENT.lock.acquire(False):
            try:
                if time.monotonic()-AGENT.last>900:
                    AGENT.stop()
            finally:
                AGENT.lock.release()


if __name__=="__main__":
    os.umask(0o077)
    def shutdown(*_):
        AGENT.stop()
        sys.exit(0)
    signal.signal(signal.SIGTERM,shutdown)
    with Server(ADDRESS,Peer) as server:
        server.serve_forever()
