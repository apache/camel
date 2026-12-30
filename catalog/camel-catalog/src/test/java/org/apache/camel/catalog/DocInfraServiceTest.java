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
package org.apache.camel.catalog;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import java.util.TreeSet;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Stream;

import org.apache.camel.util.json.JsonArray;
import org.apache.camel.util.json.JsonObject;
import org.apache.camel.util.json.Jsoner;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;

/**
 * The infra attribute of a component page becomes the command <tt>camel infra run</tt> in its quick facts, so it must
 * be a service that the Camel CLI can run.
 */
class DocInfraServiceTest {

    private static final Path CATALOG = Path.of("src/generated/resources/org/apache/camel/catalog");
    private static final Pattern INFRA = Pattern.compile("^:infra: *(.*)$", Pattern.MULTILINE);

    @Test
    void infraIsAServiceOfTheCamelCli() throws Exception {
        Set<String> services = services();
        List<String> unknown = new ArrayList<>();
        int pages = 0;
        try (Stream<Path> docs = Files.list(CATALOG.resolve("docs"))) {
            for (Path doc : docs.filter(p -> p.toString().endsWith("-component.adoc")).sorted().toList()) {
                Matcher matcher = INFRA.matcher(Files.readString(doc));
                if (matcher.find()) {
                    pages++;
                    if (!services.contains(matcher.group(1).trim())) {
                        unknown.add(doc.getFileName() + ": " + matcher.group(1));
                    }
                }
            }
        }
        assertFalse(pages == 0, "There should be pages with an infra attribute");
        assertEquals(List.of(), unknown, "Not a service of camel infra, which has: " + services);
    }

    private static Set<String> services() throws Exception {
        Set<String> answer = new TreeSet<>();
        JsonArray services = (JsonArray) Jsoner.deserialize(Files.readString(CATALOG.resolve("test-infra/metadata.json")));
        for (Object service : services) {
            List<String> implementations = ((JsonObject) service).getCollection("aliasImplementation");
            List<String> aliases = ((JsonObject) service).getCollection("alias");
            for (String alias : aliases) {
                if (implementations == null || implementations.isEmpty()) {
                    answer.add(alias);
                } else {
                    implementations.forEach(implementation -> answer.add(alias + " " + implementation));
                }
            }
        }
        return answer;
    }
}
