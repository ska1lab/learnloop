"""Local E10 human review desk. No network needed."""
import argparse
import hashlib
import json
import secrets
import shutil
import webbrowser
from datetime import datetime
from http.server import BaseHTTPRequestHandler, HTTPServer
from pathlib import Path

from rag_eval.dataset import dataset_fingerprint, load_dataset, seal_annotation, validate_dataset
from rag_eval.paired import SEED, digest, sample

ROOT = Path(__file__).resolve().parent
WORK = ROOT / "work"
TRIAL = (1, 4, 19, 26, 61, 71, 46, 91, 81, 101)


def audit_data(folder, trial):
    dataset = load_dataset(folder)
    validate_dataset(dataset)
    questions = {q["id"]: q for q in dataset.questions}
    rows = [questions[f"E10-Q{i:03}"] for i in TRIAL] if trial else list(questions.values())
    for q in rows:
        q["split"] = dataset.split_for(q)
    docs = {}
    for m in dataset.materials:
        mid = m["material_id"]
        docs[mid] = dict(title=m["title"], course=m["course"], versions=[
            dict(version=v["version"], text=dataset.source_text(mid, v["version"]))
            for v in m["versions"]
        ])
    identity = [q["annotation"]["content_sha256"] for q in rows]
    digest = hashlib.sha256(json.dumps([identity, docs, dataset.splits]).encode()).hexdigest()
    return dict(mode="trial" if trial else "audit", rows=rows, docs=docs, key=digest,
                fingerprint=dataset_fingerprint(folder))


def blind_data(path, expected, reviewer, role):
    raw = path.read_bytes()
    digest = hashlib.sha256(raw).hexdigest()
    if digest != expected:
        raise ValueError("盲评包与 4B 提供的 SHA-256 不一致")
    rows = [json.loads(line) for line in raw.decode("utf-8-sig").splitlines()]
    fields = {"label", "question", "prior_turns", "reference_answer", "required_points",
              "grading_notes", "forbidden_content", "type", "candidate_answer", "status",
              "evidence", "citations"}
    labels = set()
    expected_labels = {f"BLIND-{i:03}" for i in range(1, 161)}
    for row in rows:
        if (set(row) != fields or not isinstance(row["label"], str)
                or row["label"] not in expected_labels):
            raise ValueError("请使用正式匿名包，检查字段及编号")
        for key in ("evidence", "citations", "required_points", "forbidden_content"):
            if not isinstance(row[key], list) or not all(isinstance(v, str) for v in row[key]):
                raise ValueError(key)
        if not isinstance(row["prior_turns"], list) or any(
            set(t) != {"role", "content"} or not all(isinstance(v, str) for v in t.values())
            for t in row["prior_turns"]
        ):
            raise ValueError("prior_turns")
        if not all(isinstance(row[k], str) and row[k].strip()
                   for k in ("type", "status", "question", "reference_answer", "grading_notes")):
            raise ValueError("缺少评审信息")
        if row["status"] == "COMPLETED" and (
            not isinstance(row["candidate_answer"], str) or not row["candidate_answer"].strip()
        ):
            raise ValueError("缺少回答")
        if row["status"] != "COMPLETED" and row["candidate_answer"] is not None:
            raise ValueError("请核对失败记录")
        labels.add(row["label"])
    if len(rows) != 160 or len(labels) != 160:
        raise ValueError("需要 160 个唯一编号")
    return dict(mode="blind", key=f"{digest}-{reviewer}-{role}", fingerprint=digest,
                rows=rows, reviewer=reviewer, role=role)


def sample_data(path, receipt, reviewer):
    data = blind_data(path, receipt["packet_sha256"], reviewer, "primary")
    rows, strata = sample(data["rows"])
    fingerprint = digest(rows)
    if (fingerprint != receipt["sample_sha256"] or receipt["seed"] != SEED
            or strata != receipt["eligible"] or len(rows) != receipt["rows"]):
        raise ValueError("抽样清单与锁定记录不一致")
    return dict(data, rows=rows, sample=fingerprint,
                key=f"{data['fingerprint']}-{fingerprint}-{reviewer}")


def render(data):
    def read(name):
        return (ROOT / "desk" / name).read_text(encoding="utf-8")
    payload = json.dumps(data, ensure_ascii=False).replace("<", "\\u003c")
    return (read("index.html").replace("/*STYLE*/", read("style.css"))
            .replace("/*SCRIPT*/", read("desk.js")).replace("/*DATA*/", payload))


def serve(folder, data):
    data["token"] = secrets.token_urlsafe()
    with HTTPServer(("127.0.0.1", 8157), Handler) as server:
        server.data = data
        server.folder = folder
        server.url = "http://127.0.0.1:8157"
        print(server.url, flush=True)
        webbrowser.open(server.url)
        server.serve_forever()


class Handler(BaseHTTPRequestHandler):
    def reply(self, body, mime, status=200):
        self.send_response(status)
        self.send_header("Content-Type", mime + "; charset=utf-8")
        self.send_header("Cache-Control", "no-store")
        self.send_header("X-Frame-Options", "DENY")
        self.end_headers()
        self.wfile.write(body.encode())

    def do_GET(self):
        if self.path != "/" or self.headers.get("Host") != "127.0.0.1:8157":
            return self.send_error(404)
        self.reply(render(self.server.data), "text/html")

    def do_POST(self):
        data = self.server.data
        folder = self.server.folder
        if (self.path != "/seal" or self.headers.get("Origin") != self.server.url
                or self.headers.get("X-Desk") != data["token"]):
            return self.send_error(403)
        try:
            body = json.loads(self.rfile.read(min(2048, int(self.headers["Content-Length"]))))
            if (body["fingerprint"] != data["fingerprint"]
                    or dataset_fingerprint(folder) != data["fingerprint"]):
                raise ValueError("数据已变化，请重新启动并核对")
            q = next(q for q in data["rows"] if q["id"] == body["id"])
            if q["annotation"]["status"] != "draft":
                raise ValueError("已封存")
            now = datetime.now().astimezone().isoformat()
            updated = seal_annotation(folder, q["id"], data["reviewer"], now)
            q["annotation"] = updated["annotation"]
            data["fingerprint"] = dataset_fingerprint(folder)
            self.reply(json.dumps(dict(annotation=q["annotation"], fingerprint=data["fingerprint"])),
                       "application/json")
        except (ValueError, KeyError, TypeError, StopIteration, OSError) as error:
            self.reply(str(error), "text/plain", 409)


def main():
    parser = argparse.ArgumentParser()
    parser.add_argument("mode", choices=["trial", "audit", "blind", "sample"], default="trial", nargs="?")
    parser.add_argument("--reviewer", type=str.strip)
    parser.add_argument("--role", choices=["primary", "secondary"], default="primary")
    parser.add_argument("--packet", type=Path)
    parser.add_argument("--sha256")
    parser.add_argument("--no-open", action="store_true")
    args = parser.parse_args()
    WORK.mkdir(exist_ok=True)
    if args.mode != "trial" and not args.reviewer:
        parser.error("请用 --reviewer 指定匿名复核人编号")
    if args.mode == "audit":
        folder = WORK / "formal-data"
        if not folder.exists():
            shutil.copytree(ROOT / "data", folder)
        return serve(folder, dict(audit_data(folder, False), reviewer=args.reviewer))
    if args.mode == "sample":
        folder = WORK / "J02-sample"
        receipt = json.loads((folder / "receipt.json").read_text(encoding="utf-8"))
        data = sample_data(WORK / "J02-review" / "formal.jsonl", receipt, args.reviewer)
    elif args.mode == "blind":
        if not args.packet or not args.sha256:
            parser.error("请提供 --packet 和 --sha256")
        data = blind_data(args.packet, args.sha256, args.reviewer, args.role)
    else:
        data = audit_data(ROOT / "data", True)
    page = WORK / "J02-sample" / "4C.html" if args.mode == "sample" else WORK / f"{args.mode}.html"
    page.write_text(render(data), encoding="utf-8")
    print(page)
    if not args.no_open:
        webbrowser.open(page.as_uri())


if __name__ == "__main__":
    main()
