#!/usr/bin/env python3
"""Зводить результати тестів і покриття коду в один Markdown-звіт.

Читає JUnit XML із каталогів test-results (unit та інструментальні тести) і
XML-звіт JaCoCo. Нічого не запускає, тож безпечний для виклику на CI після
Gradle-завдань, а також локально:

    python scripts/summarize_tests.py [корінь проєкту] [--min-coverage N]

Код завершення 1, якщо є провалені тести або покриття рядків нижче заданого мінімуму.
"""
import argparse
import sys
import xml.etree.ElementTree as ET
from pathlib import Path

COVERAGE_REPORTS = [
    "app/build/reports/coverage/test/debug/report.xml",
    "app/build/reports/jacoco/createDebugUnitTestCoverageReport/jacoco.xml",
]


def read_suites(directory: Path):
    suites = []
    if not directory.is_dir():
        return suites
    for path in sorted(directory.rglob("TEST-*.xml")):
        root = ET.parse(path).getroot()
        suites.append(
            {
                "name": root.get("name", path.stem),
                "tests": int(root.get("tests", 0)),
                "failures": int(root.get("failures", 0)),
                "errors": int(root.get("errors", 0)),
                "skipped": int(root.get("skipped", 0)),
                "time": float(root.get("time", 0)),
                "failed_cases": [
                    (case.get("classname", ""), case.get("name", ""))
                    for case in root.iter("testcase")
                    if case.find("failure") is not None or case.find("error") is not None
                ],
            }
        )
    return suites


def totals(suites):
    keys = ("tests", "failures", "errors", "skipped")
    result = {key: sum(s[key] for s in suites) for key in keys}
    result["time"] = sum(s["time"] for s in suites)
    return result


def read_coverage(root: Path):
    for relative in COVERAGE_REPORTS:
        path = root / relative
        if not path.is_file():
            continue
        tree = ET.parse(path).getroot()
        packages = []
        for package in tree.iter("package"):
            counters = {c.get("type"): c for c in package.findall("counter")}
            packages.append((package.get("name", "").replace("/", "."), counters))
        total = {c.get("type"): c for c in tree.findall("counter")}
        return packages, total
    return None


def percent(counter):
    if counter is None:
        return None
    covered = int(counter.get("covered", 0))
    missed = int(counter.get("missed", 0))
    return 100.0 * covered / (covered + missed) if covered + missed else None


def fmt(value):
    return "—" if value is None else f"{value:.1f} %"


def main() -> int:
    parser = argparse.ArgumentParser(description=__doc__, formatter_class=argparse.RawDescriptionHelpFormatter)
    parser.add_argument("root", nargs="?", default=".")
    parser.add_argument("--min-coverage", type=float, default=None, help="мінімальне покриття рядків, %")
    args = parser.parse_args()
    root = Path(args.root)

    lines = ["# Звіт про тестування", ""]
    failed = False

    sections = [
        ("Unit-тести", root / "app/build/test-results/testDebugUnitTest"),
        ("Інструментальні UI-тести", root / "app/build/outputs/androidTest-results"),
    ]
    lines += ["| Набір | Тестів | Провалено | Помилок | Пропущено | Час, с |", "|---|---:|---:|---:|---:|---:|"]
    all_failed_cases = []
    for title, directory in sections:
        suites = read_suites(directory)
        if not suites:
            lines.append(f"| {title} | не запускались | | | | |")
            continue
        t = totals(suites)
        lines.append(f"| {title} | {t['tests']} | {t['failures']} | {t['errors']} | {t['skipped']} | {t['time']:.1f} |")
        if t["failures"] or t["errors"]:
            failed = True
        for suite in suites:
            all_failed_cases += suite["failed_cases"]

    if all_failed_cases:
        lines += ["", "## Провалені тести", ""]
        lines += [f"- `{cls}` — {name}" for cls, name in all_failed_cases]

    coverage = read_coverage(root)
    lines += ["", "## Покриття коду (JaCoCo)", ""]
    if coverage is None:
        lines.append("Звіт покриття не знайдено: виконайте `gradle createDebugUnitTestCoverageReport`.")
    else:
        packages, total = coverage
        line_total = percent(total.get("LINE"))
        lines += ["| Пакет | Рядки | Гілки | Методи |", "|---|---:|---:|---:|"]
        for name, counters in sorted(packages):
            lines.append(
                f"| {name} | {fmt(percent(counters.get('LINE')))} | "
                f"{fmt(percent(counters.get('BRANCH')))} | {fmt(percent(counters.get('METHOD')))} |"
            )
        lines.append(
            f"| **Разом** | **{fmt(line_total)}** | **{fmt(percent(total.get('BRANCH')))}** | "
            f"**{fmt(percent(total.get('METHOD')))}** |"
        )
        if args.min_coverage is not None and (line_total is None or line_total < args.min_coverage):
            lines += ["", f"Покриття рядків {fmt(line_total)} нижче мінімуму {args.min_coverage:.1f} %."]
            failed = True

    print("\n".join(lines))
    return 1 if failed else 0


if __name__ == "__main__":
    sys.exit(main())
