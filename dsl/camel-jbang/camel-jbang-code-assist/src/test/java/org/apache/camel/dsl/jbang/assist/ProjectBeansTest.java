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
package org.apache.camel.dsl.jbang.assist;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * What the source editor tells about a line from the rest of the project: problems marked as soon as a file opens, the
 * values of property placeholders, where a bean is declared (and a jump to it), and where an endpoint is used.
 */
class ProjectBeansTest {

    @TempDir
    Path dir;

    @Test
    void theBeansARouteRefersToAreFound() throws Exception {
        Files.writeString(dir.resolve("OrderService.java"), """
                package com.acme;

                import org.apache.camel.BindToRegistry;

                @BindToRegistry("orders")
                public class OrderService {
                    public String ship(String body) {
                        return body;
                    }
                }
                """);
        Files.writeString(dir.resolve("beans.camel.yaml"), """
                - beans:
                    - name: audit
                      type: "#class:com.acme.Audit"
                """);
        ProjectBeans beans = ProjectBeans.scan(List.of(dir.resolve("OrderService.java"), dir.resolve("beans.camel.yaml")));

        assertThat(beans.refOn("    .to(\"bean:orders?method=ship\")").line()).isEqualTo(4);
        assertThat(beans.refOn("    .bean(OrderService.class, \"ship\")").type()).isEqualTo("com.acme.OrderService");
        assertThat(beans.refOn("    .bean(\"orders\")").label()).isEqualTo("orders");
        assertThat(beans.refOn("            ref: audit").filePath()).endsWith("beans.camel.yaml");
        assertThat(beans.refOn("            ref: audit").type()).isEqualTo("com.acme.Audit");
        assertThat(beans.refOn("  <bean ref=\"orders\"/>").label()).isEqualTo("orders");
        assertThat(beans.refOn("    .to(\"log:info\")")).isNull();
        assertThat(beans.refOn("    .to(\"bean:unknown\")")).isNull();
        assertThat(ProjectBeans.describe(beans.refOn("    .to(\"bean:orders\")")))
                .isEqualTo("orders (com.acme.OrderService) is declared in OrderService.java:5 — Enter goes there");
    }
}
