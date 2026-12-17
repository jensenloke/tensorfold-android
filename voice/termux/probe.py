"""Smoke test with local data. Never approve a tool request."""
import json
import os
import secrets
import socket
import sys
import time
from voice_agent import ROOT, ADDRESS, MODELS, auth, send, receive

def exchange(model,session,question):
    with socket.create_connection(ADDRESS,5) as conn:
        conn.settimeout(180)
        with conn.makefile("rwb") as stream:
            client=secrets.token_hex(32)
            nonce=receive(stream)["nonce"]
            key=(ROOT/"omp.key").read_bytes().strip()
            send(stream,client=client,proof=auth(key,"client:"+nonce+client))
            assert receive(stream)["proof"]==auth(key,"server:"+client+nonce)
            send(stream,model=model,session=session,question=question)
            start=time.monotonic()
            while True:
                frame=receive(stream)
                if "approval" in frame:
                    print("Approval requested. Denying.",flush=True)
                    send(stream,id=frame["id"],allow=False)
                if "answer" in frame or "error" in frame:
                    print(round(time.monotonic()-start,2),str(frame)[:350],flush=True)
                    return frame


if __name__=="__main__":
    model=list(MODELS)[int(sys.argv[1])]
    session=secrets.token_hex(16)
    for q in sys.argv[2:] or ["My phone system","How much battery do I have left?", "How much storage do I have left?"]:
        exchange(model,session,q)
