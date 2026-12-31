"""Union executable source lines across flavors, retaining separate JaCoCo detail reports."""

from pathlib import Path
import xml.etree.ElementTree as ET


def read_lines(path):
    lines = {}
    for package in ET.parse(path).iter("package"):
        for source in package.findall("sourcefile"):
            for line in source.findall("line"):
                key = package.get("name"), source.get("name"), int(line.attrib["nr"])
                lines[key] = int(line.attrib["ci"]) > 0
    if not lines:
        raise ValueError(f"No source coverage in {path}")
    return lines


def main():
    core = read_lines("core/build/reports/jacoco/test/jacocoTestReport.xml")
    app = {}
    for flavor in ("play", "sideload"):
        cap = flavor.capitalize()
        lines = read_lines(f"app/build/reports/jacoco/jacoco{cap}DebugReport/jacoco{cap}DebugReport.xml")
        print(f"{flavor}: {sum(lines.values())}/{len(lines)} lines")
        for key, hit in lines.items():
            app[key] = hit or app.get(key, False)

    report = ET.Element("report", name="GeoSweep source lines")
    total = covered = 0
    for module, lines in (("core", core), ("app", app)):
        group = ET.SubElement(report, "group", name=module)
        ET.SubElement(group, "counter", type="LINE", covered=str(sum(lines.values())),
                      missed=str(len(lines) - sum(lines.values())))
        total += len(lines)
        covered += sum(lines.values())
    ET.SubElement(report, "counter", type="LINE", covered=str(covered), missed=str(total-covered))
    out = Path("build/reports/jacoco/jacocoMergedReport/jacocoMergedReport.xml")
    out.parent.mkdir(parents=True, exist_ok=True)
    ET.ElementTree(report).write(out, encoding="utf-8", xml_declaration=True)
    print(f"Combined line coverage: {100 * covered / total:.2f}%")


if __name__ == "__main__":
    main()
