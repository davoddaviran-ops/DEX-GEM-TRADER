#!/usr/bin/env python3
"""Fail CI when common hard-coded credential formats appear in tracked source files."""
from pathlib import Path
import re
import subprocess
import sys

PATTERNS = [
    ("Telegram bot token", re.compile(r"\\b\\d{7,12}:[A-Za-z0-9_-]{30,}\\b")),
    ("PEM private key", re.compile(r"-----BEGIN (?:RSA |EC |OPENSSH )?PRIVATE KEY-----")),
    ("Bearer token", re.compile(r"(?i)\\bBearer\\s+[A-Za-z0-9._~+/-]{24,}")),
    ("GitHub personal access token", re.compile(r"\\bgh[pousr]_[A-Za-z0-9]{30,}\\b")),
    ("AWS access key ID", re.compile(r"\\bAKIA[0-9A-Z]{16}\\b")),
    ("Google API key", re.compile(r"\\bAIza[0-9A-Za-z_-]{35}\\b")),
    ("Slack token", re.compile(r"\\bxox[baprs]-[A-Za-z0-9-]{20,}\\b")),
]

EXCLUDED_SUFFIXES = {".png", ".jpg", ".jpeg", ".webp", ".gif", ".keystore", ".jks", ".apk", ".aab", ".jar", ".class", ".dex", ".zip"}

def tracked_files():
    output = subprocess.check_output(["git", "ls-files", "-z"])
    return [Path(p.decode()) for p in output.split(b"\\0") if p]

def main():
    findings = []
    for path in tracked_files():
        if not path.is_file() or path.suffix.lower() in EXCLUDED_SUFFIXES:
            continue
        try:
            content = path.read_text(encoding="utf-8")
        except (UnicodeDecodeError, OSError):
            continue
        for label, pattern in PATTERNS:
            for match in pattern.finditer(content):
                line = content.count("\\n", 0, match.start()) + 1
                findings.append((str(path), line, label))
    if findings:
        print("Potential hard-coded credentials detected:")
        for path, line, label in findings:
            print(f"- {path}:{line}: {label}")
        print("Remove the credential and rotate it if it was ever exposed.")
        return 1
    print("Credential pattern scan passed.")
    return 0

if __name__ == "__main__":
    sys.exit(main())
