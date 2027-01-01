#!/usr/bin/env python3
#
# Licensed to the Apache Software Foundation (ASF) under one or more
# contributor license agreements.  See the NOTICE file distributed with
# this work for additional information regarding copyright ownership.
# The ASF licenses this file to You under the Apache License, Version 2.0
# (the "License"); you may not use this file except in compliance with
# the License.  You may obtain a copy of the License at
#
#      http://www.apache.org/licenses/LICENSE-2.0
#
# Unless required by applicable law or agreed to in writing, software
# distributed under the License is distributed on an "AS IS" BASIS,
# WITHOUT WARRANTIES OR CONDITIONS OF ANY KIND, either express or implied.
# See the License for the specific language governing permissions and
# limitations under the License.
#

"""Finds the anchors and links in the documentation that stop the build of the website.

The website checks its finished HTML pages and is not published when one of them has the same id twice, or a link to
a section that does not exist. This reads the AsciiDoc files instead, which takes a few seconds and needs no build.

It reports:

* an anchor that is the same as the id of a heading, so the page has the id twice
* an anchor that is the same as an id of the generated sections, such as the Message Body section of a component
* a link to a section that does not exist on the page, such as after a heading was renamed or moved
* a link to a page below /latest/, as these are redirects that the website cannot check
* a link that begins with https://camel.apache.org, which the website does not allow

Run it from anywhere in the checkout: python3 docs/tools/check_links.py
"""

import os
import re
import subprocess
import sys
from collections import defaultdict
from dataclasses import dataclass, field
from pathlib import Path

ROOT = Path(__file__).resolve().parents[2]

FENCE = re.compile(r"^(-{4,}|\.{4,}|\+{4,}|/{4,}|```+)[\w,]*\s*$")
HEADING = re.compile(r"^(={2,6})\s+(\S.*?)\s*$")
BLOCK_ID = re.compile(r"^\[(?:\[([^\],]+)(?:,[^\]]*)?\]|[\w-]*#([^\],.%]+)[^\]]*)\]\s*$")
ATTRIBUTE_LINE = re.compile(r"^\[.*\]\s*$")
INLINE_ANCHOR = re.compile(r"\[\[([^\s\],]+)(?:,[^\]]*)?\]\]")
# Links and anchors work in `code`, but not in `+code+`
LITERAL = re.compile(r"`\+.+?\+`|\+\+.+?\+\+|pass:\w*\[.*?\]")
DOC_TITLE = re.compile(r"^(?:=|:doctitle:)\s+(\S.*?)\s*$")
TITLE_ANCHOR = re.compile(r"^(.*\S)\s*\[\[([^\s\],]+)(?:,[^\]]*)?\]\]$")
PARTIAL = re.compile(r"^include::(?:[\w.-]*:)?partial\$([\w./-]+\.adoc)\[")

TEXT_REF = re.compile(r"<<([^<>,]+)(?:,[^<>]*)?>>")
XREF = re.compile(r"(?<!\\)xref:([^\s\[#]*)#([^\s\[]+)\[")
LATEST = re.compile(r"link:(/[\w-]+/latest/[^\s\[]+)\[")
SITE_URL = re.compile(r"(?<!\\)https://camel\.apache\.org[^\s\[]*")

# The pages that the website itself has below /latest/, so that its own links to them work
LATEST_PAGES = re.compile(r"/latest/(index\.html)?(#.*)?$")


@dataclass
class Problem:
    file: str
    line: int
    message: str


@dataclass
class Page:
    """The ids, the titles and the text of one file."""

    file: str
    lines: list = field(default_factory=list)
    headings: dict = field(default_factory=dict)
    anchors: dict = field(default_factory=lambda: defaultdict(list))
    titles: set = field(default_factory=set)
    partials: list = field(default_factory=list)


def heading_id(title):
    """The id that Asciidoctor gives to a heading, with the idprefix and the idseparator of the website."""
    title = INLINE_ANCHOR.sub("", title)
    title = re.sub(r"(?:xref|link|https?):[^\s\[]*\[([^\]]*)\]", r"\1", title)
    # Asciidoctor makes a dash or an ellipsis of these first, and then removes it
    title = re.sub(r"\{empty\}| -- |(?<=\w)--(?=\w)|\.\.\.", "", title)
    title = re.sub(r"&[a-z]+;|&#\d+;", "", title).lower()
    title = re.sub(r"[^\w\s.\-]", "", title)
    return "_" + re.sub(r"[\s._\-]+", "_", title).strip("_")


def parse(file, text):
    page = Page(file)
    fence = None
    block_id = None
    doc_title = ""
    for number, line in enumerate(text.split("\n"), 1):
        match = FENCE.match(line)
        if match:
            fence = match[1] if fence is None else None if fence == match[1] else fence
            continue
        if fence or line.startswith("//"):
            continue
        page.lines.append((number, line))

        match = PARTIAL.match(line)
        if match:
            page.partials.append(match[1].split("/")[-1])
        match = BLOCK_ID.match(line)
        if match:
            block_id = (match[1] or match[2], number)
            continue
        match = DOC_TITLE.match(line)
        if match:
            doc_title = match[1]
        match = HEADING.match(line)
        if match:
            title = match[2].replace("{doctitle}", doc_title)
            # an anchor at the end of the title replaces the id of the heading, and is not a part of its text
            end_anchor = TITLE_ANCHOR.match(title)
            if end_anchor:
                title = end_anchor[1]
            elif block_id:
                # an anchor on the line above replaces the id of the heading
                page.anchors[block_id[0]].append(block_id[1])
            else:
                base = name = heading_id(title)
                count = 2
                while name in page.headings:
                    name = f"{base}_{count}"
                    count += 1
                page.headings[name] = number
            if not INLINE_ANCHOR.search(title):
                # a heading with an anchor in it cannot be linked with its text
                page.titles.add(title)
        elif block_id and line.strip() and not ATTRIBUTE_LINE.match(line):
            page.anchors[block_id[0]].append(block_id[1])
        for anchor in INLINE_ANCHOR.findall(LITERAL.sub("", line)):
            page.anchors[anchor].append(number)
        if line.strip() and not ATTRIBUTE_LINE.match(line):
            block_id = None
    return page


def partial_ids(name, partials, seen=()):
    """The ids of a shared partial, with the partials that it includes."""
    if name not in partials or name in seen:
        return set()
    partial = partials[name]
    ids = set(partial.headings) | set(partial.anchors)
    for child in partial.partials:
        ids |= partial_ids(child, partials, (*seen, name))
    return ids


def check(files):
    """Checks the pages, a dict of the file name to its text, and returns the problems."""
    pages = {file: parse(file, text) for file, text in files.items()}
    partials = {file.split("/")[-1]: page for file, page in pages.items() if "/partials/" in file}
    by_name = defaultdict(list)
    for file, page in pages.items():
        if "/partials/" not in file:
            by_name[file.split("/")[-1]].append(page)

    def ids(page):
        answer = set(page.headings) | set(page.anchors)
        for name in page.partials:
            answer |= partial_ids(name, partials)
        return answer

    problems = []
    for file, page in pages.items():
        if "/partials/" in file:
            continue

        generated = set()
        for name in page.partials:
            generated |= partial_ids(name, partials)
        for anchor, lines in page.anchors.items():
            # Asciidoctor gives a heading another id when the anchor comes before it, so only a later one is a duplicate
            if anchor in page.headings and lines[-1] >= page.headings[anchor]:
                heading = page.headings[anchor]
                problems.append(Problem(file, lines[-1],
                    f"the anchor {anchor} is also the id of the heading on line {heading}, so the page has it twice: "
                    "remove the anchor"))
            elif anchor in generated:
                problems.append(Problem(file, lines[0],
                    f"the anchor {anchor} is also the id of a generated section of this page, so the page has it "
                    "twice: remove the anchor"))
            elif len(lines) > 1:
                problems.append(Problem(file, lines[1],
                    f"the anchor {anchor} is already on line {lines[0]}: remove one of them"))

        for number, line in page.lines:
            for target in TEXT_REF.findall(LITERAL.sub("", line)):
                target = target.strip().removeprefix("#")
                # a target with a page or an attribute, such as <<page.adoc#id>>, is not checked here
                if re.search(r"[#{]|\.adoc", target) or target in ids(page) or target in page.titles:
                    continue
                problems.append(Problem(file, number,
                    f"<<{target}>> is not a section of this page: use <<_the_id,text>>, or "
                    "xref:page.adoc#_the_id[text] when the section is on another page"))

            for target, anchor in XREF.findall(line):
                if "{" in target + anchor:
                    continue
                # Without next@ this is the latest release, which can have other sections than this checkout
                if "components::" in target and "next@" not in target and "/user-manual/" in file:
                    continue
                if "::" in target and not re.search(r"(^|@)(components|manual)::|^(components|manual):", target):
                    continue
                name = re.split(r"[:/]", target)[-1]
                candidates = by_name.get(name, []) if name else [page]
                # A page that does not exist is found by the xref-check goal
                if candidates and not any(anchor in ids(c) for c in candidates):
                    problems.append(Problem(file, number,
                        f"{name or 'this page'} has no section #{anchor}: was the heading renamed or moved?"))

            for target in LATEST.findall(line):
                if not LATEST_PAGES.search(target):
                    problems.append(Problem(file, number,
                        f"{target} is a redirect that the website cannot check: use "
                        f"{target.replace('/latest/', '/next/')}"))

            # an attribute line, such as the summary of a section, is not shown as a link
            for url in [] if ATTRIBUTE_LINE.match(line) else SITE_URL.findall(LITERAL.sub("", line)):
                problems.append(Problem(file, number,
                    f"{url} must not have the address of the website: use xref: or link:/"))

    return sorted(problems, key=lambda p: (p.file, p.line))


def doc_files(root):
    """The AsciiDoc files of the website, without the copies in the catalog and the links to the component pages."""
    listed = subprocess.run(["git", "-C", str(root), "ls-files", "-z", "--", "*.adoc"],
                            check=True, capture_output=True, text=True).stdout
    files = {}
    for file in filter(None, listed.split("\0")):
        path = root / file
        # a page outside of a modules folder of docs, such as a readme, is not on the website
        if "/src/main/docs/" not in file and not re.match(r"docs/.*modules/", file):
            continue
        if path.is_symlink() or not path.is_file():
            continue
        files[file] = path.read_text(encoding="utf-8")
    return files


def main():
    files = doc_files(ROOT)
    problems = check(files)
    for p in problems:
        print(f"{p.file}:{p.line}: {p.message}")
        if os.environ.get("GITHUB_ACTIONS") == "true":
            print(f"::error file={p.file},line={p.line}::{p.message.replace('%', '%25')}")
    print(f"{len(files)} files, {len(problems)} problems")
    return 1 if problems else 0


if __name__ == "__main__":
    sys.exit(main())
