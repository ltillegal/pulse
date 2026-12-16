#!/usr/bin/env python3
"""Static sanity checks for the Pulse project (runs on Linux and macOS)."""
import json
import pathlib
import re
import sys

ROOT = pathlib.Path(__file__).resolve().parent.parent
errors: list[str] = []
warnings: list[str] = []
ok: list[str] = []


def fail(message: str) -> None:
    errors.append(message)


def warn(message: str) -> None:
    warnings.append(message)


def app_swift_files() -> list[pathlib.Path]:
    return sorted(ROOT.glob("Pulse/**/*.swift"))


def test_swift_files() -> list[pathlib.Path]:
    return sorted(ROOT.glob("PulseUITests/**/*.swift")) + sorted(ROOT.glob("PulseTests/**/*.swift"))


def swift_files() -> list[pathlib.Path]:
    return app_swift_files() + test_swift_files()


def strip_comments(text: str) -> str:
    out = []
    i, n = 0, len(text)
    in_string = False
    in_block = False
    in_line = False
    while i < n:
        ch = text[i]
        nxt = text[i + 1] if i + 1 < n else ""
        if in_line:
            if ch == "\n":
                in_line = False
                out.append(ch)
            i += 1
            continue
        if in_block:
            if ch == "*" and nxt == "/":
                in_block = False
                i += 2
                continue
            i += 1
            continue
        if in_string:
            out.append(ch)
            if ch == "\\":
                out.append(nxt)
                i += 2
                continue
            if ch == '"':
                in_string = False
            i += 1
            continue
        if ch == '"':
            in_string = True
            out.append(ch)
            i += 1
            continue
        if ch == "/" and nxt == "/":
            in_line = True
            i += 2
            continue
        if ch == "/" and nxt == "*":
            in_block = True
            i += 2
            continue
        out.append(ch)
        i += 1
    return "".join(out)


def check_structure() -> None:
    for path in swift_files():
        code = strip_comments(path.read_text(encoding="utf-8"))
        for opener, closer in (("{", "}"), ("(", ")"), ("[", "]")):
            diff = code.count(opener) - code.count(closer)
            if diff:
                fail(f"{path.relative_to(ROOT)}: unbalanced {opener}{closer} ({diff:+d})")
        if "\t" in code:
            warn(f"{path.relative_to(ROOT)}: contains tabs")
        if "\r" in code:
            fail(f"{path.relative_to(ROOT)}: CRLF line endings")
    ok.append(f"{len(swift_files())} Swift files structurally balanced")


def parse_strings(path: pathlib.Path) -> dict[str, str]:
    text = path.read_text(encoding="utf-8")
    body = re.sub(r"/\*.*?\*/", "", text, flags=re.S)
    entries = re.findall(r'"((?:[^"\\]|\\.)*)"\s*=\s*"((?:[^"\\]|\\.)*)"\s*;', body)
    leftover = re.sub(r'"((?:[^"\\]|\\.)*)"\s*=\s*"((?:[^"\\]|\\.)*)"\s*;', "", body).strip()
    if leftover:
        fail(f"{path.relative_to(ROOT)}: unparsed content {leftover[:80]!r}")
    pairs: dict[str, str] = {}
    for key, value in entries:
        if key in pairs:
            fail(f"{path.relative_to(ROOT)}: duplicate key {key!r}")
        pairs[key] = value
    return pairs


def check_localization() -> None:
    languages = ["en", "ru", "fa", "es", "pt", "zh-Hans", "pl", "uk", "hi"]
    paths = {lang: ROOT / f"Pulse/{lang}.lproj/Localizable.strings" for lang in languages}
    missing = [lang for lang, path in paths.items() if not path.exists()]
    if missing:
        fail(f"localization files are missing: {', '.join(missing)}")
        return

    tables = {lang: parse_strings(path) for lang, path in paths.items()}
    base = tables["en"]

    for lang, table in tables.items():
        if lang == "en":
            continue
        for key in sorted(set(base) - set(table)):
            fail(f"{lang}: missing key {key!r}")
        for key in sorted(set(table) - set(base)):
            fail(f"en: missing key {key!r} (from {lang})")
    en, ru = base, tables["ru"]

    patterns = [
        r'Text\("([^"\\]+)"\)',
        r'Label\("([^"\\]+)"',
        r'Button\("([^"\\]+)"',
        r'Section\("([^"\\]+)"',
        r'\.navigationTitle\("([^"\\]+)"\)',
        r'TextField\("([^"\\]+)"',
        r'DatePicker\("([^"\\]+)"',
        r'\.alert\("([^"\\]+)"',
        r'confirmationDialog\("([^"\\]+)"',
        r'\.accessibilityLabel\("([^"\\]+)"',
        r'String\(localized: "([^"\\]+)"\)',
        r'L10n\.t\("([^"\\]+)"',
    ]
    used: set[str] = set()
    for path in app_swift_files():
        text = path.read_text(encoding="utf-8")
        for pattern in patterns:
            used.update(re.findall(pattern, text))

    for literal in sorted(used):
        if literal.startswith("🍔"):
            continue
        if "\\(" in literal:
            prefix = literal.split("\\(")[0]
            if not any(key.startswith(prefix) and "%" in key for key in en):
                fail(f"no localized key for interpolated string {literal!r}")
        elif literal not in en:
            fail(f"missing key for code string {literal!r}")

    ok.append(f"localization: {len(en)} keys, all languages in sync, {len(used)} code strings covered")


def check_project_references() -> None:
    pbx = ROOT / "Pulse.xcodeproj/project.pbxproj"
    if not pbx.exists():
        fail("project.pbxproj is missing")
        return
    text = pbx.read_text(encoding="utf-8")

    on_disk = {p.name for p in swift_files()}
    in_project = set(re.findall(r'path = "?([A-Za-z0-9_+ .]+\.swift)"?;', text))

    for name in sorted(on_disk - in_project):
        fail(f"{name} exists on disk but is not in the Xcode project")
    for name in sorted(in_project - on_disk):
        fail(f"{name} is referenced by the project but missing on disk")

    for relative in re.findall(r'path = "?([A-Za-z0-9_+./]+\.(?:xcassets|png|strings))"?;', text):
        if not (ROOT / "Pulse" / relative).exists():
            fail(f"referenced file is missing: {relative}")

    ok.append(f"project references: {len(on_disk)} Swift files in sync")


def check_json() -> None:
    for path in sorted(ROOT.glob("Pulse/**/*.json")):
        try:
            json.loads(path.read_text(encoding="utf-8"))
        except json.JSONDecodeError as exc:
            fail(f"{path.relative_to(ROOT)}: invalid JSON ({exc})")
    ok.append("asset catalog JSON is valid")


def check_yaml() -> None:
    path = ROOT / "project.yml"
    try:
        import yaml  # type: ignore
    except ImportError:
        warn("PyYAML is not installed - project.yml not validated")
        return
    try:
        yaml.safe_load(path.read_text(encoding="utf-8"))
    except Exception as exc:  # noqa: BLE001
        fail(f"project.yml: {exc}")
        return
    ok.append("project.yml is valid YAML")


def check_cyrillic_leftovers() -> None:
    allowed = {"Pulse/ru.lproj/Localizable.strings",
               "Pulse/Support/AppLanguage.swift",
               "Pulse/Models/SeedData.swift"}
    for path in app_swift_files():
        relative = str(path.relative_to(ROOT))
        if relative in allowed:
            continue
        text = path.read_text(encoding="utf-8")
        for number, line in enumerate(text.splitlines(), start=1):
            if re.search(r"[А-Яа-яЁё]", line):
                warn(f"{relative}:{number}: Cyrillic in source (use localization)")


check_structure()
check_localization()
check_project_references()
check_json()
check_yaml()
check_cyrillic_leftovers()

for line in ok:
    print(f"  ok   {line}")
for line in warnings:
    print(f"  warn {line}")
for line in errors:
    print(f"  FAIL {line}")

print()
if errors:
    print(f"{len(errors)} error(s), {len(warnings)} warning(s)")
    sys.exit(1)
print(f"all checks passed ({len(warnings)} warning(s))")
