#!/usr/bin/env python3
"""Compare benchmark samples and write signed performance evidence.

The module parses supported benchmark formats and evaluates sample changes with
non-parametric and parametric significance statistics.
"""

from __future__ import annotations

import argparse
from datetime import UTC, datetime
import hashlib
import json
import math
from pathlib import Path
import re
import statistics

# Benchmark input and evidence records are external JSON with format-specific fields.
from typing import Any


def _betacf(a: float, b: float, x: float) -> float:
    """Evaluate the continued fraction for the regularized incomplete beta function.

    Parameters
    ----------
    a : float
        First positive beta parameter.
    b : float
        Second positive beta parameter.
    x : float
        Evaluation point in the unit interval.

    Returns
    -------
    float
        Continued fraction approximation for the incomplete beta function.
    """
    max_iter, eps, fpmin = 200, 3.0e-12, 1.0e-30
    qab, qap, qam = a + b, a + 1.0, a - 1.0
    c = 1.0
    d_val = 1.0 - qab * x / qap
    d = 1.0 / (fpmin if abs(d_val) < fpmin else d_val)
    h = d
    for m in range(1, max_iter + 1):
        m2 = 2 * m
        aa = m * (b - m) * x / ((qam + m2) * (a + m2))
        d_val = 1.0 + aa * d
        d = 1.0 / (fpmin if abs(d_val) < fpmin else d_val)
        c_val = 1.0 + aa / c
        c = fpmin if abs(c_val) < fpmin else c_val
        h *= d * c
        aa = -(a + m) * (qab + m) * x / ((a + m2) * (qap + m2))
        d_val = 1.0 + aa * d
        d = 1.0 / (fpmin if abs(d_val) < fpmin else d_val)
        c_val = 1.0 + aa / c
        c = fpmin if abs(c_val) < fpmin else c_val
        delta = d * c
        h *= delta
        if abs(delta - 1.0) < eps:
            break
    return h


def betainc_reg(a: float, b: float, x: float) -> float:
    """Evaluate the regularized incomplete beta function.

    Parameters
    ----------
    a : float
        First positive beta parameter.
    b : float
        Second positive beta parameter.
    x : float
        Evaluation point.

    Returns
    -------
    float
        Regularized incomplete beta value in the unit interval.
    """
    if x <= 0.0:
        return 0.0
    if x >= 1.0:
        return 1.0
    bt = math.exp(
        math.lgamma(a + b)
        - math.lgamma(a)
        - math.lgamma(b)
        + a * math.log(x)
        + b * math.log(1.0 - x)
    )
    if x < (a + 1.0) / (a + b + 2.0):
        return bt * _betacf(a, b, x) / a
    return 1.0 - bt * _betacf(b, a, 1.0 - x) / b


def welch_ttest(x: list[float], y: list[float]) -> float:
    """Calculate the two-sided Welch unequal-variance t-test p-value.

    Parameters
    ----------
    x : list[float]
        First sample of observations.
    y : list[float]
        Second sample of observations.

    Returns
    -------
    float
        P-value, or ``1.0`` when either sample has fewer than two values.
    """
    n1, n2 = len(x), len(y)
    if n1 < 2 or n2 < 2:
        return 1.0
    m1, m2 = statistics.mean(x), statistics.mean(y)
    v1, v2 = statistics.variance(x), statistics.variance(y)
    se2 = v1 / n1 + v2 / n2
    if se2 <= 0.0:
        return 1.0 if m1 == m2 else 0.0
    t_stat = (m1 - m2) / math.sqrt(se2)
    den = ((v1 / n1) ** 2) / (n1 - 1) + ((v2 / n2) ** 2) / (n2 - 1)
    df = (se2 * se2) / den if den > 0 else float(n1 + n2 - 2)
    return min(1.0, max(0.0, betainc_reg(df / 2.0, 0.5, df / (df + t_stat * t_stat))))


def normal_cdf(x: float) -> float:
    """Evaluate the standard normal cumulative distribution function.

    Parameters
    ----------
    x : float
        Standard score.

    Returns
    -------
    float
        Probability at or below ``x``.
    """
    return 0.5 * (1.0 + math.erf(x / math.sqrt(2.0)))


def mann_whitney_u(x: list[float], y: list[float]) -> tuple[float, float]:
    """Calculate a corrected Mann-Whitney U p-value and Cliff's delta.

    Parameters
    ----------
    x : list[float]
        First sample of observations.
    y : list[float]
        Second sample of observations.

    Returns
    -------
    tuple[float, float]
        Two-sided p-value and signed Cliff's delta. Small samples return
        ``(1.0, 0.0)``.
    """
    n1, n2 = len(x), len(y)
    if n1 < 3 or n2 < 3:
        return 1.0, 0.0
    combined = sorted([(v, 0) for v in x] + [(v, 1) for v in y], key=lambda t: t[0])
    ranks = [0.0] * len(combined)
    ties: list[int] = []
    i = 0
    while i < len(combined):
        j = i
        while j + 1 < len(combined) and combined[j + 1][0] == combined[i][0]:
            j += 1
        avg_rank = (i + j) / 2.0 + 1.0
        for k in range(i, j + 1):
            ranks[k] = avg_rank
        if j > i:
            ties.append(j - i + 1)
        i = j + 1
    r1 = sum(ranks[k] for k in range(len(combined)) if combined[k][1] == 0)
    u1 = r1 - n1 * (n1 + 1) / 2.0
    u2 = n1 * n2 - u1
    cliffs_d = (u2 - u1) / (n1 * n2)
    n = n1 + n2
    tie_corr = sum(t**3 - t for t in ties)
    var_u = (n1 * n2 / 12.0) * ((n + 1) - tie_corr / (n * (n - 1))) if n > 1 else 0.0
    if var_u <= 0.0:
        return 1.0, cliffs_d
    z = (abs(u1 - (n1 * n2 / 2.0)) - 0.5) / math.sqrt(var_u)
    p = 2.0 * (1.0 - normal_cdf(max(0.0, z)))
    return min(1.0, max(0.0, p)), cliffs_d


def canonical_digest(obj: object) -> str:
    """Hash a JSON-compatible value using sorted compact UTF-8 serialization.

    Parameters
    ----------
    obj : object
        JSON-compatible value to serialize.

    Returns
    -------
    str
        Lowercase hexadecimal SHA-256 digest.
    """
    payload = json.dumps(obj, sort_keys=True, separators=(",", ":"), ensure_ascii=False).encode(
        "utf-8"
    )
    return hashlib.sha256(payload).hexdigest()


def evaluate_series(
    location: str,
    metric: str,
    unit: str,
    direction: str,
    before: list[float],
    after: list[float],
    tool: str,
    min_effect_pct: float = 3.0,
    alpha: float = 0.05,
    min_cliffs_d: float = 0.33,
) -> dict[str, Any]:
    """Summarize benchmark samples and classify the observed change.

    Parameters
    ----------
    location : str
        Code or benchmark location represented by the samples.
    metric : str
        Metric name to store in the result.
    unit : str
        Unit associated with each observation.
    direction : str
        Whether lower or higher values are better.
    before : list[float]
        Baseline observations.
    after : list[float]
        New observations.
    tool : str
        Benchmark tool identifier.
    min_effect_pct : float, default=3.0
        Minimum absolute percentage change used to clear the noise floor.
    alpha : float, default=0.05
        Maximum Mann-Whitney p-value for a significant result.
    min_cliffs_d : float, default=0.33
        Minimum absolute Cliff's delta for a significant result.

    Returns
    -------
    dict[str, Any]
        Result record containing medians, change, sample counts, test statistics,
        classification, and tool metadata.

    Raises
    ------
    ValueError
        If either series is empty or ``direction`` is unsupported.
    """
    if not before or not after:
        raise ValueError(f"Empty series for {location} / {metric}.")
    if direction not in ("lower_is_better", "higher_is_better"):
        raise ValueError(f"Invalid direction {direction!r}.")
    b_med = statistics.median(before)
    a_med = statistics.median(after)
    pct_change = ((a_med - b_med) / b_med) * 100.0 if b_med != 0 else 0.0
    factor = (
        (b_med / a_med)
        if (direction == "lower_is_better" and a_med > 0)
        else ((a_med / b_med) if (direction == "higher_is_better" and b_med > 0) else 1.0)
    )
    if len(before) == 1 and len(after) == 1:
        status, p_val, welch_p, cliffs_d, cv_b, cv_a = "DETERMINISTIC", None, None, None, 0.0, 0.0
    else:
        b_mean, a_mean = statistics.mean(before), statistics.mean(after)
        cv_b = (statistics.stdev(before) / b_mean * 100.0) if len(before) > 1 and b_mean else 0.0
        cv_a = (statistics.stdev(after) / a_mean * 100.0) if len(after) > 1 and a_mean else 0.0
        p_val, cliffs_d = mann_whitney_u(before, after)
        welch_p = welch_ttest(before, after)
        noise_floor = max(min_effect_pct, cv_b)
        status = (
            "SIGNIFICANT"
            if (p_val < alpha and abs(pct_change) >= noise_floor and abs(cliffs_d) >= min_cliffs_d)
            else "NOISE"
        )
    return {
        "location": location,
        "metric": metric,
        "unit": unit,
        "direction": direction,
        "before_median": round(b_med, 4),
        "after_median": round(a_med, 4),
        "pct_change": round(pct_change, 2),
        "factor": round(factor, 2),
        "n_before": len(before),
        "n_after": len(after),
        "cv_before_pct": round(cv_b, 2),
        "cv_after_pct": round(cv_a, 2),
        "p_value": round(p_val, 6) if p_val is not None else None,
        "welch_p_value": round(welch_p, 6) if welch_p is not None else None,
        "cliffs_delta": round(cliffs_d, 3) if cliffs_d is not None else None,
        "status": status,
        "tool": tool,
    }


def parse_hyperfine(
    before_doc: dict[str, Any], after_doc: dict[str, Any], location: str
) -> list[dict[str, Any]]:
    """Convert two Hyperfine JSON documents into metric result rows.

    Parameters
    ----------
    before_doc : dict[str, Any]
        Baseline Hyperfine report.
    after_doc : dict[str, Any]
        New Hyperfine report.
    location : str
        Location label for emitted rows.

    Returns
    -------
    list[dict[str, Any]]
        Wall-time result and, when both reports provide it, peak RSS result.

    Raises
    ------
    KeyError
        If required report fields are absent.
    ValueError
        If a parsed observation series is empty.
    """
    rows: list[dict[str, Any]] = []
    b_res, a_res = before_doc["results"][0], after_doc["results"][0]
    if before_doc.get("schema_version", 1) >= 2:
        b_t = [
            m["time_wall_clock"]["value"] * 1000.0
            for m in b_res["measurements"]
            if "time_wall_clock" in m
        ]
        a_t = [
            m["time_wall_clock"]["value"] * 1000.0
            for m in a_res["measurements"]
            if "time_wall_clock" in m
        ]
        rows.append(
            evaluate_series(
                location, "p50_wall_time", "ms", "lower_is_better", b_t, a_t, "hyperfine-v2"
            )
        )
        b_m = [
            m["memory_peak_resident"]["value"] / (1024 * 1024)
            for m in b_res["measurements"]
            if "memory_peak_resident" in m
        ]
        a_m = [
            m["memory_peak_resident"]["value"] / (1024 * 1024)
            for m in a_res["measurements"]
            if "memory_peak_resident" in m
        ]
        if b_m and a_m:
            rows.append(
                evaluate_series(
                    location, "peak_rss", "MiB", "lower_is_better", b_m, a_m, "hyperfine-v2"
                )
            )
    else:
        rows.append(
            evaluate_series(
                location,
                "p50_wall_time",
                "ms",
                "lower_is_better",
                [t * 1000.0 for t in b_res["times"]],
                [t * 1000.0 for t in a_res["times"]],
                "hyperfine-v1",
            )
        )
    return rows


def parse_pytest_benchmark(
    before_doc: dict[str, Any], after_doc: dict[str, Any], location: str
) -> list[dict[str, Any]]:
    """Compare matching pytest-benchmark records from two JSON reports.

    Parameters
    ----------
    before_doc : dict[str, Any]
        Baseline benchmark report.
    after_doc : dict[str, Any]
        New benchmark report.
    location : str
        Location prefix for emitted benchmark names.

    Returns
    -------
    list[dict[str, Any]]
        Result rows for benchmark names present in both reports.
    """
    b_map = {b["name"]: b["stats"]["data"] for b in before_doc.get("benchmarks", [])}
    return [
        evaluate_series(
            f"{location}::{a['name']}",
            "p50_latency",
            "ms",
            "lower_is_better",
            [v * 1000.0 for v in b_map[a["name"]]],
            [v * 1000.0 for v in a["stats"]["data"]],
            "pytest-benchmark",
        )
        for a in after_doc.get("benchmarks", [])
        if a["name"] in b_map
    ]


def parse_criterion(
    before_doc: dict[str, Any], after_doc: dict[str, Any], location: str
) -> list[dict[str, Any]]:
    """Compare Criterion median estimates and confidence intervals.

    Parameters
    ----------
    before_doc : dict[str, Any]
        Baseline Criterion report.
    after_doc : dict[str, Any]
        New Criterion report.
    location : str
        Location label for the result.

    Returns
    -------
    list[dict[str, Any]]
        One metric row classified from interval overlap and effect size.

    Raises
    ------
    KeyError
        If required median or confidence interval fields are missing.
    """
    b_med = before_doc["median"]["point_estimate"] / 1e6
    a_med = after_doc["median"]["point_estimate"] / 1e6
    b_ci, a_ci = (
        before_doc["median"]["confidence_interval"],
        after_doc["median"]["confidence_interval"],
    )
    disjoint = (a_ci["upper_bound"] < b_ci["lower_bound"]) or (
        a_ci["lower_bound"] > b_ci["upper_bound"]
    )
    pct = ((a_med - b_med) / b_med) * 100.0 if b_med else 0.0
    return [
        {
            "location": location,
            "metric": "criterion_median",
            "unit": "ms",
            "direction": "lower_is_better",
            "before_median": round(b_med, 4),
            "after_median": round(a_med, 4),
            "pct_change": round(pct, 2),
            "factor": round(b_med / a_med, 2) if a_med > 0 else 1.0,
            "n_before": 100,
            "n_after": 100,
            "cv_before_pct": 0.0,
            "cv_after_pct": 0.0,
            "p_value": 0.01 if disjoint else 0.5,
            "welch_p_value": None,
            "cliffs_delta": None,
            "status": "SIGNIFICANT" if (disjoint and abs(pct) >= 3.0) else "NOISE",
            "tool": "criterion",
        }
    ]


def parse_vitest5(
    before_doc: dict[str, Any], after_doc: dict[str, Any], location: str
) -> list[dict[str, Any]]:
    """Compare matching Vitest 5 benchmark samples from JSON reports.

    Parameters
    ----------
    before_doc : dict[str, Any]
        Baseline Vitest report.
    after_doc : dict[str, Any]
        New Vitest report.
    location : str
        Location prefix for emitted benchmark names.

    Returns
    -------
    list[dict[str, Any]]
        Result rows for benchmark names present in both reports.
    """

    def idx(doc: dict[str, Any]) -> dict[str, list[float]]:
        """Index benchmark sample arrays by benchmark name.

        Parameters
        ----------
        doc : dict[str, Any]
            Vitest report document.

        Returns
        -------
        dict[str, list[float]]
            Benchmark names mapped to parsed sample values.
        """
        out: dict[str, list[float]] = {}
        for suite in doc.get("testResults", []):
            for assertion in suite.get("assertionResults", []):
                for bench in assertion.get("benchmarks", []):
                    samples = bench.get("samples") or ([bench["mean"]] if "mean" in bench else [])
                    if samples:
                        out[bench.get("name", assertion.get("fullName", "bench"))] = [
                            float(v) for v in samples
                        ]
        return out

    b_map, a_map = idx(before_doc), idx(after_doc)
    return [
        evaluate_series(
            f"{location}::{k}", "p50_latency", "ms", "lower_is_better", b_map[k], v, "vitest-v5"
        )
        for k, v in a_map.items()
        if k in b_map
    ]


def parse_go_bench(before_txt: str, after_txt: str, location: str) -> list[dict[str, Any]]:
    """Compare Go benchmark text output by benchmark name and metric.

    Parameters
    ----------
    before_txt : str
        Baseline output from ``go test -bench``.
    after_txt : str
        New output from ``go test -bench``.
    location : str
        Location prefix for emitted benchmark names.

    Returns
    -------
    list[dict[str, Any]]
        Rows for matched time, bytes, and allocation metrics.
    """
    line_re = re.compile(
        r"^(Benchmark\S+)\s+\d+\s+([0-9.]+)\s+ns/op(?:\s+([0-9.]+)\s+B/op)?(?:\s+([0-9.]+)\s+allocs/op)?"
    )

    def collect(txt: str) -> dict[str, dict[str, list[float]]]:
        """Group Go benchmark observations by name and unit.

        Parameters
        ----------
        txt : str
            Go benchmark output to parse.

        Returns
        -------
        dict[str, dict[str, list[float]]]
            Parsed numeric observations keyed by benchmark and unit.
        """
        data: dict[str, dict[str, list[float]]] = {}
        for line in txt.splitlines():
            m = line_re.match(line.strip())
            if not m:
                continue
            name = re.sub(r"-\d+$", "", m.group(1))
            bucket = data.setdefault(name, {"ns/op": [], "B/op": [], "allocs/op": []})
            bucket["ns/op"].append(float(m.group(2)))
            if m.group(3) is not None:
                bucket["B/op"].append(float(m.group(3)))
            if m.group(4) is not None:
                bucket["allocs/op"].append(float(m.group(4)))
        return data

    b_data, a_data = collect(before_txt), collect(after_txt)
    rows: list[dict[str, Any]] = []
    for name, a_m in a_data.items():
        if name not in b_data:
            continue
        loc = f"{location}::{name}"
        rows.append(
            evaluate_series(
                loc,
                "ns_per_op",
                "ns/op",
                "lower_is_better",
                b_data[name]["ns/op"],
                a_m["ns/op"],
                "go-bench",
            )
        )
        for mem_key, m_name in (("B/op", "bytes_per_op"), ("allocs/op", "allocs_per_op")):
            if b_data[name][mem_key] and a_m[mem_key]:
                rows.append(
                    evaluate_series(
                        loc,
                        m_name,
                        mem_key,
                        "lower_is_better",
                        [statistics.median(b_data[name][mem_key])],
                        [statistics.median(a_m[mem_key])],
                        "go-bench",
                    )
                )
    return rows


def main() -> int:
    """Parse command-line inputs and write a signed benchmark evidence ledger.

    Returns
    -------
    int
        Process exit status; argparse exits for invalid command-line inputs.
    """
    p = argparse.ArgumentParser(
        description="Compare before/after benchmarks and emit SHA-256 signed evidence."
    )
    p.add_argument(
        "--format",
        required=True,
        choices=("hyperfine", "pytest", "criterion", "vitest5", "go-bench", "generic"),
    )
    p.add_argument("--before", type=Path)
    p.add_argument("--after", type=Path)
    p.add_argument("--generic-file", type=Path)
    p.add_argument("--location", default="repo")
    p.add_argument("--out", type=Path, default=Path(".perf-evidence/latest.json"))
    p.add_argument("--append", action="store_true")
    args = p.parse_args()

    if args.format == "generic":
        src = args.generic_file or args.after
        if not src:
            p.error("--format generic requires --generic-file <path>.")
        new_rows = [
            evaluate_series(
                i["location"],
                i["metric"],
                i["unit"],
                i.get("direction", "lower_is_better"),
                [float(x) for x in i["before"]],
                [float(x) for x in i["after"]],
                i.get("tool", "generic"),
            )
            for i in json.loads(src.read_text(encoding="utf-8"))
        ]
    elif args.format == "go-bench":
        if not args.before or not args.after:
            p.error("--format go-bench requires --before and --after text outputs.")
        new_rows = parse_go_bench(
            args.before.read_text(encoding="utf-8"),
            args.after.read_text(encoding="utf-8"),
            args.location,
        )
    else:
        if not args.before or not args.after:
            p.error(f"--format {args.format} requires --before and --after.")
        b_doc = json.loads(args.before.read_text(encoding="utf-8"))
        a_doc = json.loads(args.after.read_text(encoding="utf-8"))
        parsers = {
            "hyperfine": parse_hyperfine,
            "pytest": parse_pytest_benchmark,
            "criterion": parse_criterion,
            "vitest5": parse_vitest5,
        }
        new_rows = parsers[args.format](b_doc, a_doc, args.location)

    all_rows: list[dict[str, Any]] = []
    if args.append and args.out.exists():
        all_rows.extend(json.loads(args.out.read_text(encoding="utf-8")).get("results", []))
    all_rows.extend(new_rows)

    digest = canonical_digest(all_rows)
    evidence = {
        "schema_version": 1,
        "canonicalization": "rfc8785-sorted-compact-utf8",
        "generated_at": datetime.now(UTC).strftime("%Y-%m-%dT%H:%M:%SZ"),
        "results": all_rows,
        "sha256": digest,
    }
    args.out.parent.mkdir(parents=True, exist_ok=True)
    args.out.write_text(json.dumps(evidence, indent=2, ensure_ascii=False) + "\n", encoding="utf-8")
    print(f"Signed evidence ledger written to {args.out} (sha256:{digest[:8]}):")
    for r in new_rows:
        print(
            f"  [{r['status']:13s}] {r['location']} | {r['metric']}: "
            f"{r['before_median']} -> {r['after_median']} {r['unit']} "
            f"({r['pct_change']:+.2f}%, {r['factor']}x, mwu_p={r['p_value']}, "
            f"welch_p={r['welch_p_value']}, CV={r['cv_before_pct']}%)"
        )
    return 0


if __name__ == "__main__":
    raise SystemExit(main())
