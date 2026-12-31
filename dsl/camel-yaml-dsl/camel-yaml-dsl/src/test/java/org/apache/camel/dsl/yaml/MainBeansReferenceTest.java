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
package org.apache.camel.dsl.yaml;

import org.apache.camel.RuntimeCamelException;
import org.apache.camel.dsl.yaml.support.model.MyBean;
import org.apache.camel.dsl.yaml.support.model.MyFooBar;
import org.apache.camel.dsl.yaml.support.model.MyOuterBean;
import org.apache.camel.main.Main;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * A bean in a YAML file can use a bean that is created after the YAML files are pre-parsed, such as from
 * <tt>camel.beans</tt> in the properties (CAMEL-29071).
 */
class MainBeansReferenceTest {

    private static final String FOO_BAR = "#class:" + MyFooBar.class.getName();

    @Test
    void beanFromProperties() throws Exception {
        Main main = new Main();
        try {
            main.addInitialProperty("camel.beans.late", FOO_BAR);
            main.addInitialProperty("camel.beans.late.foo", "from-properties");
            main.configure().withRoutesIncludePattern("beans-reference/late.yaml");
            main.start();

            assertLateBean(main, "from-properties");
        } finally {
            main.stop();
        }
    }

    @Test
    void beanFromAnotherFile() throws Exception {
        Main main = new Main();
        try {
            main.configure().withRoutesIncludePattern("beans-reference/late.yaml,beans-reference/other.yaml");
            main.start();

            assertLateBean(main, "from-other-file");
        } finally {
            main.stop();
        }
    }

    @Test
    void beansThatWaitForEachOtherInTwoFiles() throws Exception {
        // the first file is loaded first, and its bean needs the one of the second file, which waits for the properties
        for (String files : new String[] {
                "beans-reference/outer.yaml,beans-reference/late.yaml",
                "beans-reference/late.yaml,beans-reference/outer.yaml" }) {
            Main main = new Main();
            try {
                main.addInitialProperty("camel.beans.late", FOO_BAR);
                main.addInitialProperty("camel.beans.late.foo", "from-properties");
                main.configure().withRoutesIncludePattern(files);
                main.start();

                assertLateBean(main, "from-properties");
                Object outer = main.getCamelContext().getRegistry().lookupByName("outer");
                assertThat(outer).as(files).isInstanceOf(MyOuterBean.class);
                // it has the bean of the registry, so that one was created once
                assertThat(((MyOuterBean) outer).getBean()).as(files)
                        .isSameAs(main.getCamelContext().getRegistry().lookupByName("first"));
            } finally {
                main.stop();
            }
        }
    }

    @Test
    void beanThatDoesNotExistFailsWithTheResourceAndTheBean() {
        Main main = new Main();
        try {
            main.configure().withRoutesIncludePattern("beans-reference/late.yaml");

            assertThatThrownBy(main::start)
                    .isInstanceOf(RuntimeCamelException.class)
                    .hasStackTraceContaining("Error pre-parsing resource: classpath:beans-reference/late.yaml")
                    .hasStackTraceContaining("Error creating bean: first of type: #class:" + MyBean.class.getName())
                    .hasStackTraceContaining("No bean could be found in the registry for: late");
        } finally {
            main.stop();
        }
    }

    private static void assertLateBean(Main main, String foo) throws Exception {
        MyBean first = main.getCamelContext().getRegistry().lookupByNameAndType("first", MyBean.class);
        assertThat(first).isNotNull();
        assertThat(first.getNested().getFoo()).isEqualTo(foo);
        assertThat(main.getCamelTemplate().requestBody("direct:late", null, String.class)).isEqualTo(foo);
    }
}
