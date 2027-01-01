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

import java.io.File;
import java.util.List;
import java.util.Map;
import java.util.Properties;

import org.apache.camel.dsl.yaml.support.YamlTestSupport;
import org.apache.camel.dsl.yaml.support.model.MyBean;
import org.apache.camel.dsl.yaml.support.model.MyBeanBuilder;
import org.apache.camel.dsl.yaml.support.model.MyBuiltBean;
import org.apache.camel.dsl.yaml.support.model.MyCtrBean;
import org.apache.camel.dsl.yaml.support.model.MyDestroyBean;
import org.apache.camel.dsl.yaml.support.model.MyFacBean;
import org.apache.camel.dsl.yaml.support.model.MyFacHelper;
import org.apache.camel.dsl.yaml.support.model.MyFacInstanceHelper;
import org.apache.camel.spi.Resource;
import org.apache.camel.support.KeyValueIdempotentRepository;
import org.apache.camel.support.MemoryKeyValueRepository;
import org.apache.camel.support.PluginHelper;
import org.apache.camel.support.ResourceHelper;
import org.apache.camel.support.processor.idempotent.FileIdempotentRepository;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.api.Assertions.assertThrows;

class BeansTest extends YamlTestSupport {

    @Test
    void beans() throws Exception {
        loadRoutes("""
                    - beans:
                      - name: myNested
                        type: %s
                        properties:
                          field1: 'f1'
                          field2: 'f2'
                          nested:
                            foo: 'nf1'
                            bar: 'nf2'
                      - name: myProps
                        type: %s
                        properties:
                          field1: 'f1_p'
                          field2: 'f2_p'
                          nested.foo: 'nf1_p'
                          nested.bar: 'nf2_p'
                """.formatted(MyBean.class.getName(), MyBean.class.getName()));

        assertThat(context.getRegistry().lookupByName("myNested")).isInstanceOf(MyBean.class);
        MyBean nested = (MyBean) context.getRegistry().lookupByName("myNested");
        assertThat(nested.getField1()).isEqualTo("f1");
        assertThat(nested.getField2()).isEqualTo("f2");
        assertThat(nested.getNested().getFoo()).isEqualTo("nf1");
        assertThat(nested.getNested().getBar()).isEqualTo("nf2");

        assertThat(context.getRegistry().lookupByName("myProps")).isInstanceOf(MyBean.class);
        MyBean props = (MyBean) context.getRegistry().lookupByName("myProps");
        assertThat(props.getField1()).isEqualTo("f1_p");
        assertThat(props.getField2()).isEqualTo("f2_p");
        assertThat(props.getNested().getFoo()).isEqualTo("nf1_p");
        assertThat(props.getNested().getBar()).isEqualTo("nf2_p");
    }

    @Test
    void beansWithFileName() throws Exception {
        // CAMEL-27112: the file of a file idempotent repository is given as a plain file name
        loadRoutes("""
                    - beans:
                      - name: readFiles
                        type: "#class:%s"
                        properties:
                          fileName: "target/data/read-files.dat"
                """.formatted(FileIdempotentRepository.class.getName()));

        FileIdempotentRepository repo = context.getRegistry().lookupByNameAndType("readFiles", FileIdempotentRepository.class);
        assertThat(repo).isNotNull();
        assertThat(repo.getFileName()).isEqualTo("target/data/read-files.dat");
        assertThat(repo.getFileStore()).isEqualTo(new File("target/data/read-files.dat"));
    }

    @Test
    void beansWithPlaceholders() throws Exception {
        Properties initial = new Properties();
        initial.put("p1", "f1");
        initial.put("p2", "f2");
        initial.put("p3", "f3");
        context.getPropertiesComponent().setInitialProperties(initial);

        loadRoutes("""
                    - beans:
                      - name: myNested
                        type: %s
                        properties:
                          field1: '{{p1}}'
                          nested:
                            foo: '{{p2}}'
                      - name: myProps
                        type: %s
                        properties:
                          nested.foo: '{{p3}}'
                """.formatted(MyBean.class.getName(), MyBean.class.getName()));

        assertThat(context.getRegistry().lookupByName("myNested")).isInstanceOf(MyBean.class);
        MyBean nested = (MyBean) context.getRegistry().lookupByName("myNested");
        assertThat(nested.getField1()).isEqualTo("f1");
        assertThat(nested.getNested().getFoo()).isEqualTo("f2");

        assertThat(context.getRegistry().lookupByName("myProps")).isInstanceOf(MyBean.class);
        MyBean props = (MyBean) context.getRegistry().lookupByName("myProps");
        assertThat(props.getNested().getFoo()).isEqualTo("f3");
    }

    @Test
    void beansWithConstructor() throws Exception {
        loadRoutes("""
                    - beans:
                      - name: myCtr
                        type: %s
                        constructors:
                          0: 'f1'
                          1: 'f2'
                        properties:
                          age: 42
                """.formatted(MyCtrBean.class.getName()));

        assertThat(context.getRegistry().lookupByName("myCtr")).isInstanceOf(MyCtrBean.class);
        MyCtrBean ctr = (MyCtrBean) context.getRegistry().lookupByName("myCtr");
        assertThat(ctr.getField1()).isEqualTo("f1");
        assertThat(ctr.getField2()).isEqualTo("f2");
        assertThat(ctr.getAge()).isEqualTo(42);
    }

    @Test
    void beansWithConstructorSorted() throws Exception {
        loadRoutes("""
                    - beans:
                      - name: myCtr
                        type: %s
                        constructors:
                          1: 'f2'
                          0: 'f1'
                        properties:
                          age: 43
                """.formatted(MyCtrBean.class.getName()));

        assertThat(context.getRegistry().lookupByName("myCtr")).isInstanceOf(MyCtrBean.class);
        MyCtrBean ctr = (MyCtrBean) context.getRegistry().lookupByName("myCtr");
        assertThat(ctr.getField1()).isEqualTo("f1");
        assertThat(ctr.getField2()).isEqualTo("f2");
        assertThat(ctr.getAge()).isEqualTo(43);
    }

    @Test
    void beansWithFactory() throws Exception {
        loadRoutes("""
                    - beans:
                      - name: myFac
                        type: %s
                        factoryMethod: createBean
                        constructors:
                          0: 'fac1'
                          1: 'fac2'
                        properties:
                          age: 43
                """.formatted(MyFacBean.class.getName()));

        assertThat(context.getRegistry().lookupByName("myFac")).isInstanceOf(MyFacBean.class);
        MyFacBean fac = (MyFacBean) context.getRegistry().lookupByName("myFac");
        assertThat(fac.getField1()).isEqualTo("fac1");
        assertThat(fac.getField2()).isEqualTo("fac2");
        assertThat(fac.getAge()).isEqualTo(43);
    }

    @Test
    void beansWithFactoryHelper() throws Exception {
        loadRoutes("""
                    - beans:
                      - name: myFac
                        type: %s
                        factoryBean: %s
                        factoryMethod: createBean
                        constructors:
                          0: 'fac1'
                          1: 'fac2'
                        properties:
                          age: 43
                """.formatted(MyFacBean.class.getName(), MyFacHelper.class.getName()));

        assertThat(context.getRegistry().lookupByName("myFac")).isInstanceOf(MyFacBean.class);
        MyFacBean fac = (MyFacBean) context.getRegistry().lookupByName("myFac");
        assertThat(fac.getField1()).isEqualTo("fac1");
        assertThat(fac.getField2()).isEqualTo("fac2");
        assertThat(fac.getAge()).isEqualTo(43);
    }

    @Test
    void beansWithFactoryBeanInstance() throws Exception {
        // the factory bean is a bean in the registry, and its factory methods are instance methods
        loadRoutes("""
                    - beans:
                      - name: myHelper
                        type: %s
                        properties:
                          prefix: 'x-'
                      - name: myFac
                        type: %s
                        factoryBean: myHelper
                        factoryMethod: createBean
                        constructors:
                          0: 'fac1'
                          1: 'fac2'
                        properties:
                          age: 43
                      - name: myDefault
                        type: %s
                        factoryBean: myHelper
                        factoryMethod: createDefault
                """.formatted(MyFacInstanceHelper.class.getName(), MyFacBean.class.getName(), MyFacBean.class.getName()));

        MyFacBean fac = context.getRegistry().lookupByNameAndType("myFac", MyFacBean.class);
        assertThat(fac.getField1()).isEqualTo("x-fac1");
        assertThat(fac.getField2()).isEqualTo("x-fac2");
        assertThat(fac.getAge()).isEqualTo(43);

        MyFacBean def = context.getRegistry().lookupByNameAndType("myDefault", MyFacBean.class);
        assertThat(def.getField1()).isEqualTo("x-default1");
        assertThat(def.getField2()).isEqualTo("x-default2");
    }

    @Test
    void beansWithConstructorReference() throws Exception {
        // the example of the 4.23 upgrade guide: a constructor argument refers to another bean with #name
        loadRoutes("""
                    - beans:
                      - name: kvStore
                        type: org.apache.camel.support.MemoryKeyValueRepository
                      - name: myRepo
                        type: org.apache.camel.support.KeyValueIdempotentRepository
                        constructors:
                          0: '#kvStore'
                      - name: myRepo2
                        type: org.apache.camel.support.KeyValueIdempotentRepository
                        constructors:
                          0: '#bean:kvStore'
                """);

        Object kvStore = context.getRegistry().lookupByName("kvStore");
        assertThat(kvStore).isInstanceOf(MemoryKeyValueRepository.class);
        assertThat(context.getRegistry().lookupByNameAndType("myRepo", KeyValueIdempotentRepository.class).getRepository())
                .isSameAs(kvStore);
        assertThat(context.getRegistry().lookupByNameAndType("myRepo2", KeyValueIdempotentRepository.class).getRepository())
                .isSameAs(kvStore);
    }

    @Test
    void beansWithInitDestroy() throws Exception {
        loadRoutes("""
                    - beans:
                      - name: myBean
                        type: %s
                        initMethod: initMe
                        destroyMethod: destroyMe
                        constructors:
                          0: 'fac1'
                          1: 'fac2'
                        properties:
                          age: 43
                """.formatted(MyDestroyBean.class.getName()));

        assertThat(MyDestroyBean.initCalled.get()).isTrue();
        assertThat(MyDestroyBean.destroyCalled.get()).isFalse();

        assertThat(context.getRegistry().lookupByName("myBean")).isInstanceOf(MyDestroyBean.class);
        MyDestroyBean bean = (MyDestroyBean) context.getRegistry().lookupByName("myBean");
        assertThat(bean.getField1()).isEqualTo("fac1");
        assertThat(bean.getField2()).isEqualTo("fac2");
        assertThat(bean.getAge()).isEqualTo(43);

        context.stop();

        assertThat(MyDestroyBean.initCalled.get()).isTrue();
        assertThat(MyDestroyBean.destroyCalled.get()).isTrue();
    }

    @Test
    void beansWithScript() throws Exception {
        loadRoutes("""
                    - beans:
                      - name: myBean
                        type: %s
                        scriptLanguage: groovy
                        script: "var b = new %s(); b.field1 = 'script1'; b.field2 = 'script2'; return b"
                """.formatted(MyBean.class.getName(), MyBean.class.getName()));

        assertThat(context.getRegistry().lookupByName("myBean")).isInstanceOf(MyBean.class);
        MyBean bean = (MyBean) context.getRegistry().lookupByName("myBean");
        assertThat(bean.getField1()).isEqualTo("script1");
        assertThat(bean.getField2()).isEqualTo("script2");
    }

    @Test
    void beansWithScriptWithoutType() throws Exception {
        loadRoutes("""
                    - beans:
                      - name: myBean
                        scriptLanguage: groovy
                        script: "var b = new %s(); b.field1 = 'script1'; b.field2 = 'script2'; return b"
                """.formatted(MyBean.class.getName()));

        assertThat(context.getRegistry().lookupByName("myBean")).isInstanceOf(MyBean.class);
        MyBean bean = (MyBean) context.getRegistry().lookupByName("myBean");
        assertThat(bean.getField1()).isEqualTo("script1");
        assertThat(bean.getField2()).isEqualTo("script2");
    }

    @Test
    void beansWithScriptPropertyPlaceholderDefault() throws Exception {
        context.getPropertiesComponent().addInitialProperty("cheese", "gauda");
        context.getPropertiesComponent().addInitialProperty("cake", "strawberry");
        loadRoutes("""
                    - beans:
                      - name: myBean
                        type: %s
                        scriptLanguage: groovy
                        script: "var b = new %s(); b.field1 = '{{cheese}}'; b.field2 = '{{cake}}'; return b"
                """.formatted(MyBean.class.getName(), MyBean.class.getName()));

        assertThat(context.getRegistry().lookupByName("myBean")).isInstanceOf(MyBean.class);
        MyBean bean = (MyBean) context.getRegistry().lookupByName("myBean");
        assertThat(bean.getField1()).isEqualTo("gauda");
        assertThat(bean.getField2()).isEqualTo("strawberry");
    }

    @Test
    void beansWithScriptPropertyPlaceholderTrue() throws Exception {
        context.getPropertiesComponent().addInitialProperty("cheese", "gauda");
        context.getPropertiesComponent().addInitialProperty("cake", "strawberry");
        loadRoutes("""
                    - beans:
                      - name: myBean
                        type: %s
                        scriptLanguage: groovy
                        scriptPropertyPlaceholders: true
                        script: "var b = new %s(); b.field1 = '{{cheese}}'; b.field2 = '{{cake}}'; return b"
                """.formatted(MyBean.class.getName(), MyBean.class.getName()));

        assertThat(context.getRegistry().lookupByName("myBean")).isInstanceOf(MyBean.class);
        MyBean bean = (MyBean) context.getRegistry().lookupByName("myBean");
        assertThat(bean.getField1()).isEqualTo("gauda");
        assertThat(bean.getField2()).isEqualTo("strawberry");
    }

    @Test
    void beansWithScriptPropertyPlaceholderFalse() throws Exception {
        context.getPropertiesComponent().addInitialProperty("cheese", "gauda");
        context.getPropertiesComponent().addInitialProperty("cake", "strawberry");
        loadRoutes("""
                    - beans:
                      - name: myBean
                        type: %s
                        scriptLanguage: groovy
                        scriptPropertyPlaceholders: false
                        script: "var b = new %s(); b.field1 = '{{cheese}}'; b.field2 = '{{cake}}'; return b"
                """.formatted(MyBean.class.getName(), MyBean.class.getName()));

        assertThat(context.getRegistry().lookupByName("myBean")).isInstanceOf(MyBean.class);
        MyBean bean = (MyBean) context.getRegistry().lookupByName("myBean");
        assertThat(bean.getField1()).isEqualTo("{{cheese}}");
        assertThat(bean.getField2()).isEqualTo("{{cake}}");
    }

    @Test
    void beansWithBuilderClass() throws Exception {
        loadRoutes("""
                    - beans:
                      - name: myBean
                        type: %s
                        builderClass: %s
                        builderMethod: createTheBean
                        properties:
                          field1: builder1
                          field2: builder2
                """.formatted(MyBean.class.getName(), MyBeanBuilder.class.getName()));

        assertThat(context.getRegistry().lookupByName("myBean")).isInstanceOf(MyBean.class);
        MyBean bean = (MyBean) context.getRegistry().lookupByName("myBean");
        assertThat(bean.getField1()).isEqualTo("builder1");
        assertThat(bean.getField2()).isEqualTo("builder2");
    }

    @Test
    void beansWithInferredBuilder() throws Exception {
        loadRoutes("""
                    - beans:
                      - name: chatModel
                        type: %s
                        properties:
                          baseUrl: http://localhost:11434
                          modelName: qwen2.5
                          timeout: 2m
                          label: support
                """.formatted(MyBuiltBean.class.getName()));

        assertThat(context.getRegistry().lookupByName("chatModel")).isInstanceOf(MyBuiltBean.class);
        MyBuiltBean bean = (MyBuiltBean) context.getRegistry().lookupByName("chatModel");
        assertThat(bean.getBaseUrl()).isEqualTo("http://localhost:11434");
        assertThat(bean.getModelName()).isEqualTo("qwen2.5");
        assertThat(bean.getTimeout()).isEqualTo(java.time.Duration.ofMinutes(2));
        assertThat(bean.getLabel()).isEqualTo("support");
    }

    @Test
    void beansWithInferredBuilderAndUnknownPropertyFailsWithThePropertyName() {
        Exception e = assertThrows(Exception.class, () -> loadRoutes("""
                    - beans:
                      - name: chatModel
                        type: %s
                        properties:
                          model: qwen2.5
                """.formatted(MyBuiltBean.class.getName())));

        String msg = messages(e);
        assertThat(msg.contains("model=qwen2.5")).isTrue();
        assertThat(msg.contains("The bean is created through its builder " + MyBuiltBean.Builder.class.getName()
                                + ", which accepts: baseUrl, "))
                .isTrue();
        assertThat(msg.contains("modelName, timeout; the created bean accepts: label")).isTrue();
    }

    @Test
    void beansAreCreatedAgainWhenTheFileIsCorrected() throws Exception {
        MemoryKeyValueRepository store = new MemoryKeyValueRepository();
        context.getRegistry().bind("store", store);
        String yaml = """
                    - beans:
                      - name: myBean
                        type: %s
                        properties:
                          field1: %s
                      - name: myRepo
                        type: org.apache.camel.support.KeyValueIdempotentRepository
                        constructors:
                          0: '#bean:%s'
                """;

        Resource wrong = ResourceHelper.fromString("reload.yaml", yaml.formatted(MyBean.class.getName(), "one", "typo"));
        Exception e = assertThrows(Exception.class,
                () -> PluginHelper.getRoutesLoader(context).updateRoutes(List.of(wrong)));
        assertThat(messages(e)).contains("Error pre-parsing resource: reload.yaml", "Error creating bean: myRepo",
                "No bean could be found in the registry for: typo");

        Resource corrected
                = ResourceHelper.fromString("reload.yaml", yaml.formatted(MyBean.class.getName(), "two", "store"));
        PluginHelper.getRoutesLoader(context).updateRoutes(List.of(corrected));

        assertThat(context.getRegistry().lookupByNameAndType("myRepo", KeyValueIdempotentRepository.class).getRepository())
                .isSameAs(store);
        assertThat(context.getRegistry().lookupByNameAndType("myBean", MyBean.class).getField1()).isEqualTo("two");
    }

    @Test
    void beansClassNotFoundInWrongPackageSaysDidYouMean() {
        Exception e = assertThrows(Exception.class, () -> loadRoutes("""
                    - beans:
                      - name: myAgg
                        type: com.foo.UseLatestAggregationStrategy
                """));

        String msg = messages(e);
        assertThat(msg.contains("Error creating bean: myAgg of type: #class:com.foo.UseLatestAggregationStrategy")).isTrue();
        assertThat(msg.contains("class com.foo.UseLatestAggregationStrategy was not found")).isTrue();
        assertThat(msg.contains(
                "did you mean org.apache.camel.processor.aggregate.UseLatestAggregationStrategy (org.apache.camel.AggregationStrategy)?"))
                .isTrue();
        assertThat(msg.contains("write: type: org.apache.camel.processor.aggregate.UseLatestAggregationStrategy")).isTrue();
    }

    @Test
    void beansClassNotFoundWithoutPackageSaysDidYouMean() {
        Exception e = assertThrows(Exception.class, () -> loadRoutes("""
                    - beans:
                      - name: myRepo
                        type: MemoryAggregationRepository
                """));

        String msg = messages(e);
        assertThat(msg.contains("class MemoryAggregationRepository was not found")).isTrue();
        assertThat(msg.contains(
                "did you mean org.apache.camel.processor.aggregate.MemoryAggregationRepository (org.apache.camel.spi.AggregationRepository)?"))
                .isTrue();
    }

    @Test
    void beansClassNotFoundThatIsNotABuiltInBeanKeepsTheGenericHint() {
        Exception e = assertThrows(Exception.class, () -> loadRoutes("""
                    - beans:
                      - name: myBean
                        type: com.foo.MyBean
                """));

        String msg = messages(e);
        assertThat(msg.contains(
                "class com.foo.MyBean was not found (check the package name; a class from another library needs its dependency added)"))
                .isTrue();
        assertThat(msg.contains("did you mean")).isFalse();
    }

    // CAMEL-24704: beans keyed by the bean name, as most other formats write them, fail with the list form to write
    // instead of "Node type map is invalid, expected array" / "Unsupported field: myProcessor"

    @Test
    void beansAsMapSaysBeansIsAList() {
        Exception e = assertThrows(Exception.class, () -> loadRoutesNoValidate("""
                    - beans:
                        myProcessor:
                          type: %s
                """.formatted(MyBean.class.getName())));

        assertThat(messages(e)).contains("beans is a list: each bean starts with \"- \": - name: myProcessor");
    }

    @Test
    void beansListWithoutDashSaysBeansIsAList() {
        // the "- " was forgotten: the bean reads as a map whose first key is name, so the hint uses its value
        Exception e = assertThrows(Exception.class, () -> loadRoutesNoValidate("""
                    - beans:
                        name: myProcessor
                        type: %s
                """.formatted(MyBean.class.getName())));

        assertThat(messages(e)).contains("beans is a list: each bean starts with \"- \": - name: myProcessor");
    }

    @Test
    void beanItemKeyedByNameSaysNameIsAProperty() {
        Exception e = assertThrows(Exception.class, () -> loadRoutesNoValidate("""
                    - beans:
                      - name: first
                        type: %s
                      - myProcessor:
                          type: %s
                """.formatted(MyBean.class.getName(), MyBean.class.getName())));

        assertThat(messages(e))
                .contains("a bean item is written as - name: myProcessor")
                .contains("(the name is a property, not the key)");
    }

    @Test
    void beanItemWithOnlyPropertiesIsNotReadAsKeyedByName() {
        // properties: is a map property of the bean, not its name: the error is the missing name
        Exception e = assertThrows(Exception.class, () -> loadRoutesNoValidate("""
                    - beans:
                      - properties:
                          field1: f1
                """));

        assertThat(messages(e)).contains("The bean name must be set").doesNotContain("a bean item is written as");
    }

    @Test
    void routeTemplateBeansAsMapSaysBeansIsAList() {
        Exception e = assertThrows(Exception.class, () -> loadRoutesNoValidate("""
                    - routeTemplate:
                        id: myTemplate
                        beans:
                          myProcessor:
                            type: %s
                        from:
                          uri: "direct:{{directName}}"
                          steps:
                            - to: "mock:result"
                """.formatted(MyBean.class.getName())));

        assertThat(messages(e)).contains("beans is a list: each bean starts with \"- \": - name: myProcessor");
    }

    @Test
    void templatedRouteBeanItemKeyedByNameSaysNameIsAProperty() {
        Exception e = assertThrows(Exception.class, () -> loadRoutesNoValidate("""
                    - templatedRoute:
                        routeTemplateRef: myTemplate
                        beans:
                          - myProcessor:
                              type: %s
                """.formatted(MyBean.class.getName())));

        assertThat(messages(e)).contains("a bean item is written as - name: myProcessor");
    }

    @Test
    void beansWithDashedMapKeysAndProperties() throws Exception {
        loadRoutes("""
                    - beans:
                      - name: myMapBean
                        type: %s
                        properties:
                          args[x-message-ttl]: 60000
                          my-args[my-key]: value
                          items[0]: one
                          items[1]: two
                          env[java.naming.provider.url]: tcp://localhost:61616
                          env[java.naming.factory.initial]: com.acme.InitialContextFactory
                """.formatted(MyMapBean.class.getName()));

        MyMapBean bean = context.getRegistry().lookupByNameAndType("myMapBean", MyMapBean.class);
        assertThat(bean).isNotNull();
        assertThat(bean.getArgs()).containsEntry("x-message-ttl", "60000");
        assertThat(bean.getMyArgs()).containsEntry("my-key", "value");
        assertThat(bean.getItems()).containsExactly("one", "two");
        assertThat(bean.getEnv())
                .containsEntry("java.naming.provider.url", "tcp://localhost:61616")
                .containsEntry("java.naming.factory.initial", "com.acme.InitialContextFactory");
    }

    @Test
    void beansWithSequencePropertySuggestsIndexedOrMapKey() {
        Exception e = assertThrows(Exception.class, () -> loadRoutesNoValidate("""
                    - beans:
                      - name: myMapBean
                        type: %s
                        properties:
                          args:
                            - one
                            - two
                """.formatted(MyMapBean.class.getName())));

        assertThat(messages(e))
                .contains("Unsupported type: SEQUENCE for property 'args'")
                .contains("args[0]: value")
                .contains("args[key]: value");
    }

    @Test
    void beansWithNestedSequencePropertySuggestsIndexedOrMapKey() {
        Exception e = assertThrows(Exception.class, () -> loadRoutesNoValidate("""
                    - beans:
                      - name: myBean
                        type: %s
                        properties:
                          nested:
                            items:
                              - one
                              - two
                """.formatted(MyBean.class.getName())));

        assertThat(messages(e))
                .contains("Unsupported type: SEQUENCE for property 'items'")
                .contains("items[0]: value")
                .contains("items[key]: value");
    }

    public static class MyMapBean {
        private Map<String, Object> args;
        private Map<String, Object> myArgs;
        private List<String> items;
        private Properties env;

        public Map<String, Object> getArgs() {
            return args;
        }

        public void setArgs(Map<String, Object> args) {
            this.args = args;
        }

        public Map<String, Object> getMyArgs() {
            return myArgs;
        }

        public void setMyArgs(Map<String, Object> myArgs) {
            this.myArgs = myArgs;
        }

        public List<String> getItems() {
            return items;
        }

        public void setItems(List<String> items) {
            this.items = items;
        }

        public Properties getEnv() {
            return env;
        }

        public void setEnv(Properties env) {
            this.env = env;
        }
    }

    private static String messages(Throwable e) {
        StringBuilder sb = new StringBuilder();
        for (Throwable t = e; t != null; t = t.getCause()) {
            sb.append(t.getMessage()).append('\n');
        }
        return sb.toString();
    }
}
