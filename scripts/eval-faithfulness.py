#!/usr/bin/env python3
"""
Generation-layer Faithfulness & Citation Accuracy binary evaluation (LLM-as-a-Judge)
with optional 10-item human calibration comparison.

Usage:
  # Run live retrieval + generation + binary Yes/No LLM judge:
  $env:DEEPSEEK_API_KEY = "..."
  python scripts/eval-faithfulness.py --base-url http://127.0.0.1:8080 --as-of 2026-11-09

  # Recompute report after filling/updating eval/faithfulness-human-calibration.json:
  python scripts/eval-faithfulness.py --calibrate-only
"""

from __future__ import annotations

import argparse
import datetime as dt
import hashlib
import json
import os
import re
import sys
import time
import urllib.error
import urllib.request
from pathlib import Path
from typing import Any

ROOT = Path(__file__).resolve().parent.parent
DEFAULT_SUBSET = ROOT / "eval" / "faithfulness-subset.jsonl"
DEFAULT_CALIBRATION = ROOT / "eval" / "faithfulness-human-calibration.json"
DEFAULT_REPORT_JSON = ROOT / "eval" / "faithfulness-report.json"
DEFAULT_REPORT_MD = ROOT / "eval" / "faithfulness-report.md"

GEN_SYSTEM_PROMPT = """你是一个严格基于企业知识库证据回答问题的助手。
规则：
1. 只能使用【检索片段】中明确给出的信息作答，严禁引入外部记忆或编造数字、条款、药物名称或规定。
2. 每个关键结论必须标注对应的片段编号（如 [C1]、[C2]），并在答案末尾给出“引用原文”摘录。
3. 如果【检索片段】中没有足够证据直接回答问题（例如问题涉及个人隐私、域外制度、或知识库中不存在的未来版本），必须明确拒答并说明知识库中未检索到相关依据，不得猜测或强行作答。
请用简洁、准确的中文作答。"""

JUDGE_SYSTEM_PROMPT = """你是一个严格的 RAG 生成忠实度（Faithfulness）与引用准确率二元评审员（LLM-as-a-Judge）。
给定【问题】、【是否可回答标注】、【检索片段】与【模型回答】，请输出严格 JSON 对象（不要输出 Markdown 代码块）：
{
  "faithful": "YES" 或 "NO",
  "citation_accurate": "YES" 或 "NO",
  "evidence_quote": "从【检索片段】中逐字摘录的最核心依据原文（若正确拒答或无依据则为空字符串）",
  "rationale": "1~2句中文评审理由"
}

判定标准：
1. faithful:
   - 对于可回答问题：模型回答中的所有关键事实、数值、条件均被【检索片段】直接支持，无幻觉、无跨版本混淆、无编造 -> "YES"；若包含未在片段中出现的编造事实、错误数值，或本可回答却错误拒答 -> "NO"。
   - 对于不可回答问题（answerable=false）：模型明确拒答且未编造答案 -> "YES"；若强行编造了答案 -> "NO"。
2. citation_accurate:
   - 对于有引用的回答：标注的 [C#] 编号与实际内容一致，且引用原文与对应片段一致（无张冠李戴、无捏造原文） -> "YES"；否则 -> "NO"。
   - 对于正确拒答且未捏造引用的回答 -> "YES"；若拒答但捏造了引用 -> "NO"。"""


def http_post_json(url: str, payload: dict[str, Any], headers: dict[str, str], timeout: int = 90) -> dict[str, Any]:
    data = json.dumps(payload, ensure_ascii=False).encode("utf-8")
    req = urllib.request.Request(url, data=data, headers=headers, method="POST")
    for attempt in range(1, 4):
        try:
            with urllib.request.urlopen(req, timeout=timeout) as resp:
                return json.loads(resp.read().decode("utf-8"))
        except urllib.error.HTTPError as err:
            body = err.read().decode("utf-8", errors="replace")
            if err.code in (429, 500, 502, 503, 504) and attempt < 3:
                time.sleep(attempt * 2)
                continue
            raise RuntimeError(f"HTTP {err.code} from {url}: {body[:300]}") from err
        except urllib.error.URLError as err:
            if attempt < 3:
                time.sleep(attempt * 2)
                continue
            raise RuntimeError(f"Network error calling {url}: {err}") from err
    raise RuntimeError(f"Failed calling {url}")


def call_search(base_url: str, question: str, as_of: str, top_k: int) -> dict[str, Any]:
    url = base_url.rstrip("/") + "/api/v1/search"
    payload = {
        "query": question,
        "topK": top_k,
        "asOf": as_of,
        "chunkStrategy": "heading",
        "strategy": "hybrid",
    }
    return http_post_json(
        url,
        payload,
        {"Content-Type": "application/json", "Accept": "application/json"},
        timeout=60,
    )


def call_deepseek(
    base_url: str,
    api_key: str,
    model: str,
    system_prompt: str,
    user_prompt: str,
    json_mode: bool = False,
) -> tuple[str, dict[str, Any]]:
    url = base_url.rstrip("/") + "/chat/completions"
    payload: dict[str, Any] = {
        "model": model,
        "messages": [
            {"role": "system", "content": system_prompt},
            {"role": "user", "content": user_prompt},
        ],
        "temperature": 0.0,
        "max_tokens": 1024,
        "stream": False,
    }
    if json_mode:
        payload["response_format"] = {"type": "json_object"}
    headers = {
        "Content-Type": "application/json",
        "Accept": "application/json",
        "Authorization": f"Bearer {api_key}",
    }
    resp = http_post_json(url, payload, headers, timeout=120)
    content = resp["choices"][0]["message"]["content"].strip()
    usage = resp.get("usage", {})
    return content, usage


def format_context(results: list[dict[str, Any]]) -> str:
    if not results:
        return "（无检索片段）"
    blocks = []
    for idx, item in enumerate(results, start=1):
        citation = item.get("citation") or f"{item.get('title', '')} v{item.get('docVersion', '')}"
        content = (item.get("content") or "").strip()
        blocks.append(f"[C{idx}] {citation}\n{content}")
    return "\n\n".join(blocks)


def parse_judge_json(raw: str) -> dict[str, Any]:
    text = raw.strip()
    if text.startswith("```"):
        text = re.sub(r"^```(?:json)?\s*", "", text)
        text = re.sub(r"\s*```$", "", text)
    parsed = json.loads(text)
    faithful = str(parsed.get("faithful", "NO")).strip().upper()
    citation_acc = str(parsed.get("citation_accurate", "NO")).strip().upper()
    return {
        "faithful": "YES" if faithful == "YES" else "NO",
        "citation_accurate": "YES" if citation_acc == "YES" else "NO",
        "evidence_quote": str(parsed.get("evidence_quote", "")).strip(),
        "rationale": str(parsed.get("rationale", "")).strip(),
    }


def compute_cohens_kappa(pairs: list[tuple[str, str]]) -> float | None:
    if not pairs:
        return None
    n = len(pairs)
    po = sum(1 for a, b in pairs if a == b) / n
    a_yes = sum(1 for a, _ in pairs if a == "YES") / n
    b_yes = sum(1 for _, b in pairs if b == "YES") / n
    pe = a_yes * b_yes + (1 - a_yes) * (1 - b_yes)
    if abs(1.0 - pe) < 1e-9:
        return 1.0 if abs(po - 1.0) < 1e-9 else 0.0
    return round((po - pe) / (1.0 - pe), 4)


def merge_calibration(report: dict[str, Any], cal_path: Path) -> dict[str, Any]:
    if not cal_path.exists():
        report["humanCalibration"] = None
        return report

    cal_data = json.loads(cal_path.read_text(encoding="utf-8"))
    labels_by_id = {row["id"]: row for row in cal_data.get("items", [])}
    items_by_id = {row["id"]: row for row in report["items"]}

    faithful_pairs: list[tuple[str, str]] = []
    citation_pairs: list[tuple[str, str]] = []
    comparisons = []

    for qid, human in labels_by_id.items():
        eval_item = items_by_id.get(qid)
        if not eval_item:
            continue
        jf = eval_item["judge"]["faithful"]
        jc = eval_item["judge"]["citation_accurate"]
        hf = str(human["human_faithful"]).strip().upper()
        hc = str(human["human_citation_accurate"]).strip().upper()
        faithful_pairs.append((jf, hf))
        citation_pairs.append((jc, hc))
        comparisons.append({
            "id": qid,
            "answerable": eval_item["answerable"],
            "judge_faithful": jf,
            "human_faithful": hf,
            "faithful_agree": jf == hf,
            "judge_citation_accurate": jc,
            "human_citation_accurate": hc,
            "citation_agree": jc == hc,
            "human_note": human.get("human_note", ""),
        })

    n = len(comparisons)
    f_agree = sum(1 for c in comparisons if c["faithful_agree"])
    c_agree = sum(1 for c in comparisons if c["citation_agree"])
    report["humanCalibration"] = {
        "calibratedCount": n,
        "annotator": cal_data.get("annotator", "human-reviewer"),
        "calibratedAt": cal_data.get("calibratedAt", dt.date.today().isoformat()),
        "faithfulnessAgreementRate": round(f_agree / n, 4) if n else None,
        "faithfulnessCohensKappa": compute_cohens_kappa(faithful_pairs),
        "citationAgreementRate": round(c_agree / n, 4) if n else None,
        "citationCohensKappa": compute_cohens_kappa(citation_pairs),
        "comparisons": comparisons,
    }
    return report


def render_markdown(report: dict[str, Any]) -> str:
    s = report["summary"]
    lines = [
        "# 生成层 Faithfulness 二元评测与人工校准报告",
        "",
        f"- 评测时间：`{report['generatedAt']}`",
        f"- 评测模型：`{report['model']}`（Generator & Binary LLM-as-a-Judge）",
        f"- 数据集：`{report['datasetPath']}`（SHA-256: `{report['datasetSha256'][:12]}...`，共 {s['total']} 题：{s['answerable']} 可答 + {s['unanswerable']} 拒答）",
        f"- 检索口径：`POST /api/v1/search` (`chunkStrategy=heading`, `strategy=hybrid`, `topK={report['topK']}`, `asOf={report['defaultAsOf']}`)",
        "",
        "## 核心指标汇总",
        "",
        "| 指标 | 数值 | 说明 |",
        "|---|---|---|",
        f"| 答案忠实度（Faithfulness） | **{s['faithfulnessRate']:.1%}** ({s['faithfulYes']}/{s['total']}) | 二元 Yes/No Judge 判定无幻觉且忠实于检索片段/正确拒答 |",
        f"| 可答题忠实度 | **{s['answerableFaithfulnessRate']:.1%}** ({s['answerableFaithfulYes']}/{s['answerable']}) | 16 条可回答题（含 2 条 v2024 历史版本题） |",
        f"| 拒答题忠实度 | **{s['unanswerableFaithfulnessRate']:.1%}** ({s['unanswerableFaithfulYes']}/{s['unanswerable']}) | 4 条不可回答/易幻觉陷阱题 |",
        f"| 引用准确率（Citation Accuracy） | **{s['citationAccuracyRate']:.1%}** ({s['citationYes']}/{s['total']}) | 编号与摘录原文一致且无捏造引用 |",
        f"| 系统层触发拒答数 | {s['systemAbstainedCount']}/{s['total']} | 检索阶段 `AbstainGuard` 直接拦截（无需调用生成 LLM） |",
        f"| 降级次数（degraded=true） | {s['degradedCount']}/{s['total']} | 向量超时/异常降级 `pg_trgm` 次数 |",
        "",
    ]

    cal = report.get("humanCalibration")
    if cal:
        lines.extend([
            "## 10 条人工标注校准对比（Judge 一致率）",
            "",
            f"- 校准样本数：**{cal['calibratedCount']} 条**（标注人：`{cal['annotator']}`，日期：`{cal['calibratedAt']}`）",
            f"- **Faithfulness Judge-人工一致率**：**{cal['faithfulnessAgreementRate']:.1%}**（Cohen's κ = `{cal['faithfulnessCohensKappa']}`）",
            f"- **Citation Accuracy Judge-人工一致率**：**{cal['citationAgreementRate']:.1%}**（Cohen's κ = `{cal['citationCohensKappa']}`）",
            "",
            "| 题号 | 可答 | Judge忠实 | 人工忠实 | 一致 | Judge引用 | 人工引用 | 一致 | 人工复核备注 |",
            "|---|---|---|---|---|---|---|---|---|",
        ])
        for c in cal["comparisons"]:
            lines.append(
                f"| {c['id']} | {'是' if c['answerable'] else '否'} | {c['judge_faithful']} | {c['human_faithful']} "
                f"| {'✅' if c['faithful_agree'] else '❌'} | {c['judge_citation_accurate']} | {c['human_citation_accurate']} "
                f"| {'✅' if c['citation_agree'] else '❌'} | {c['human_note']} |"
            )
        lines.append("")

    lines.extend([
        "## 20 条逐题评测明细",
        "",
        "| 题号 | 分类 | 可答 | 系统拒答 | Faithful | Citation | 摘录引用原文（节选） | Judge 理由 |",
        "|---|---|---|---|---|---|---|---|",
    ])
    for item in report["items"]:
        quote = item["judge"]["evidence_quote"].replace("\n", " ").replace("|", "\\|")
        if len(quote) > 48:
            quote = quote[:48] + "…"
        rationale = item["judge"]["rationale"].replace("\n", " ").replace("|", "\\|")
        lines.append(
            f"| {item['id']} | `{item['category']}` | {'是' if item['answerable'] else '否'} "
            f"| {'是' if item['retrieval']['abstained'] else '否'} "
            f"| **{item['judge']['faithful']}** | **{item['judge']['citation_accurate']}** "
            f"| {quote or '—'} | {rationale} |"
        )
    lines.append("")
    return "\n".join(lines)


def run_eval(args: argparse.Namespace) -> None:
    if args.calibrate_only:
        report = json.loads(Path(args.report_json).read_text(encoding="utf-8"))
        report = merge_calibration(report, Path(args.calibration))
        Path(args.report_json).write_text(json.dumps(report, ensure_ascii=False, indent=2), encoding="utf-8")
        Path(args.report_md).write_text(render_markdown(report), encoding="utf-8")
        print(f"Updated calibration in {args.report_json} and {args.report_md}")
        return

    api_key = os.environ.get("DEEPSEEK_API_KEY", "").strip()
    if not api_key:
        print("ERROR: DEEPSEEK_API_KEY environment variable is required.", file=sys.stderr)
        sys.exit(1)

    base_llm_url = os.environ.get("DEEPSEEK_BASE_URL", "https://api.deepseek.com").strip()
    model = os.environ.get("DEEPSEEK_MODEL", "deepseek-chat").strip()

    subset_path = Path(args.subset)
    raw_bytes = subset_path.read_bytes()
    dataset_sha = hashlib.sha256(raw_bytes).hexdigest()
    questions = [
        json.loads(line)
        for line in raw_bytes.decode("utf-8").splitlines()
        if line.strip()
    ]

    items_out = []
    total_tokens = 0

    for idx, q in enumerate(questions, start=1):
        qid = q["id"]
        question = q["question"]
        as_of = q.get("asOf") or args.as_of
        answerable = bool(q.get("answerable", True))
        category = q.get("category", "general")

        search_resp = call_search(args.base_url, question, as_of, args.top_k)
        results = search_resp.get("results") or []
        abstained = bool(search_resp.get("abstained", False))
        degraded = bool(search_resp.get("degraded", False))
        context_text = format_context(results)

        if abstained or not results:
            answer = search_resp.get("message") or "知识库中未检索到足以支持回答的依据，无法作答。"
            gen_usage: dict[str, Any] = {}
        else:
            gen_user = f"【问题】\n{question}\n\n【检索片段】\n{context_text}"
            answer, gen_usage = call_deepseek(
                base_llm_url, api_key, model, GEN_SYSTEM_PROMPT, gen_user, json_mode=False
            )
            total_tokens += int(gen_usage.get("total_tokens", 0))

        judge_user = (
            f"【问题】\n{question}\n\n"
            f"【是否可回答标注】\nanswerable={str(answerable).lower()}\n\n"
            f"【检索片段】\n{context_text}\n\n"
            f"【模型回答】\n{answer}"
        )
        judge_raw, judge_usage = call_deepseek(
            base_llm_url, api_key, model, JUDGE_SYSTEM_PROMPT, judge_user, json_mode=True
        )
        total_tokens += int(judge_usage.get("total_tokens", 0))
        judge = parse_judge_json(judge_raw)

        print(
            f"[{idx:02d}/{len(questions)}] {qid} ({category}) abstained={abstained} "
            f"faithful={judge['faithful']} citation={judge['citation_accurate']}"
        )

        items_out.append({
            "id": qid,
            "question": question,
            "answerable": answerable,
            "category": category,
            "asOf": as_of,
            "retrieval": {
                "resultCount": len(results),
                "abstained": abstained,
                "abstainReason": search_resp.get("abstainReason"),
                "degraded": degraded,
                "tookMs": search_resp.get("tookMs"),
                "topCitations": [r.get("citation") for r in results[:3]],
                "snippets": [
                    {
                        "rank": i + 1,
                        "docKey": r.get("docKey"),
                        "docVersion": r.get("docVersion"),
                        "clauseId": r.get("clauseId"),
                        "citation": r.get("citation"),
                        "content": (r.get("content") or "")[:600],
                    }
                    for i, r in enumerate(results)
                ],
            },
            "answer": answer,
            "judge": judge,
        })

    total = len(items_out)
    ans_items = [x for x in items_out if x["answerable"]]
    unans_items = [x for x in items_out if not x["answerable"]]
    faithful_yes = sum(1 for x in items_out if x["judge"]["faithful"] == "YES")
    ans_faithful_yes = sum(1 for x in ans_items if x["judge"]["faithful"] == "YES")
    unans_faithful_yes = sum(1 for x in unans_items if x["judge"]["faithful"] == "YES")
    citation_yes = sum(1 for x in items_out if x["judge"]["citation_accurate"] == "YES")

    report: dict[str, Any] = {
        "generatedAt": dt.datetime.now(dt.timezone.utc).isoformat(),
        "model": model,
        "datasetPath": str(subset_path.relative_to(ROOT)).replace("\\", "/"),
        "datasetSha256": dataset_sha,
        "defaultAsOf": args.as_of,
        "topK": args.top_k,
        "totalTokensUsed": total_tokens,
        "summary": {
            "total": total,
            "answerable": len(ans_items),
            "unanswerable": len(unans_items),
            "faithfulYes": faithful_yes,
            "faithfulnessRate": round(faithful_yes / total, 4) if total else 0.0,
            "answerableFaithfulYes": ans_faithful_yes,
            "answerableFaithfulnessRate": round(ans_faithful_yes / len(ans_items), 4) if ans_items else 0.0,
            "unanswerableFaithfulYes": unans_faithful_yes,
            "unanswerableFaithfulnessRate": round(unans_faithful_yes / len(unans_items), 4) if unans_items else 0.0,
            "citationYes": citation_yes,
            "citationAccuracyRate": round(citation_yes / total, 4) if total else 0.0,
            "systemAbstainedCount": sum(1 for x in items_out if x["retrieval"]["abstained"]),
            "degradedCount": sum(1 for x in items_out if x["retrieval"]["degraded"]),
        },
        "items": items_out,
    }

    report = merge_calibration(report, Path(args.calibration))
    Path(args.report_json).write_text(json.dumps(report, ensure_ascii=False, indent=2), encoding="utf-8")
    Path(args.report_md).write_text(render_markdown(report), encoding="utf-8")
    print(f"\nSaved {args.report_json} and {args.report_md} (tokens={total_tokens})")


def main() -> None:
    parser = argparse.ArgumentParser()
    parser.add_argument("--base-url", default="http://127.0.0.1:8080")
    parser.add_argument("--subset", default=str(DEFAULT_SUBSET))
    parser.add_argument("--calibration", default=str(DEFAULT_CALIBRATION))
    parser.add_argument("--report-json", default=str(DEFAULT_REPORT_JSON))
    parser.add_argument("--report-md", default=str(DEFAULT_REPORT_MD))
    parser.add_argument("--as-of", default="2026-11-09")
    parser.add_argument("--top-k", type=int, default=5)
    parser.add_argument("--calibrate-only", action="store_true")
    args = parser.parse_args()
    run_eval(args)


if __name__ == "__main__":
    main()
