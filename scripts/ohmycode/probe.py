"""Loopback-only OpenAI chat fixture for a disposable Android emulator."""
import json
import time
from http.server import BaseHTTPRequestHandler, ThreadingHTTPServer

MODEL = "mobile-probe"
PORT = 18454
PROMPT = "Check demo.txt"
BEFORE = "mobile-40-ready"
AFTER = "mobile-40-tested"


def step(request):
    tools = {t["function"]["name"] for t in request.get("tools", [])}
    messages = request["messages"]
    index = max((i for i, m in enumerate(messages) if m["role"] == "user"), default=-1)
    if index < 0 or PROMPT not in str(messages[index]["content"]) or not tools:
        return "Mobile check"
    outputs = [str(m["content"]) for m in messages[index + 1:] if m["role"] == "tool"]
    print("Tool results:", len(outputs), "available:", sorted(tools), flush=True)
    if not outputs:
        return "read", {"path": "demo.txt"}
    if AFTER in outputs[0]:
        if len(outputs) == 1:
            return "shell", {"command": "git diff -- demo.txt"}
        return diff_result(outputs[-1])
    if BEFORE not in outputs[0]:
        return "Read incomplete"
    if len(outputs) == 1:
        return "edit", {"path": "demo.txt", "oldString": BEFORE, "newString": AFTER}
    if len(outputs) == 2:
        return "read", {"path": "demo.txt"}
    if AFTER not in outputs[2]:
        return "Could not verify edit"
    if len(outputs) == 3:
        print("PASS: verified edit by reading the file", flush=True)
        return "shell", {"command": "git diff -- demo.txt"}
    return diff_result(outputs[-1])


def diff_result(output):
    if "-" + BEFORE in output and "+" + AFTER in output:
        print("PASS: verified diff", flush=True)
        return "OhMyCode на Android. Прочитал demo.txt, изменил строку и проверил git diff."
    print("FAIL: no diff returned by shell", flush=True)
    return "Файл demo.txt обновлён. Повторное чтение подтвердило изменение. Не удалось получить git diff через shell."


class Probe(BaseHTTPRequestHandler):
    def do_POST(self):
        if self.path != "/v1/chat/completions":
            return self.send_error(404)
        size = int(self.headers.get("Content-Length", "0"))
        if not 0 < size < 2_000_000:
            return self.send_error(400)
        request = json.loads(self.rfile.read(size))
        if request.get("model") != MODEL or self.headers.get("Authorization") != "Bearer local-emulator-only":
            return self.send_error(403)
        answer = step(request)
        call = isinstance(answer, tuple)
        reason = "tool_calls" if call else "stop"
        if call:
            name, args = answer
            fields = {"tool_calls": [{"id": "call_" + name, "type": "function",
                       "function": {"name": name, "arguments": json.dumps(args)}}]}
        else:
            fields = {"content": answer}
        base = {"id": "chatcmpl-" + str(time.time_ns()), "model": MODEL, "created": int(time.time())}
        self.send_response(200)
        if not request.get("stream"):
            self.send_header("Content-Type", "application/json")
            self.end_headers()
            self.wfile.write(json.dumps({**base, "object": "chat.completion", "choices": [{
                "index": 0, "message": {"role": "assistant", **fields}, "finish_reason": reason}]}).encode())
            return
        self.send_header("Content-Type", "text/event-stream")
        self.end_headers()
        if call:
            fields["tool_calls"][0]["index"] = 0
            chunks = [fields]
        else:
            chunks = [{"content": answer[i:i+10]} for i in range(0, len(answer), 10)]
        for delta in [{"role": "assistant"}, *chunks, {}]:
            data = {**base, "object": "chat.completion.chunk", "choices": [
                {"index": 0, "delta": delta, "finish_reason": None if delta else reason}]}
            self.wfile.write(("data: " + json.dumps(data) + "\n\n").encode())
            self.wfile.flush()
            time.sleep(.08)
        self.wfile.write(b"data: [DONE]\n\n")


if __name__ == "__main__":
    ThreadingHTTPServer(("127.0.0.1", PORT), Probe).serve_forever()
