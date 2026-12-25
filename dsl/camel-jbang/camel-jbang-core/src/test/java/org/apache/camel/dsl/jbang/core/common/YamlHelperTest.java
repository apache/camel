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
package org.apache.camel.dsl.jbang.core.common;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;

class YamlHelperTest {

    public static class Bean {
        private String name;
        private String description;
        private List<String> tags = new ArrayList<>();
        private Map<String, String> labels = new LinkedHashMap<>();

        public String getName() {
            return name;
        }

        public void setName(String name) {
            this.name = name;
        }

        public String getDescription() {
            return description;
        }

        public void setDescription(String description) {
            this.description = description;
        }

        public List<String> getTags() {
            return tags;
        }

        public void setTags(List<String> tags) {
            this.tags = tags;
        }

        public Map<String, String> getLabels() {
            return labels;
        }

        public void setLabels(Map<String, String> labels) {
            this.labels = labels;
        }
    }

    @Test
    void dumpSkipsNullAndEmptyProperties() {
        Bean bean = new Bean();
        bean.setName("foo");

        assertThat(YamlHelper.yaml().dumpAsMap(bean)).isEqualTo("name: foo\n");
        assertThat(YamlHelper.yaml(YamlHelperTest.class.getClassLoader()).dumpAsMap(bean)).isEqualTo("name: foo\n");
    }

    @Test
    void dumpUsesTheDefaultStyle() {
        Map<String, Object> map = new LinkedHashMap<>();
        map.put("name", "foo");
        map.put("tags", List.of("a", "b"));
        map.put("nested", Map.of("key", "value"));

        // the default flow style is AUTO: a collection of scalars only is written in flow style
        assertThat(YamlHelper.yaml().dump(map)).isEqualTo("""
                name: foo
                tags: [a, b]
                nested: {key: value}
                """);
    }

    @Test
    void loadReadsBack() {
        Bean bean = YamlHelper.yaml(YamlHelperTest.class.getClassLoader()).loadAs("""
                name: foo
                tags:
                  - a
                unknown: skipped
                """, Bean.class);

        assertThat(bean.getName()).isEqualTo("foo");
        assertThat(bean.getTags()).containsExactly("a");
    }
}
