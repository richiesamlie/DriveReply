#!/usr/bin/env python3
"""Generate a Markdown CI summary from Gradle JUnit XML results and optional JaCoCo XML coverage."""

from __future__ import annotations

import argparse
from dataclasses import dataclass, field
from pathlib import Path
import sys
from typing import Optional
import xml.etree.ElementTree as ET


@dataclass
class JUnitSummary:
    tests: int = 0
    failures: int = 0
    errors: int = 0
    skipped: int = 0
    time_seconds: float = 0.0
    failed_cases: list[str] = field(default_factory=list)

    @property
    def passed(self) -> int:
        return max(0, self.tests - self.failures - self.errors - self.skipped)


@dataclass
class CoverageCounter:
    covered: int = 0
    missed: int = 0

    @property
    def total(self) -> int:
        return self.covered + self.missed

    @property
    def percent(self) -> float:
        return (self.covered / self.total * 100.0) if self.total > 0 else 0.0


@dataclass
class PackageCoverage:
    name: str
    instructions: CoverageCounter = field(default_factory=CoverageCounter)
    branches: CoverageCounter = field(default_factory=CoverageCounter)
    lines: CoverageCounter = field(default_factory=CoverageCounter)


@dataclass
class JacocoSummary:
    instructions: CoverageCounter = field(default_factory=CoverageCounter)
    branches: CoverageCounter = field(default_factory=CoverageCounter)
    lines: CoverageCounter = field(default_factory=CoverageCounter)
    packages: list[PackageCoverage] = field(default_factory=list)


def parse_junit_dir(junit_dir: Path) -> JUnitSummary:
    """Aggregate all TEST-*.xml files under junit_dir."""
    summary = JUnitSummary()
    if not junit_dir.is_dir():
        return summary

    for xml_path in sorted(junit_dir.glob("TEST-*.xml")):
        try:
            root = ET.parse(xml_path).getroot()
        except ET.ParseError:
            continue
        suites = [root] if root.tag == "testsuite" else root.findall("testsuite")
        for suite in suites:
            summary.tests += int(suite.attrib.get("tests", "0"))
            summary.failures += int(suite.attrib.get("failures", "0"))
            summary.errors += int(suite.attrib.get("errors", "0"))
            summary.skipped += int(suite.attrib.get("skipped", "0"))
            summary.time_seconds += float(suite.attrib.get("time", "0") or 0.0)
            for testcase in suite.findall("testcase"):
                if testcase.find("failure") is not None or testcase.find("error") is not None:
                    cls = testcase.attrib.get("classname", "")
                    name = testcase.attrib.get("name", "")
                    summary.failed_cases.append(f"`{cls}.{name}`" if cls else f"`{name}`")
    return summary


def _read_counters(element: ET.Element) -> tuple[CoverageCounter, CoverageCounter, CoverageCounter]:
    inst = CoverageCounter()
    branch = CoverageCounter()
    line = CoverageCounter()
    for counter in element.findall("counter"):
        ctype = counter.attrib.get("type")
        covered = int(counter.attrib.get("covered", "0"))
        missed = int(counter.attrib.get("missed", "0"))
        if ctype == "INSTRUCTION":
            inst = CoverageCounter(covered=covered, missed=missed)
        elif ctype == "BRANCH":
            branch = CoverageCounter(covered=covered, missed=missed)
        elif ctype == "LINE":
            line = CoverageCounter(covered=covered, missed=missed)
    return inst, branch, line


def parse_jacoco_xml(jacoco_xml: Path) -> Optional[JacocoSummary]:
    """Parse overall and per-package counters from a JaCoCo XML report."""
    if not jacoco_xml.is_file():
        return None
    try:
        root = ET.parse(jacoco_xml).getroot()
    except ET.ParseError:
        return None

    inst, branch, line = _read_counters(root)
    packages: list[PackageCoverage] = []
    for pkg_el in root.findall("package"):
        raw_name = pkg_el.attrib.get("name", "")
        pkg_name = raw_name.replace("/", ".") if raw_name else "(default)"
        p_inst, p_branch, p_line = _read_counters(pkg_el)
        if p_inst.total == 0 and p_line.total == 0:
            continue
        packages.append(
            PackageCoverage(
                name=pkg_name,
                instructions=p_inst,
                branches=p_branch,
                lines=p_line,
            )
        )
    packages.sort(key=lambda p: p.name)
    return JacocoSummary(instructions=inst, branches=branch, lines=line, packages=packages)


def render_markdown(junit: JUnitSummary, jacoco: Optional[JacocoSummary]) -> str:
    """Render GitHub Step Summary Markdown."""
    lines: list[str] = ["## DriveReply CI Quality Summary", ""]

    lines.append("### Unit Tests (`testDebugUnitTest`)")
    if junit.tests == 0:
        lines.append("_No JUnit XML test results found._")
    else:
        lines.extend(
            [
                "| Total | Passed | Failed | Errors | Skipped | Duration |",
                "| ---: | ---: | ---: | ---: | ---: | ---: |",
                f"| {junit.tests} | {junit.passed} | {junit.failures} | {junit.errors} | {junit.skipped} | {junit.time_seconds:.2f}s |",
            ]
        )
        if junit.failed_cases:
            lines.append("")
            lines.append("**Failing test cases:**")
            for case in junit.failed_cases[:20]:
                lines.append(f"- {case}")

    lines.extend(["", "### Unit Test Coverage (JaCoCo)"])
    if jacoco is None or jacoco.instructions.total == 0:
        lines.append("_JaCoCo coverage report unavailable._")
    else:
        lines.extend(
            [
                f"- **Instructions:** {jacoco.instructions.percent:.1f}% ({jacoco.instructions.covered}/{jacoco.instructions.total})",
                f"- **Branches:** {jacoco.branches.percent:.1f}% ({jacoco.branches.covered}/{jacoco.branches.total})",
                f"- **Lines:** {jacoco.lines.percent:.1f}% ({jacoco.lines.covered}/{jacoco.lines.total})",
                "",
                "| Package | Instructions | Branches | Lines |",
                "| --- | ---: | ---: | ---: |",
            ]
        )
        for pkg in jacoco.packages:
            lines.append(
                f"| `{pkg.name}` | {pkg.instructions.percent:.1f}% ({pkg.instructions.covered}/{pkg.instructions.total}) "
                f"| {pkg.branches.percent:.1f}% ({pkg.branches.covered}/{pkg.branches.total}) "
                f"| {pkg.lines.percent:.1f}% ({pkg.lines.covered}/{pkg.lines.total}) |"
            )

    lines.append("")
    return "\n".join(lines)


def main(argv: Optional[list[str]] = None) -> int:
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--junit-dir", required=True, help="Directory containing TEST-*.xml files.")
    parser.add_argument("--jacoco-xml", default=None, help="Optional path to JaCoCo XML report.")
    parser.add_argument("--output", default=None, help="Write summary to file instead of stdout.")
    parser.add_argument("--append", default=None, help="Append summary to file (e.g. GITHUB_STEP_SUMMARY).")
    args = parser.parse_args(argv)

    junit = parse_junit_dir(Path(args.junit_dir))
    jacoco = parse_jacoco_xml(Path(args.jacoco_xml)) if args.jacoco_xml else None
    markdown = render_markdown(junit, jacoco)

    if args.append:
        out_path = Path(args.append)
        out_path.parent.mkdir(parents=True, exist_ok=True)
        with out_path.open("a", encoding="utf-8") as handle:
            handle.write(markdown)
    elif args.output:
        out_path = Path(args.output)
        out_path.parent.mkdir(parents=True, exist_ok=True)
        out_path.write_text(markdown, encoding="utf-8")
    else:
        print(markdown)
    return 0


if __name__ == "__main__":
    sys.exit(main())
