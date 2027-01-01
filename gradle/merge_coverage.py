"""Union executable source lines and branches across flavors, retaining separate JaCoCo detail reports."""

from pathlib import Path
import xml.etree.ElementTree as ET

LineHits = dict[tuple[str | None, str | None, int], bool]
BranchHits = dict[tuple[str | None, str | None, int], tuple[int, int]]


def read_lines(path: str | Path) -> LineHits:
    """Index executed instructions by package, source file, and line number.

    Parameters
    ----------
    path : str | Path
        Local JaCoCo XML report.

    Returns
    -------
    LineHits
        Execution flags indexed by source line.
    """
    lines, _ = read_coverage(path)
    return lines


def read_coverage(path: str | Path) -> tuple[LineHits, BranchHits]:
    """Index executed lines and branches by package, source file, and line number.

    Parameters
    ----------
    path : str | Path
        JaCoCo XML report for one module or build flavor.

    Returns
    -------
    tuple[LineHits, BranchHits]
        Line hit flags and `(covered_branches, total_branches)` counts per source line.

    Raises
    ------
    ValueError
        The report has no source lines or a numeric attribute is invalid.
    KeyError
        A line lacks its number or covered instruction count.
    ET.ParseError
        The report is malformed XML.
    """
    lines: LineHits = {}
    branches: BranchHits = {}
    for package in ET.parse(path).iter("package"):  # noqa: S314 - local JaCoCo build output
        for source in package.findall("sourcefile"):
            for line in source.findall("line"):
                key = package.get("name"), source.get("name"), int(line.attrib["nr"])
                lines[key] = (int(line.attrib["ci"]) > 0) or lines.get(key, False)
                cb = int(line.attrib.get("cb", "0"))
                mb = int(line.attrib.get("mb", "0"))
                if cb + mb > 0:
                    pcb, ptot = branches.get(key, (0, cb + mb))
                    branches[key] = (max(pcb, cb), max(ptot, cb + mb))
    if not lines:
        raise ValueError(f"No source coverage in {path}")
    return lines, branches


def _branch_totals(branches: BranchHits) -> tuple[int, int]:
    return sum(cb for cb, _ in branches.values()), sum(tot for _, tot in branches.values())


def main() -> None:
    """Write merged JaCoCo counters after taking the union of app flavor hits.

    Raises
    ------
    ValueError
        A module report contains no source coverage or invalid counters.
    OSError
        An input report cannot be read or the merged XML cannot be written.
    """
    core_lines, core_branches = read_coverage("core/build/reports/jacoco/test/jacocoTestReport.xml")
    app_lines: LineHits = {}
    app_branches: BranchHits = {}
    for flavor in ("play", "sideload"):
        cap = flavor.capitalize()
        lines, branches = read_coverage(
            f"app/build/reports/jacoco/jacoco{cap}DebugReport/jacoco{cap}DebugReport.xml"
        )
        bc, bt = _branch_totals(branches)
        print(f"{flavor}: {sum(lines.values())}/{len(lines)} lines, {bc}/{bt} branches")
        for key, hit in lines.items():
            app_lines[key] = hit or app_lines.get(key, False)
        for key, (cb, tot) in branches.items():
            pcb, ptot = app_branches.get(key, (0, tot))
            app_branches[key] = (max(pcb, cb), max(ptot, tot))

    report = ET.Element("report", name="GeoSweep source lines")
    total_l = covered_l = 0
    total_b = covered_b = 0
    for module, lines, branches in (
        ("core", core_lines, core_branches),
        ("app", app_lines, app_branches),
    ):
        group = ET.SubElement(report, "group", name=module)
        lc, lt = sum(lines.values()), len(lines)
        bc, bt = _branch_totals(branches)
        ET.SubElement(group, "counter", type="LINE", covered=str(lc), missed=str(lt - lc))
        ET.SubElement(group, "counter", type="BRANCH", covered=str(bc), missed=str(bt - bc))
        total_l += lt
        covered_l += lc
        total_b += bt
        covered_b += bc
    ET.SubElement(
        report, "counter", type="LINE", covered=str(covered_l), missed=str(total_l - covered_l)
    )
    ET.SubElement(
        report, "counter", type="BRANCH", covered=str(covered_b), missed=str(total_b - covered_b)
    )
    out = Path("build/reports/jacoco/jacocoMergedReport/jacocoMergedReport.xml")
    out.parent.mkdir(parents=True, exist_ok=True)
    ET.ElementTree(report).write(out, encoding="utf-8", xml_declaration=True)
    print(f"Combined line coverage: {100 * covered_l / total_l:.2f}% ({covered_l}/{total_l})")
    print(f"Combined branch coverage: {100 * covered_b / total_b:.2f}% ({covered_b}/{total_b})")


if __name__ == "__main__":
    main()
