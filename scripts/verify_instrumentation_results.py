#!/usr/bin/env python3
"""Verify Android connected-test JUnit XML and emit concise failure diagnostics."""

from __future__ import annotations

import argparse
import sys
import xml.etree.ElementTree as ET
from pathlib import Path


def reports_in(directory: Path) -> list[Path]:
    return sorted(directory.glob("TEST-*.xml"))


def read_summaries(reports: list[Path]) -> tuple[list[tuple[Path, ET.Element]], list[str]]:
    parsed: list[tuple[Path, ET.Element]] = []
    errors: list[str] = []
    for report in reports:
        try:
            parsed.append((report, ET.parse(report).getroot()))
        except (ET.ParseError, OSError) as exc:
            errors.append(f"{report.name}: cannot read JUnit report: {exc}")
    return parsed, errors


def verify(directory: Path) -> int:
    reports = reports_in(directory)
    parsed, errors = read_summaries(reports)
    total = failures = test_errors = skipped = 0
    for _, root in parsed:
        total += int(root.get("tests", "0"))
        failures += int(root.get("failures", "0"))
        test_errors += int(root.get("errors", "0"))
        skipped += int(root.get("skipped", "0"))

    for error in errors:
        print(f"::error::JUnit report verification could not read a report: {error}")
    if reports and total > 0 and not errors and failures == 0 and test_errors == 0 and skipped == 0:
        print(f"Verified {total} instrumentation tests passed in {len(reports)} JUnit report(s).")
        return 0

    print(
        "::error::JUnit reports do not confirm a clean run: "
        f"reports={len(reports)}, tests={total}, failures={failures}, "
        f"errors={test_errors}, skipped={skipped}."
    )
    return 1


def diagnose(directory: Path) -> int:
    reports = sorted(directory.glob("**/*.xml"))
    parsed, errors = read_summaries(reports)
    failures: list[str] = []
    for report, root in parsed:
        for case in root.iter("testcase"):
            result = case.find("failure")
            if result is None:
                result = case.find("error")
            if result is not None:
                detail = (result.get("message") or result.text or "").strip()
                detail = " ".join(detail.split())
                failures.append(
                    f"{case.get('classname', '')}.{case.get('name', '')} "
                    f"({report.name}): {detail[:800]}"
                )

    for error in errors:
        print(f"::error::Instrumentation report could not be read: {error}")
    for failure in failures[:20]:
        print(f"::error::Android instrumentation test failure: {failure}")
    if not failures and not errors:
        print(
            "::warning::No failing JUnit XML test case found "
            f"(reports discovered: {len(reports)}). See uploaded raw log/report artifact."
        )
    return 0


def main() -> int:
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--diagnose", action="store_true", help="emit test-case failure annotations")
    parser.add_argument("directory", type=Path, help="Gradle connected-test results directory")
    args = parser.parse_args()
    return diagnose(args.directory) if args.diagnose else verify(args.directory)


if __name__ == "__main__":
    raise SystemExit(main())
