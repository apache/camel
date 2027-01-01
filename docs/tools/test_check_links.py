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

"""Tests for check_links.py. Run in docs/tools: python3 -m unittest discover --verbose"""

import unittest

from check_links import ROOT, check, doc_files, heading_id, parse

PAGE = "components/camel-foo/src/main/docs/foo-component.adoc"
MANUAL = "docs/user-manual/modules/ROOT/pages/foo.adoc"


def messages(text, file=PAGE, **others):
    files = {file: text}
    files.update({name.replace("__", "/") + ".adoc": value for name, value in others.items()})
    return [f"{p.line}: {p.message}" for p in check(files)]


class HeadingIdTest(unittest.TestCase):
    """The ids are the ones that Asciidoctor gives, with the settings of the website."""

    def test_heading_ids(self):
        for title, expected in {
            "See also": "_see_also",
            "What is it? (v1.2), `a-b` & C++": "_what_is_it_v1_2_a_b_c",
            "Camel's way": "_camels_way",
            "a - b -- c": "_a_bc",
            "a/b: c (d)": "_ab_c_d",
            "Read a `List<Map>`": "_read_a_listmap",
            "`+<=+` and `+>=+` match": "_and_match",
            "See https://example.org[the site]": "_see_the_site",
            "a... b": "_a_b",
        }.items():
            with self.subTest(title):
                self.assertEqual(expected, heading_id(title))

    def test_same_heading_twice_gets_a_number(self):
        self.assertEqual(["_same", "_same_2"], list(parse(PAGE, "== Same\n\n== Same\n").headings))

    def test_title_of_the_page_in_a_heading(self):
        self.assertEqual(["_aws_components"],
                         list(parse(PAGE, "= AWS Component\n:doctitle: AWS\n\n== {doctitle} components\n").headings))


class DuplicateIdTest(unittest.TestCase):
    def test_anchor_in_the_heading_with_the_same_id(self):
        found = messages("= Foo\n\n== [[_see_also]]See also\n")
        self.assertEqual(1, len(found))
        self.assertIn("3: the anchor _see_also is also the id of the heading on line 3", found[0])

    def test_anchor_of_a_generated_section(self):
        found = messages("= Foo\n\n== [[_message_body]]Body\n\ninclude::partial$component-endpoint-headers.adoc[]\n",
                         docs__components__modules__ROOT__partials__component_endpoint_headers="== Message Body\n")
        self.assertEqual([], found, "another partial")
        found = messages("= Foo\n\n== [[_message_body]]Body\n\ninclude::partial$outer.adoc[]\n",
                         docs__components__modules__ROOT__partials__outer="include::partial$inner.adoc[]\n",
                         docs__components__modules__ROOT__partials__inner="== Message Body\n")
        self.assertEqual(1, len(found))
        self.assertIn("a generated section", found[0])

    def test_same_anchor_twice(self):
        found = messages("[[a]]\ntext\n\n[[a]]\ntext\n")
        self.assertEqual(1, len(found))
        self.assertIn("4: the anchor a is already on line 1", found[0])

    def test_anchor_that_replaces_the_id_is_fine(self):
        self.assertEqual([], messages("[#_see_also]\n[summary=\"x\",summary-hash=1]\n== See also\n\n<<_see_also>>\n"))
        self.assertEqual([], messages("== See also [[_see_also]]\n\n<<See also>>\n"))

    def test_anchor_for_an_old_name_is_fine(self):
        self.assertEqual([], messages("== [[_old]]New name\n\n<<_old>> <<_new_name>>\n"))

    def test_example_code_is_not_read(self):
        self.assertEqual([], messages("== Foo\n\n----\n== [[_foo]]Foo\n<<Nothing>>\n----\n"))


class SectionLinkTest(unittest.TestCase):
    def test_text_of_a_heading(self):
        self.assertEqual([], messages("== The `a` filter (new)\n\n<<The `a` filter (new)>>, <<_the_a_filter_new,x>>\n"))

    def test_text_of_a_section_that_moved_away(self):
        found = messages("== Foo\n\nSee <<Chaos rules>>.\n")
        self.assertEqual(1, len(found))
        self.assertIn("3: <<Chaos rules>> is not a section of this page", found[0])

    def test_text_of_a_heading_with_an_anchor_in_it(self):
        self.assertEqual(1, len(messages("== [[_old]]New name\n\n<<New name>>\n")))

    def test_literal_text_is_not_a_link(self):
        self.assertEqual([], messages("Use `+<<Nothing>>+` for it.\n"))

    def test_section_of_another_page(self):
        bar = {"docs__user-manual__modules__ROOT__pages__bar": "== Here\n"}
        self.assertEqual([], messages("xref:bar.adoc#_here[x]\n", MANUAL, **bar))
        found = messages("xref:bar.adoc#_gone[x]\n", MANUAL, **bar)
        self.assertEqual(1, len(found))
        self.assertIn("1: bar.adoc has no section #_gone", found[0])

    def test_released_version_of_a_component_page_is_not_checked(self):
        foo = {PAGE.removesuffix(".adoc"): "== Here\n"}
        self.assertEqual([], messages("xref:components::foo-component.adoc#_gone[x]\n", MANUAL, **foo))
        self.assertEqual(1, len(messages("xref:next@components::foo-component.adoc#_gone[x]\n", MANUAL, **foo)))


class WebsiteLinkTest(unittest.TestCase):
    def test_latest_is_a_redirect(self):
        found = messages("link:/camel-quarkus/latest/reference/extensions/jms.html[JMS]\n")
        self.assertEqual(1, len(found))
        self.assertIn("use /camel-quarkus/next/reference/extensions/jms.html", found[0])
        self.assertEqual([], messages("link:/camel-quarkus/latest/index.html[Camel Quarkus]\n"))

    def test_address_of_the_website(self):
        self.assertEqual(1, len(messages("https://camel.apache.org/manual/[x]\n")))
        self.assertEqual([], messages('<a xmlns="http://camel.apache.org/schema/spring">\n'))
        self.assertEqual([], messages('[summary="vertx-http:https://camel.apache.org",summary-hash=1]\n== Foo\n'))
        self.assertEqual([], messages("never a `\\https://camel.apache.org/...` URL\n"))


class CheckoutTest(unittest.TestCase):
    def test_files(self):
        files = doc_files(ROOT)
        self.assertGreater(len(files), 1000)
        self.assertFalse([f for f in files if f.startswith(("catalog/camel-catalog/", "design/"))])


if __name__ == "__main__":
    unittest.main()
