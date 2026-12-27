#!/usr/bin/env python3
"""Local OpenAI-compatible mock server used to test RASVEX without a real API key.

Listens on 127.0.0.1:11434 (the Ollama preset URL) and simulates:
- GET/POST /v1/chat/completions
- connection test replies ("OK")
- one tool call (run_shell, plus device_info when the message mentions "device")
- a final answer after tool results arrive
"""
import json
import os
import sys
from http.server import BaseHTTPRequestHandler, ThreadingHTTPServer

LOG = os.environ.get("MOCK_LOG", "/data/data/com.termux/files/usr/tmp/opencode/mock_api.log")
PORT = int(os.environ.get("MOCK_PORT", "11434"))


def log(msg):
    try:
        with open(LOG, "a", encoding="utf-8") as f:
            f.write(msg + "\n")
    except Exception:
        pass


class Handler(BaseHTTPRequestHandler):
    def log_message(self, *args):
        pass

    def do_POST(self):
        length = int(self.headers.get("Content-Length", "0") or 0)
        raw = self.rfile.read(length)
        try:
            body = json.loads(raw.decode("utf-8"))
        except Exception:
            return self.send_json(400, {"error": {"message": "invalid JSON"}})
        msgs = body.get("messages", [])
        tools = body.get("tools") or []
        last = msgs[-1] if msgs else {}
        log("POST %s model=%s msgs=%d tools=%d auth=%s last_role=%s" % (
            self.path, body.get("model"), len(msgs), len(tools),
            "yes" if self.headers.get("Authorization") else "no", last.get("role")))
        if not self.path.rstrip("/").endswith("/chat/completions"):
            return self.send_json(404, {"error": {"message": "unknown path " + self.path}})

        if last.get("role") == "tool":
            content = str(last.get("content", ""))
            return self.send_text("Mock agent: tool finished. Output:\n" + content[:500])

        if tools and last.get("role") == "user":
            text = str(last.get("content", ""))
            arg = json.dumps({"command": "id && echo hello-from-rasvex && echo $((6*7))"})
            calls = [{"id": "call_mock_1", "type": "function",
                      "function": {"name": "run_shell", "arguments": arg}}]
            if "device" in text.lower():
                calls.append({"id": "call_mock_2", "type": "function",
                              "function": {"name": "device_info", "arguments": "{}"}})
            return self.send_json(200, {
                "id": "mock-1", "object": "chat.completion",
                "choices": [{"index": 0, "finish_reason": "tool_calls",
                             "message": {"role": "assistant", "content": None, "tool_calls": calls}}]})

        return self.send_text("Mock agent: hello! You said: " + str(last.get("content", ""))[:200])

    def send_text(self, text):
        return self.send_json(200, {
            "id": "mock-2", "object": "chat.completion",
            "choices": [{"index": 0, "finish_reason": "stop",
                         "message": {"role": "assistant", "content": text}}]})

    def send_json(self, code, obj):
        data = json.dumps(obj).encode("utf-8")
        self.send_response(code)
        self.send_header("Content-Type", "application/json")
        self.send_header("Content-Length", str(len(data)))
        self.end_headers()
        self.wfile.write(data)


if __name__ == "__main__":
    log("--- mock server starting on 127.0.0.1:%d ---" % PORT)
    print("mock server listening on 127.0.0.1:%d" % PORT, flush=True)
    ThreadingHTTPServer(("127.0.0.1", PORT), Handler).serve_forever()
