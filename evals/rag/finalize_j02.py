"""Recompute #157 4D from the locked local archive. No model calls or changes to raw reviews."""
from collections import Counter
from pathlib import Path
from statistics import mean, median
import hashlib
import json

from rag_eval.dataset import load_dataset, validate_dataset
from rag_eval.final_review import check, check_score, human_scores, agreement
from rag_eval.paired import DIMS
from rag_eval.review import verify_freeze
from rag_eval.scoring import score_runs, ANSWER_TARGETS
from workbench import WORK, ROOT, blind_data, sample_data

ARCHIVE = WORK / "formal157"
JUDGE = WORK / "formal157-judge-v3"
OUTPUT = WORK / "4D"
EVIDENCE = ROOT.parents[1] / "docs/subsystems/evidence"
CLAIMS = ("total_claims", "supported_claims")
CITES = ("reviewed_citations", "supported_citations")
FIELDS = DIMS + ("refusal",) + CLAIMS + CITES


def read(path):
    return json.loads(path.read_text(encoding="utf8"))


def sha(path):
    return hashlib.sha256(path.read_bytes()).hexdigest()


def save(path, obj):
    if path.exists():
        check(read(path) == obj, f"output differs: {path}")
        return
    path.write_text(json.dumps(obj, ensure_ascii=False, indent=2) + "\n", encoding="utf8")


def inputs():
    audit = read(EVIDENCE / "issue-157-4c.json")
    receipt = read(WORK / "J02-sample/receipt.json")
    packet = WORK / "J02-review/formal.jsonl"
    check(receipt["packet_sha256"] == audit["packetSha256"] and
          receipt["sample_sha256"] == audit["sampling"]["sampleSha256"], "sample")
    lock = read(OUTPUT / "human-lock.json")
    check(lock["packet"] == receipt["packet_sha256"] and lock["sample"] == receipt["sample_sha256"], "lock")
    original = OUTPUT / (lock["original_sha256"] + ".json")
    check(sha(original) == lock["original_sha256"], "human hash")
    human = human_scores(sample_data(packet, receipt, lock["reviewer"]), read(original))
    rows = {r["label"]: r for r in blind_data(packet, lock["packet"], lock["reviewer"], "primary")["rows"]}
    machine = read(JUDGE / "machine.json")
    check(sha(JUDGE / "machine.json") == read(JUDGE / "locked.json")["machine_sha256"]
          == audit["machine"]["resultSha256"], "machine hash")
    check(machine["protocol"] == sha(JUDGE / "protocol.json") == audit["machine"]["protocolSha256"]
          and all(machine[k] == v for k, v in receipt.items()), "judge protocol")
    ai = {s["label"]: s for s in machine["scores"]}
    check(len(ai) == len(machine["scores"]) == 151 and
          set(ai) == {k for k, r in rows.items() if r["status"] == "COMPLETED"} and
          set(machine["excluded"]) == set(rows)-set(ai), "coverage")
    for key, score in ai.items():
        check_score(rows[key], score)
        check(score["source"] == "machine", "source")
    ds = load_dataset(WORK / "formal-data")
    validate_dataset(ds, require_verified=True)
    frozen = ARCHIVE / "frozen.json"
    binding = read(ARCHIVE / "private/binding.json")
    meta = read(EVIDENCE / "issue-157-4ab.json")
    check(sha(frozen) == binding["frozen_sha256"] == meta["4B"]["freezeSha256"], "freeze hash")
    check(verify_freeze(ds, frozen)["parameters"] == read(ARCHIVE / "protocol.json"), "parameters")
    for file, fingerprint in read(ARCHIVE / "checksums.json").items():
        check(sha(ARCHIVE / file) == fingerprint, file)
    mapping = ARCHIVE / "private/mapping.json"
    check(sha(mapping) == binding["mapping_sha256"] and binding["packet_sha256"] == lock["packet"], "mapping")
    links = {r["label"]: r for r in read(mapping)}
    check(len(read(mapping)) == len(links) == 160 and set(links) == set(rows), "labels")
    for ids, count in [(rows, 80), (human, 16)]:
        questions = {links[k]["question_id"] for k in ids}
        check(len(questions) == count and all(
            {links[k]["group"] for k in ids if links[k]["question_id"] == q} == {"plain_model", "course_rag"}
            for q in questions), "pairing")
    return ds, rows, links, ai, human, lock


def ratio(a, b):
    return dict(numerator=a, denominator=b, value=a/b if b else None)


def summarize(scores):
    result = {}
    for dim in DIMS:
        values = [s[dim] for s in scores if s[dim] is not None]
        result[dim] = ratio(sum(values), len(values))
    for name, (den, num) in [("answer_faithfulness", CLAIMS), ("citation_content_support", CITES)]:
        result[name] = ratio(sum(s[num] for s in scores), sum(s[den] for s in scores))
    return result


def report():
    ds, rows, links, ai, human, lock = inputs()
    qmap = {q["id"]: q for q in ds.questions}
    zero = {k for k, s in human.items() if not s["total_claims"]}
    changed = {k for k in zero if ai[k]["total_claims"] > 0}
    supplement = {}
    differences = {}
    for k, s in human.items():
        differences[k] = {f: [s[f], ai[k][f]] for f in FIELDS if s[f] != ai[k][f]}
        if k in changed:
            supplement[k] = dict(source="machine", original=[0, 0],
                                 total_claims=ai[k]["total_claims"], supported_claims=ai[k]["supported_claims"])
    results = dict(human_sha256=lock["original_sha256"], machine_sha256=sha(JUDGE / "machine.json"),
                   zero=len(zero), supplemented=len(changed), groups={}, agreement={})
    for f in FIELDS:
        keys = set(human)-zero if f in CLAIMS else set(human)
        results["agreement"][f] = agreement([(human[k][f], ai[k][f]) for k in keys], f in DIMS)
    results["differences"] = {f: sum(f in d for d in differences.values()) for f in FIELDS}
    for name, group in [("plain0", "plain_model"), ("rag0", "course_rag")]:
        runs = read(ARCHIVE / (name + ".json"))
        by_id = {r["run_id"]: r for r in runs}
        ids = [k for k in rows if links[k]["group"] == group]
        check({links[k]["run_id"] for k in ids} == set(by_id) and len(by_id) == 80, "run ids")
        for k in ids:
            row, link = rows[k], links[k]
            r = by_id[link["run_id"]]
            q = qmap[r["question_id"]]
            check(link["question_id"] == q["id"] and link["split"] == ds.split_for(q) == "test", k)
            check(r["status"] == row["status"] and row["question"] == q["question"]
                  and row["type"] == q["type"] and row["reference_answer"] == q["reference_answer"], k)
            answer = r.get("answer", {}).get("text")
            if answer == "" and r["business_result"] == "INSUFFICIENT_EVIDENCE":
                answer = "〔系统状态〕依据不足，未返回回答正文。"
            check(answer == row["candidate_answer"], k)
        objective = score_runs(ds, runs, None, split="test", group=group)
        check(objective == read(ARCHIVE / (name + "-report.json")), "objective report")
        machine = summarize([ai[k] for k in ids if k in ai])
        samples = [k for k in ids if k in human]
        raw = summarize([human[k] for k in samples])
        mixed = summarize([dict(human[k], **supplement.get(k, {})) for k in samples])
        program = {k: v for k, v in objective["answer"].items() if k not in machine}
        if group == "course_rag":
            program.update(objective["retrieval"])
            for k, metric in machine.items():
                metric["target"] = ANSWER_TARGETS[k][1]
                metric["meets_target"] = metric["value"] >= metric["target"] if metric["denominator"] else None
        times = sorted(r["latency_ms"] for r in runs)
        results["groups"][group] = dict(
            counts=objective["run_counts"], program=program, machine=machine, human_original=raw,
            machine_on_sample=summarize([ai[k] for k in samples]),
            mixed_claims_only=mixed["answer_faithfulness"], supplemented=len(changed.intersection(samples)),
            no_evidence_na=sum(k in ai and rows[k]["type"] == "no_evidence" for k in ids),
            latency_ms=dict(n=len(times), mean=mean(times), median=median(times), p95=times[75]),
            usage=read(ARCHIVE / "private/usage.json")["groups"][name],
            failures=dict(Counter(r.get("finish_reason") for r in runs if r["status"] != "COMPLETED")))
    save(OUTPUT / "supplement.json", supplement)
    save(OUTPUT / "disagreements.json", differences)
    save(OUTPUT / "summary.json", results)
    return results


if __name__ == "__main__":
    print(json.dumps(report()["agreement"], ensure_ascii=False))
