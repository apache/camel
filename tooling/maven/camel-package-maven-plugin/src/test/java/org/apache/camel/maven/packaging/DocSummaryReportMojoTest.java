/*
 * Licensed to the Apache Software Foundation (ASF) under one or more
 * contributor license agreements.  See the NOTICE file distributed with
 * this work for additional information regarding copyright ownership.
 * The ASF licenses this file to You under the Apache License, Version 2.0
 * (the "License"); you may not use this file except in compliance with
 * the License.  You may obtain a copy of the License at
 *
 *      http://www.apache.org/licenses/LICENSE-2.0
 *
 * Unless required by applicable law or agreed to in writing, software
 * distributed under the License is distributed on an "AS IS" BASIS,
 * WITHOUT WARRANTIES OR CONDITIONS OF ANY KIND, either express or implied.
 * See the License for the specific language governing permissions and
 * limitations under the License.
 */
package org.apache.camel.maven.packaging;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;

import org.apache.camel.tooling.model.DocSectionParser;
import org.apache.camel.util.json.JsonArray;
import org.apache.camel.util.json.JsonObject;
import org.apache.camel.util.json.Jsoner;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

class DocSummaryReportMojoTest {

    @TempDir
    Path dir;

    @Test
    void reportsTheMissingAndStaleSummariesOfTheDocPages() throws Exception {
        String fresh = DocSectionParser.summaryLine("What the section holds", DocSectionParser.hash("== A\n\nText of A."));
        write("components/camel-foo/src/main/docs/foo-component.adoc", String.join("\n",
                "= Foo Component",
                "",
                fresh,
                "== A",
                "",
                "Text of A.",
                "",
                "[summary=\"Written for another text\",summary-hash=00000000]",
                "=== B",
                "",
                "Text of B.",
                "",
                "== C",
                "",
                "Text of C."));
        // not a doc page: in target, or not in src/main/docs
        write("components/camel-foo/target/classes/foo-component.adoc", "== X\n\nText.");
        write("components/camel-foo/README.adoc", "== Y\n\nText.");

        List<DocSummaryReportMojo.PageReport> pages = DocSummaryReportMojo.report(dir);
        assertEquals(1, pages.size());
        DocSummaryReportMojo.PageReport page = pages.get(0);
        assertEquals(3, page.sections().size());
        assertEquals(1, page.summarized());
        assertEquals(1, page.missing());
        assertEquals(1, page.stale());

        // the sections to summarize next, for the AI pass
        DocSummaryReportMojo mojo = new DocSummaryReportMojo();
        mojo.dir = dir.toFile();
        mojo.output = dir.resolve("todo.json").toFile();
        mojo.execute();
        JsonArray todo = (JsonArray) Jsoner.deserialize(Files.readString(mojo.output.toPath()));
        assertEquals(2, todo.size());
        JsonObject b = (JsonObject) todo.get(0);
        assertEquals("B", b.getString("title"));
        assertEquals("A", b.getString("parent"));
        assertEquals("stale", b.getString("state"));
        assertEquals(9, b.getInteger("line"));
        assertEquals(DocSectionParser.hash("=== B\n\nText of B."), b.getString("hash"));
        assertTrue(b.getString("file").endsWith("foo-component.adoc"), b.getString("file"));
        assertEquals("missing", ((JsonObject) todo.get(1)).getString("state"));
    }

    private void write(String path, String text) throws Exception {
        Path f = dir.resolve(path);
        Files.createDirectories(f.getParent());
        Files.writeString(f, text);
    }
}
