"""Collects PuriPuly's own reference values for typed and spoken lines into the test data.

Run it again when PuriPuly changed its prompts or requests:
    python3 -I tools/reference.py path/to/PuriPuly-heart
Copy its data/prompts files to app/src/main/resources/puripuly as well.
"""
import json
import re
import sys
from pathlib import Path

values = Path(sys.argv[1]) / "protocol" / "values"
target = Path(__file__).resolve().parent.parent / "app" / "src" / "test" / "resources" / "upstream.json"


def read(name):
    return json.loads((values / name).read_text(encoding="utf-8"))


SERVICES = {"index", "gemma", "deepseek_openrouter", "deepseek", "luna_openrouter", "luna", "qwen",
            "compatible", "compatible_with_key"}
recorded = read("translation/requests.json")
prompts = [{key: one[key] for key in ("luna", "source", "target", "rendered")}
           for one in read("translation/prompts.json")
           if one["channel"] == "self" and one["kind"] == "final" and not one["prompt"]]
plain = recorded["requests"]["plain"]
requests = [{"service": one["service"], "sent": [
                {"url": sent["url"], "key": dict(sent["headers"]).get("authorization"), "body": sent["body"]}
                for sent in one["sent"]]}
            for one in recorded["sent"] if one["case"] == "plain" and one["service"] in SERVICES]

# Other channels only differ in their label, so these cover how context is written
messages = []
for name, case in recorded["requests"].items():
    if case["participants"] or case["neighbours"] or not case["context"]:
        continue
    sent = next(one["sent"][0]["body"] for one in recorded["sent"] if one["case"] == name and one["service"] == "deepseek")
    user = json.loads(sent)["messages"][1]["content"]
    messages.append({"text": case["text"], "target": case["target"],
                     "context": [{"text": one["text"], "translations": one["translations"]} for one in case["context"]],
                     "user": re.sub(r"(?m)^- \[peer[^\]]*\]", "- [self]", user)})

answers = [{"service": one["service"], "status": one["answers"][0]["status"], "body": one["answers"][0]["body"],
            "text": one["result"].get("text"), "category": one["result"].get("category")}
           for one in read("translation/responses.json")["answers"] if len(one["answers"]) == 1]

# The first line of each recording, which starts on the first route
races = []
for one in read("translation/races.json"):
    if one["service"] == "index":
        continue
    first = one["calls"][0]
    seen = [[at - first["begins"], what, step] for at, call, what, step in one["seen"] if call == 0]
    races.append({"service": one["service"], "script": first["script"], "cancelled": first["cancelled"], "seen": seen})

# Recordings sent to a custom service. Extra fields are left out, nothing here can set them
uploads = [{"endpoint": one["settings"]["endpoint"], "model": one["settings"]["model"], "source": one["source"]["fixed"],
            "url": one["sent"]["url"], "key": one["sent"]["headers"]["authorization"], "parts": one["sent"]["parts"]}
           for one in read("custom/requests.json")
           if one["provider"] == "custom_offline" and not one["settings"]["extra"]]

pages = [{key: one[key] for key in ("width", "text", "pages")} for one in read("chatbox/pages.json")]
connections = read("translation/connections.json")

target.parent.mkdir(parents=True, exist_ok=True)
target.write_text(json.dumps({
    "plain": {key: plain[key] for key in ("text", "source", "target")}, "prompts": prompts, "requests": requests,
    "messages": messages, "answers": answers, "races": races, "uploads": uploads, "pages": pages, "addresses": connections["base_urls"],
    "fields": connections["extra_fields"], "languages": connections["languages"],
}, ensure_ascii=False, indent=0) + "\n", encoding="utf-8")
print({name: len(part) for name, part in json.loads(target.read_text(encoding="utf-8")).items()})
