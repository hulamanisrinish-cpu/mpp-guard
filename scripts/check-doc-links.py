#!/usr/bin/env python3
"""Verify that relative links and images in project documentation resolve."""
import glob
import os
import re
import sys

DOCUMENTS = (
    ["README.md", "CONTRIBUTING.md", "SECURITY.md", "CHANGELOG.md"]
    + sorted(glob.glob("docs/*.md"))
    + sorted(glob.glob("docs/adr/*.md"))
    + sorted(glob.glob("assets/**/*.md", recursive=True))
)

LINK = re.compile(r"\]\(([^)\s]+)\)")
missing = []

for document in DOCUMENTS:
    with open(document, encoding="utf-8") as handle:
        text = handle.read()
    for match in LINK.finditer(text):
        link = match.group(1)
        if link.startswith(("http://", "https://", "mailto:", "#")):
            continue
        path = link.split("#", 1)[0]
        if not path:
            continue
        target = os.path.normpath(os.path.join(os.path.dirname(document), path))
        if not os.path.exists(target):
            missing.append((document, link, target))

if missing:
    for document, link, target in missing:
        print(f"MISSING {document}: {link} -> {target}")
    sys.exit(1)

print(f"OK: all relative links in {len(DOCUMENTS)} documents resolve")
