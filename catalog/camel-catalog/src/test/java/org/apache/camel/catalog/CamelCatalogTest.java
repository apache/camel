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

import java.io.FileInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.lang.reflect.Field;
import java.nio.charset.StandardCharsets;
import java.util.Collection;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;
import java.util.TreeSet;
import java.util.stream.Collectors;
import java.util.stream.Stream;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.apache.camel.Exchange;
import org.apache.camel.spi.CircuitBreakerConstants;
import org.apache.camel.spi.Metadata;
import org.apache.camel.tooling.model.ApiReferenceModel;
import org.apache.camel.tooling.model.ArtifactModel;
import org.apache.camel.tooling.model.ComponentModel;
import org.apache.camel.tooling.model.DataFormatModel;
import org.apache.camel.tooling.model.EipModel;
import org.apache.camel.tooling.model.JsonMapper;
import org.apache.camel.tooling.model.Kind;
import org.apache.camel.tooling.model.LanguageModel;
import org.apache.camel.tooling.model.PojoBeanModel;
import org.apache.camel.tooling.model.ReleaseModel;
import org.apache.camel.tooling.model.SecurityAdvisoryModel;
import org.apache.camel.tooling.model.UpgradeGuideEntryModel;
import org.apache.camel.util.json.JsonObject;
import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.MethodSource;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import static org.apache.camel.catalog.impl.CatalogHelper.loadText;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

public class CamelCatalogTest {

    static CamelCatalog catalog;

    private static final Logger LOG = LoggerFactory.getLogger(CamelCatalogTest.class);

    private static Stream<Arguments> properties() {
        return Stream.of(
                Arguments.of("netty-http:http://localhost:8080/foo/bar?disconnect=true&keepAlive=false", "localhost", "8080"),
                Arguments.of("netty-http:http://{{myhost}}:{{myport}}/foo/bar?disconnect=true&keepAlive=false", "{{myhost}}",
                        "{{myport}}"),
                Arguments.of("netty-http:http://localhost:8080/foo/bar?disconnect=true&keepAlive=false", "localhost", "8080"));
    }

    @BeforeAll
    public static void createCamelCatalog() {
        catalog = new DefaultCamelCatalog();
    }

    @Test
    public void testGetVersion() {
        String version = catalog.getCatalogVersion();
        assertNotNull(version);

        String loaded = catalog.getLoadedVersion();
        assertNotNull(loaded);
        assertEquals(version, loaded);
    }

    @Test
    public void testLoadVersion() {
        boolean result = catalog.loadVersion("1.0");
        assertFalse(result);

        String version = catalog.getCatalogVersion();
        result = catalog.loadVersion(version);
        assertTrue(result);
    }

    @Test
    public void testFindComponentNames() {
        List<String> names = catalog.findComponentNames();
        assertNotNull(names);
        assertTrue(names.contains("file"));
        assertTrue(names.contains("log"));
        assertTrue(names.contains("docker"));
        assertTrue(names.contains("jms"));
        assertTrue(names.contains("activemq"));
        assertTrue(names.contains("zookeeper-master"));
    }

    @Test
    public void testFindOtherNames() {
        List<String> names = catalog.findOtherNames();

        assertTrue(names.contains("test-spring-junit6"));

        assertFalse(names.contains("http-common"));
        assertFalse(names.contains("kura"));
        assertFalse(names.contains("core-osgi"));
        assertFalse(names.contains("file"));
        assertFalse(names.contains("ftp"));
        assertFalse(names.contains("jetty"));
    }

    @Test
    public void testSemanticExpertArtifacts() {
        assertEquals("camel-semantic-typesafe-ai", catalog.otherModel("semantic-typesafe-ai").getArtifactId());
        assertEquals("camel-semantic-wolf-defender", catalog.otherModel("semantic-wolf-defender").getArtifactId());
        assertEquals("camel-typesafe-ai", catalog.componentModel("typesafe-ai").getArtifactId());
        assertFalse(catalog.findOtherNames().contains("wolf-defender"));
    }

    @Test
    public void testFindDataFormatNames() {
        List<String> names = catalog.findDataFormatNames();
        assertNotNull(names);
        assertTrue(names.contains("bindyCsv"));
        assertTrue(names.contains("hl7"));
        assertTrue(names.contains("jaxb"));
        assertTrue(names.contains("syslog"));
        assertTrue(names.contains("asn1"));
        assertTrue(names.contains("zipFile"));
    }

    @Test
    public void testFindLanguageNames() {
        List<String> names = catalog.findLanguageNames();

        assertTrue(names.contains("simple"));
        assertTrue(names.contains("groovy"));
        assertTrue(names.contains("mvel"));
        assertTrue(names.contains("bean"));
        assertTrue(names.contains("file"));
        assertTrue(names.contains("xtokenize"));
        assertTrue(names.contains("hl7terser"));
    }

    @Test
    public void testTypeSafeAiUsesGenericLanguageModel() {
        assertTrue(catalog.findLanguageNames().contains("typesafe-ai"));
        LanguageModel model = catalog.languageModel("typesafe-ai");
        assertNotNull(model);
        assertEquals("camel-typesafe-ai", model.getArtifactId());
        assertEquals("language", model.getModelName());
        assertEquals("org.apache.camel.model.language.LanguageExpression", model.getModelJavaType());
        assertTrue(catalog.validateLanguageExpression(null, "typesafe-ai", "Refund requested?").isSuccess());
        assertTrue(catalog.validateLanguagePredicate(null, "typesafe-ai", "Refund requested?").isSuccess());
        assertFalse(catalog.validateLanguagePredicate(null, "typesafe-ai", " ").isSuccess());
    }

    @Test
    public void testFindTransformerNames() {
        List<String> names = catalog.findTransformerNames();

        assertTrue(names.contains("application-cloudevents+json"));
        assertTrue(names.contains("application-x-java-object"));
        assertTrue(names.contains("aws-cloudtrail-application-cloudevents"));
        assertTrue(names.contains("azure-storage-queue-application-cloudevents"));
        assertTrue(names.contains("http-application-cloudevents"));
    }

    @Test
    public void testFindDevConsoleNames() {
        List<String> names = catalog.findDevConsoleNames();

        assertTrue(names.contains("aws2-s3"));
        assertTrue(names.contains("aws-secrets"));
        assertTrue(names.contains("gc"));
        assertTrue(names.contains("inflight"));
        assertTrue(names.contains("platform-http"));
        assertTrue(names.contains("variables"));
    }

    @Test
    public void testFindModelNames() {
        List<String> names = catalog.findModelNames();
        assertNotNull(names);
        assertTrue(names.contains("from"));
        assertTrue(names.contains("to"));
        assertTrue(names.contains("recipientList"));
        assertTrue(names.contains("aggregate"));
        assertTrue(names.contains("split"));
        assertTrue(names.contains("loadBalance"));
        assertTrue(names.contains("circuitBreaker"));
        assertTrue(names.contains("saga"));
    }

    @Test
    public void testComponentAliases() {
        // aliases declared via @Metadata on the endpoint class end up in the component model
        ComponentModel mail = catalog.componentModel("imap");
        assertNotNull(mail);
        assertTrue(mail.getAliases().contains("mail"));
        assertTrue(mail.getAliases().contains("email"));
        assertTrue(catalog.componentModel("activemq").getAliases().contains("amq"));
    }

    @Test
    public void testComponentInternal() {
        // internal: stays inside the CamelContext, set with @UriEndpoint(internal = true)
        assertTrue(catalog.componentModel("direct").isInternal());
        assertTrue(catalog.componentModel("log").isInternal());
        assertTrue(catalog.componentModel("disruptor-vm").isInternal());
        assertFalse(catalog.componentModel("kafka").isInternal());
        // not remote, but not internal either: exec runs a process, dataset-test polls the endpoint in its URI
        for (String name : List.of("exec", "dataset-test")) {
            assertFalse(catalog.componentModel(name).isRemote(), name);
            assertFalse(catalog.componentModel(name).isInternal(), name);
        }
    }

    @Test
    public void testSuggestComponentNames() {
        // exact scheme first, then words of the title or scheme
        assertEquals(List.of("aws2-s3", "aws2-s3-vectors"), catalog.suggestComponentNames("s3", 0));
        assertEquals(List.of("aws2-sqs"), catalog.suggestComponentNames("sqs", 0));
        assertEquals(List.of("paho-mqtt5", "vertx-mqtt"), catalog.suggestComponentNames("mqtt", 0));
        assertEquals(List.of("spring-rabbitmq"), catalog.suggestComponentNames("rabbitmq", 0));
        assertEquals(List.of("google-pubsub"), catalog.suggestComponentNames("pubsub", 0));
        assertEquals(List.of("azure-servicebus"), catalog.suggestComponentNames("servicebus", 0));
        assertEquals(List.of("azure-servicebus"), catalog.suggestComponentNames("Service-Bus", 0));
        assertEquals(List.of("kafka", "aws2-msk", "kafka-share"), catalog.suggestComponentNames("kafka", 0));
        // aliases rank right after the exact scheme, substring matches last
        assertEquals(List.of("activemq", "activemq6", "amqp"), catalog.suggestComponentNames("amq", 0));
        assertEquals(List.of("paho-mqtt5"), catalog.suggestComponentNames("paho-mqtt", 0));
        assertTrue(catalog.suggestComponentNames("xyzq", 0).isEmpty());
        assertTrue(catalog.suggestComponentNames("", 5).isEmpty());
        assertTrue(catalog.suggestComponentNames(null, 5).isEmpty());
        // max caps the result
        List<String> aws = catalog.suggestComponentNames("aws", 0);
        assertTrue(aws.size() > 5, "aws should match many components, was: " + aws);
        assertEquals(aws.subList(0, 5), catalog.suggestComponentNames("aws", 5));
    }

    @Test
    public void testSuggestComponentNamesDedupesAlternativeSchemes() {
        // one implementation under several schemes is suggested once, by the scheme that matched
        assertEquals(List.of("smtp"), catalog.suggestComponentNames("smtp", 0));
        assertEquals(List.of("https"), catalog.suggestComponentNames("https", 0));
        // or by its primary scheme when the match came from an alias
        List<String> mail = catalog.suggestComponentNames("mail", 0);
        assertEquals("imap", mail.get(0), "mail should suggest the mail component first, was: " + mail);
        assertFalse(mail.contains("smtp"), "mail should not repeat the mail component, was: " + mail);
        assertTrue(mail.contains("google-mail"), "mail should also suggest google-mail, was: " + mail);
    }

    @Test
    public void testSuggestDataFormatAndLanguageNames() {
        assertEquals(List.of("snakeYaml"), catalog.suggestDataFormatNames("yaml", 0));
        List<String> json = catalog.suggestDataFormatNames("json", 0);
        assertTrue(json.contains("jackson"), "json should suggest jackson, was: " + json);
        assertTrue(json.contains("gson"), "json should suggest gson, was: " + json);
        assertEquals("jackson", catalog.suggestDataFormatNames("jackson", 0).get(0));

        assertEquals("simple", catalog.suggestLanguageNames("simple", 0).get(0));
        List<String> path = catalog.suggestLanguageNames("path", 0);
        assertTrue(path.contains("xpath"), "path should suggest xpath, was: " + path);
        assertTrue(path.contains("jsonpath"), "path should suggest jsonpath, was: " + path);

        // an EIP by its alias, with dash and case normalization, before the ones that merely contain the term
        assertEquals("multicast", catalog.suggestEipNames("fan-out", 0).get(0));
        assertEquals("multicast", catalog.suggestEipNames("fanOut", 0).get(0));
        assertEquals("idempotentConsumer", catalog.suggestEipNames("dedup", 0).get(0));
        assertEquals("throttle", catalog.suggestEipNames("rate-limit", 0).get(0));
        assertEquals("split", catalog.suggestEipNames("split", 0).get(0));
        assertEquals(List.of("circuitBreaker"), catalog.suggestEipNames("circuit breaker", 1));
        assertTrue(catalog.suggestEipNames("no-such-pattern", 0).isEmpty());
        // chunk is an alias of split, and the title of chunker; text-splitter is an alias of chunker
        assertEquals(List.of("split", "chunker"), catalog.suggestEipNames("chunk", 2));
        assertEquals("chunker", catalog.suggestEipNames("text-splitter", 0).get(0));
        assertEquals("chunker", catalog.suggestEipNames("chunking", 0).get(0));
    }

    @Test
    public void testEipModelAliases() {
        // verify aliases are present in the EIP model
        EipModel multicast = catalog.eipModel("multicast");
        assertNotNull(multicast);
        assertNotNull(multicast.getAliases());
        assertTrue(multicast.getAliases().contains("fan-out"));
        assertTrue(multicast.getAliases().contains("broadcast"));

        EipModel aggregate = catalog.eipModel("aggregate");
        assertNotNull(aggregate);
        assertTrue(aggregate.getAliases().contains("fan-in"));
        assertTrue(aggregate.getAliases().contains("reduce"));

        EipModel choice = catalog.eipModel("choice");
        assertNotNull(choice);
        assertTrue(choice.getAliases().contains("router"));
        assertTrue(choice.getAliases().contains("dispatch"));

        EipModel chunker = catalog.eipModel("chunker");
        assertNotNull(chunker);
        assertEquals("Chunk", chunker.getTitle());
        assertEquals(List.of("chunking", "text-splitter", "document-splitter"), chunker.getAliases());
        // the Split EIP keeps its chunk alias
        assertTrue(catalog.eipModel("split").getAliases().contains("chunk"));
    }

    @Test
    public void testEipExchangePropertiesAreConstantValues() throws Exception {
        // users copy these names into their routes, so they must be the names Camel sets on the exchange
        Map<String, Set<String>> expected = new TreeMap<>();
        for (Class<?> clazz : List.of(Exchange.class, CircuitBreakerConstants.class)) {
            for (Field field : clazz.getFields()) {
                Metadata metadata = field.getAnnotation(Metadata.class);
                if (metadata != null) {
                    for (String label : metadata.label().split(",")) {
                        expected.computeIfAbsent(label, k -> new TreeSet<>()).add((String) field.get(null));
                    }
                }
            }
        }
        // the only labels that are not the name of an EIP, so that a misspelled label fails the test
        expected.remove("");
        expected.remove("consumer");
        assertTrue(expected.get("circuitBreaker").contains("CamelCircuitBreakerState"));

        Map<String, Set<String>> actual = new TreeMap<>();
        for (String name : catalog.findModelNames()) {
            for (EipModel.EipOptionModel property : catalog.eipModel(name).getExchangeProperties()) {
                actual.computeIfAbsent(name, k -> new TreeSet<>()).add(property.getName());
            }
        }
        assertEquals(expected, actual);
    }

    @Test
    public void testFindModelNamesByAlias() {
        // searching by alias should find the EIP
        List<String> names = catalog.findModelNames("fan-out");
        assertTrue(names.contains("multicast"), "fan-out should find multicast");

        names = catalog.findModelNames("fan-in");
        assertTrue(names.contains("aggregate"), "fan-in should find aggregate");

        names = catalog.findModelNames("circuit-breaker");
        assertTrue(names.contains("circuitBreaker"), "circuit-breaker should find circuitBreaker");

        names = catalog.findModelNames("dedup");
        assertTrue(names.contains("idempotentConsumer"), "dedup should find idempotentConsumer");

        names = catalog.findModelNames("text-splitter");
        assertTrue(names.contains("chunker"), "text-splitter should find chunker");
        names = catalog.findModelNames("document-splitter");
        assertTrue(names.contains("chunker"), "document-splitter should find chunker");

        names = catalog.findModelNames("sink");
        assertTrue(names.contains("to"), "sink should find to");
        assertTrue(names.contains("toD"), "sink should find toD");
    }

    @Test
    public void testFindModelNamesByAliasDashNormalized() {
        // fan-out, fanout, fanOut should all match
        List<String> names1 = catalog.findModelNames("fan-out");
        List<String> names2 = catalog.findModelNames("fanout");
        List<String> names3 = catalog.findModelNames("fanOut");
        assertTrue(names1.contains("multicast"));
        assertTrue(names2.contains("multicast"));
        assertTrue(names3.contains("multicast"));

        // circuit-breaker, circuitbreaker, circuitBreaker
        names1 = catalog.findModelNames("circuit-breaker");
        names2 = catalog.findModelNames("circuitbreaker");
        names3 = catalog.findModelNames("circuitBreaker");
        assertTrue(names1.contains("circuitBreaker"));
        assertTrue(names2.contains("circuitBreaker"));
        assertTrue(names3.contains("circuitBreaker"));

        // rate-limit, ratelimit, rateLimit
        names1 = catalog.findModelNames("rate-limit");
        names2 = catalog.findModelNames("ratelimit");
        names3 = catalog.findModelNames("rateLimit");
        assertTrue(names1.contains("throttle"));
        assertTrue(names2.contains("throttle"));
        assertTrue(names3.contains("throttle"));
    }

    @Test
    public void testJsonSchema() {
        String schema = catalog.componentJSonSchema("docker");
        assertNotNull(schema);

        schema = catalog.dataFormatJSonSchema("hl7");
        assertNotNull(schema);

        schema = catalog.languageJSonSchema("groovy");
        assertNotNull(schema);

        schema = catalog.modelJSonSchema("aggregate");
        assertNotNull(schema);

        // lets make it possible to find bean/method using both names
        schema = catalog.modelJSonSchema("method");
        assertNotNull(schema);
        schema = catalog.modelJSonSchema("bean");
        assertNotNull(schema);

        schema = catalog.modelJSonSchema("a2aSubTask");
        assertNotNull(schema);
        assertTrue(schema.contains("\"name\": \"a2aSubTask\""));
        assertTrue(schema.contains("\"failIfNoTaskContext\""));
    }

    @Test
    public void testXmlSchema() {
        String schema = catalog.springSchemaAsXml();
        assertNotNull(schema, "Spring XML Schema");
        assertTrue(schema.contains("targetNamespace=\"http://camel.apache.org/schema/spring\""));
        assertTrue(schema.contains("name=\"a2aSubTask\""));
        assertTrue(schema.contains("name=\"failIfNoTaskContext\""));

        schema = catalog.xmlIoSchemaAsXml();
        assertNotNull(schema, "XML-IO XML Schema");
        assertTrue(schema.contains("targetNamespace=\"http://camel.apache.org/schema/xml-io\""));
        assertTrue(schema.contains("name=\"a2aSubTask\""));
        assertTrue(schema.contains("name=\"failIfNoTaskContext\""));
    }

    @Test
    public void testMain() {
        String schema = catalog.mainJsonSchema();
        assertNotNull(schema);

        var model = catalog.mainModel();
        assertNotNull(model);
    }

    @Test
    public void testJBang() {
        String schema = catalog.jbangJsonSchema();
        assertNotNull(schema);

        var model = catalog.jbangModel();
        assertNotNull(model);
    }

    @Test
    public void testAsEndpointUriMapFile() throws Exception {
        Map<String, String> map = new HashMap<>();
        map.put("directoryName", "src/data/inbox");
        map.put("noop", "true");
        map.put("delay", "5000");

        String uri = catalog.asEndpointUri("file", map, true);
        assertEquals("file:src/data/inbox?delay=5000&noop=true", uri);

        String uri2 = catalog.asEndpointUriXml("file", map, true);
        assertEquals("file:src/data/inbox?delay=5000&amp;noop=true", uri2);
    }

    @Test
    public void testAsEndpointUriMapFtp() throws Exception {
        Map<String, String> map = new HashMap<>();
        map.put("host", "someserver");
        map.put("port", "21");
        map.put("directoryName", "foo");
        map.put("connectTimeout", "5000");

        String uri = catalog.asEndpointUri("ftp", map, true);
        assertEquals("ftp:someserver:21/foo?connectTimeout=5000", uri);

        String uri2 = catalog.asEndpointUriXml("ftp", map, true);
        assertEquals("ftp:someserver:21/foo?connectTimeout=5000", uri2);
    }

    @Test
    public void testAsEndpointUriMapJms() throws Exception {
        Map<String, String> map = new HashMap<>();
        map.put("destinationType", "queue");
        map.put("destinationName", "foo");

        String uri = catalog.asEndpointUri("jms", map, true);
        assertEquals("jms:queue:foo", uri);
    }

    @Test
    public void testAsEndpointUriNettyhttp() throws Exception {
        Map<String, String> map = new HashMap<>();
        // use http protocol
        map.put("protocol", "http");
        map.put("host", "localhost");
        map.put("port", "8080");
        map.put("path", "foo/bar");
        map.put("disconnect", "true");

        String uri = catalog.asEndpointUri("netty-http", map, true);
        assertEquals("netty-http:http://localhost:8080/foo/bar?disconnect=true", uri);

        // lets switch protocol
        map.put("protocol", "https");

        uri = catalog.asEndpointUri("netty-http", map, true);
        assertEquals("netty-http:https://localhost:8080/foo/bar?disconnect=true", uri);

        // lets set a query parameter in the path
        map.put("path", "foo/bar?verbose=true");
        map.put("disconnect", "true");

        uri = catalog.asEndpointUri("netty-http", map, true);
        assertEquals("netty-http:https://localhost:8080/foo/bar?verbose=true&disconnect=true", uri);
    }

    @Test
    public void testAsEndpointUriTimer() throws Exception {
        Map<String, String> map = new HashMap<>();
        map.put("timerName", "foo");
        map.put("period", "5000");

        String uri = catalog.asEndpointUri("timer", map, true);
        assertEquals("timer:foo?period=5000", uri);
    }

    @Test
    public void testAsEndpointDefaultValue() throws Exception {
        Map<String, String> map = new HashMap<>();
        map.put("destinationName", "cheese");
        map.put("maxMessagesPerTask", "-1");

        String uri = catalog.asEndpointUri("jms", map, true);
        assertEquals("jms:cheese?maxMessagesPerTask=-1", uri);
    }

    @Test
    public void testAsEndpointUriPropertiesPlaceholders() throws Exception {
        Map<String, String> map = new HashMap<>();
        map.put("timerName", "foo");
        map.put("period", "{{howoften}}");
        map.put("repeatCount", "5");

        String uri = catalog.asEndpointUri("timer", map, true);
        assertEquals("timer:foo?period=%7B%7Bhowoften%7D%7D&repeatCount=5", uri);

        uri = catalog.asEndpointUri("timer", map, false);
        assertEquals("timer:foo?period={{howoften}}&repeatCount=5", uri);
    }

    @Test
    public void testAsEndpointUriBeanLookup() throws Exception {
        Map<String, String> map = new HashMap<>();
        map.put("resourceUri", "foo.xslt");
        map.put("converter", "#myConverter");

        String uri = catalog.asEndpointUri("xslt", map, true);
        assertEquals("xslt:foo.xslt?converter=%23myConverter", uri);

        uri = catalog.asEndpointUri("xslt", map, false);
        assertEquals("xslt:foo.xslt?converter=#myConverter", uri);
    }

    @Test
    public void testAsEndpointUriMapJmsRequiredOnly() throws Exception {
        Map<String, String> map = new HashMap<>();
        map.put("destinationName", "foo");
        String uri = catalog.asEndpointUri("jms", map, true);
        assertEquals("jms:foo", uri);

        map.put("deliveryPersistent", "false");
        map.put("allowNullBody", "true");

        uri = catalog.asEndpointUri("jms", map, true);
        assertEquals("jms:foo?allowNullBody=true&deliveryPersistent=false", uri);

        String uri2 = catalog.asEndpointUriXml("jms", map, true);
        assertEquals("jms:foo?allowNullBody=true&amp;deliveryPersistent=false", uri2);
    }

    @Test
    public void testAsEndpointUriRestUriTemplate() throws Exception {
        Map<String, String> map = new LinkedHashMap<>();
        map.put("method", "get");
        map.put("path", "api");
        map.put("uriTemplate", "user/{id}");
        String uri = catalog.asEndpointUri("rest", map, true);

        assertEquals("rest:get:api:user/{id}", uri);
    }

    @Test
    public void testAsEndpointUriNettyHttpHostnameWithDash() throws Exception {
        Map<String, String> map = new LinkedHashMap<>();
        map.put("protocol", "http");
        map.put("host", "a-b-c.hostname.tld");
        map.put("port", "8080");
        map.put("path", "anything");
        String uri = catalog.asEndpointUri("netty-http", map, false);
        assertEquals("netty-http:http://a-b-c.hostname.tld:8080/anything", uri);

        map = new LinkedHashMap<>();
        map.put("protocol", "http");
        map.put("host", "a-b-c.server.net");
        map.put("port", "8888");
        map.put("path", "service/v3");
        uri = catalog.asEndpointUri("netty-http", map, true);
        assertEquals("netty-http:http://a-b-c.server.net:8888/service/v3", uri);
    }

    @Test
    public void testNettyHttpDynamicToIssueHost() throws Exception {
        String uri = "netty-http:http://a-b-c.hostname.tld:8080/anything";
        Map<String, String> params = catalog.endpointProperties(uri);
        assertEquals("http", params.get("protocol"));
        assertEquals("a-b-c.hostname.tld", params.get("host"));
        assertEquals("8080", params.get("port"));
        assertEquals("anything", params.get("path"));

        // remove path
        params.remove("path");

        String resolved = catalog.asEndpointUri("netty-http", params, false);
        assertEquals("netty-http:http://a-b-c.hostname.tld:8080", resolved);
    }

    @Test
    public void testEndpointProperties() throws Exception {
        Map<String, String> map = catalog.endpointProperties("ftp:someserver:21/foo?connectTimeout=5000");
        assertNotNull(map);
        assertEquals(4, map.size());

        assertEquals("someserver", map.get("host"));
        assertEquals("21", map.get("port"));
        assertEquals("foo", map.get("directoryName"));
        assertEquals("5000", map.get("connectTimeout"));
    }

    @Test
    public void testEndpointLenientProperties() throws Exception {
        Map<String, String> map
                = catalog.endpointLenientProperties("http:myserver?throwExceptionOnFailure=false&foo=123&bar=456");
        assertNotNull(map);
        assertEquals(2, map.size());

        assertEquals("123", map.get("foo"));
        assertEquals("456", map.get("bar"));

        map = catalog.endpointLenientProperties(
                "http:myserver?throwExceptionOnFailure=false&foo=123&bar=456&httpClient.timeout=5000&httpClient.soTimeout=10000");
        assertNotNull(map);
        assertEquals(2, map.size());

        assertEquals("123", map.get("foo"));
        assertEquals("456", map.get("bar"));

        map = catalog.endpointLenientProperties(
                "http:myserver?throwExceptionOnFailure=false&foo=123&bar=456&httpClient.timeout=5000&httpClient.soTimeout=10000&myPrefix.baz=beer");
        assertNotNull(map);
        assertEquals(3, map.size());

        assertEquals("123", map.get("foo"));
        assertEquals("456", map.get("bar"));
        assertEquals("beer", map.get("myPrefix.baz"));
    }

    @Test
    public void validateMapOptionEntries() {
        // userMetadata is a Map option: userMetadata.key=value fills an entry of the map, as property binding does
        EndpointValidationResult result = catalog.validateEndpointProperties(
                "spring-ai-chat:assistant?chatModel=#myModel&userMetadata.messageId=abc&userMetadata.priority=high");
        assertTrue(result.isSuccess(), result.summaryErrorMessage(false));

        // chatModel is a bean option: chatModel.foo=abc sets a property on the bean, as property binding does
        result = catalog.validateEndpointProperties("spring-ai-chat:assistant?chatModel=#myModel&chatModel.foo=abc");
        assertTrue(result.isSuccess(), result.summaryErrorMessage(false));

        // the option before the dot must be a Map or a bean, not a plain value
        result = catalog.validateEndpointProperties("spring-ai-chat:assistant?chatModel=#myModel&systemMessage.foo=abc");
        assertFalse(result.isSuccess());
        assertTrue(result.getUnknown().contains("systemMessage.foo"));
    }

    @Test
    public void testEndpointPropertiesPlaceholders() throws Exception {
        Map<String, String> map = catalog.endpointProperties("timer:foo?period={{howoften}}&repeatCount=5");
        assertNotNull(map);
        assertEquals(3, map.size());

        assertEquals("foo", map.get("timerName"));
        assertEquals("{{howoften}}", map.get("period"));
        assertEquals("5", map.get("repeatCount"));
    }

    @ParameterizedTest
    @MethodSource("properties")
    public void testEndpointPropertiesNettyHttp(String endpoint, String host, String port) throws Exception {
        Map<String, String> map
                = catalog.endpointProperties(endpoint);
        assertNotNull(map);
        assertEquals(6, map.size());

        assertEquals("http", map.get("protocol"));
        assertEquals(host, map.get("host"));
        assertEquals(port, map.get("port"));
        assertEquals("foo/bar", map.get("path"));
        assertEquals("true", map.get("disconnect"));
        assertEquals("false", map.get("keepAlive"));
    }

    @Test
    public void testEndpointPropertiesNettyHttpDefaultPort() throws Exception {
        Map<String, String> map
                = catalog.endpointProperties("netty-http:http:localhost/foo/bar?disconnect=true&keepAlive=false");
        assertNotNull(map);
        assertEquals(5, map.size());

        assertEquals("http", map.get("protocol"));
        assertEquals("localhost", map.get("host"));
        assertEquals("foo/bar", map.get("path"));
        assertEquals("true", map.get("disconnect"));
        assertEquals("false", map.get("keepAlive"));
    }

    @Test
    public void testAsEndpointUriInsertionOrder() throws Exception {
        // an ordered map keeps its order, also when the log component filters the show options
        Map<String, String> map = new LinkedHashMap<>();
        map.put("loggerName", "foo");
        map.put("style", "Tab");
        map.put("showAll", "true");
        map.put("showBody", "false");
        map.put("loggerLevel", "WARN");

        assertEquals("log:foo?style=Tab&showAll=true&loggerLevel=WARN", catalog.asEndpointUri("log", map, false));
    }

    @Test
    public void testAsEndpointUriLog() throws Exception {
        Map<String, String> map = new HashMap<>();
        map.put("loggerName", "foo");
        map.put("loggerLevel", "WARN");
        map.put("multiline", "true");
        map.put("showAll", "true");
        map.put("showBody", "false");
        map.put("showBodyType", "false");
        map.put("showExchangePattern", "false");
        map.put("style", "Tab");

        assertEquals("log:foo?loggerLevel=WARN&multiline=true&showAll=true&style=Tab",
                catalog.asEndpointUri("log", map, false));
    }

    @Test
    public void testAsEndpointUriLogShort() throws Exception {
        Map<String, String> map = new HashMap<>();
        map.put("loggerName", "foo");
        map.put("loggerLevel", "DEBUG");

        assertEquals("log:foo?loggerLevel=DEBUG", catalog.asEndpointUri("log", map, false));
    }

    @Test
    public void testAsEndpointUriWithplaceholder() throws Exception {
        Map<String, String> map = new HashMap<>();
        map.put("query", "{{insert}}");
        assertEquals("sql:{{insert}}", catalog.asEndpointUri("sql", map, false));

        map.put("useMessageBodyForSql", "true");
        assertEquals("sql:{{insert}}?useMessageBodyForSql=true", catalog.asEndpointUri("sql", map, false));

        map.put("parametersCount", "{{count}}");
        assertEquals("sql:{{insert}}?parametersCount={{count}}&useMessageBodyForSql=true",
                catalog.asEndpointUri("sql", map, false));
    }

    @Test
    public void testAsEndpointUriStream() throws Exception {
        Map<String, String> map = new LinkedHashMap<>();
        map.put("kind", "url");
        map.put("url", "http://camel.apache.org");

        assertEquals("stream:url?url=http://camel.apache.org", catalog.asEndpointUri("stream", map, false));
    }

    @Test
    public void testEndpointPropertiesJms() throws Exception {
        Map<String, String> map = catalog.endpointProperties("jms:queue:foo");
        assertNotNull(map);
        assertEquals(2, map.size());

        assertEquals("queue", map.get("destinationType"));
        assertEquals("foo", map.get("destinationName"));

        map = catalog.endpointProperties("jms:foo");
        assertNotNull(map);
        assertEquals(1, map.size());

        assertEquals("foo", map.get("destinationName"));
    }

    @Test
    public void testValidateEndpointPropertiesNestedObjectOption() {
        // approval is an object option: approval.actionType=x sets a property of the bean, as property binding does
        EndpointValidationResult result = catalog.validateEndpointProperties(
                "salesforce:approval?approval.actionType=Submit&approval.comments=this is a test&approval.skipEntryCriteria=true");
        assertNull(result.getUnknown(), result.summaryErrorMessage(false));

        result = catalog.validateEndpointProperties("salesforce:approval?approvals.actionType=Submit");
        assertTrue(result.getUnknown().contains("approvals.actionType"));
    }

    @Test
    public void testEndpointPropertiesXmpp() throws Exception {
        // the port is optional, the participant follows the host
        Map<String, String> map = catalog.endpointProperties("xmpp://superman@jabber.org/joker@jabber.org?password=secret");
        assertNotNull(map);
        assertEquals("superman", map.get("user"));
        assertEquals("jabber.org", map.get("host"));
        assertTrue(map.get("port") == null || map.get("port").isEmpty());
        assertEquals("joker@jabber.org", map.get("participant"));
        assertEquals("secret", map.get("password"));

        map = catalog.endpointProperties("xmpp://superman@jabber.org:5223/joker@jabber.org");
        assertEquals("5223", map.get("port"));
        assertEquals("joker@jabber.org", map.get("participant"));

        map = catalog.endpointProperties("xmpp://superman@jabber.org/?room=krypton@conference.jabber.org");
        assertEquals("jabber.org", map.get("host"));
        assertTrue(map.get("participant") == null || map.get("participant").isEmpty());
        assertEquals("krypton@conference.jabber.org", map.get("room"));

        EndpointValidationResult result
                = catalog.validateEndpointProperties("xmpp://superman@jabber.org/joker@jabber.org?password=secret");
        assertTrue(result.isSuccess(), result.summaryErrorMessage(false));
    }

    @Test
    public void testEndpointPropertiesJt400() throws Exception {
        // the object path keeps its dots and slashes, and the suffix that selects the type is part of it
        Map<String, String> map
                = catalog.endpointProperties("jt400://GEORGE:EGROEG@LIVERPOOL/QSYS.LIB/BEATLES.LIB/PENNYLANE.DTAQ?keyed=true");
        assertNotNull(map);
        assertEquals(5, map.size());

        assertEquals("GEORGE", map.get("userID"));
        assertEquals("EGROEG", map.get("password"));
        assertEquals("LIVERPOOL", map.get("systemName"));
        assertEquals("QSYS.LIB/BEATLES.LIB/PENNYLANE.DTAQ", map.get("objectPath"));
        assertEquals("true", map.get("keyed"));

        map = catalog.endpointProperties("jt400://username:password@system/lib.lib/MSGINQ.MSGQ");
        assertNotNull(map);
        assertEquals("lib.lib/MSGINQ.MSGQ", map.get("objectPath"));

        EndpointValidationResult result = catalog.validateEndpointProperties(
                "jt400://GRUPO:ATWORK@server/QSYS.LIB/assets.LIB/compute.PGM?fieldsLength=10,10,512&outputFieldsIdx=2,3");
        assertTrue(result.isSuccess(), result.summaryErrorMessage(false));
    }

    @Test
    public void testEndpointPropertiesJmsWithDotInName() throws Exception {
        Map<String, String> map = catalog.endpointProperties("jms:browse.me");
        assertNotNull(map);
        assertEquals(1, map.size());

        assertEquals("browse.me", map.get("destinationName"));

        map = catalog.endpointProperties("jms:browse.me");
        assertNotNull(map);
        assertEquals(1, map.size());

        assertEquals("browse.me", map.get("destinationName"));
    }

    @Test
    public void testEndpointPropertiesJmsRequired() throws Exception {
        Map<String, String> map = catalog.endpointProperties("jms:foo");
        assertNotNull(map);
        assertEquals(1, map.size());

        assertEquals("foo", map.get("destinationName"));

        map = catalog.endpointProperties("jms:foo?allowNullBody=true&deliveryPersistent=false");
        assertNotNull(map);
        assertEquals(3, map.size());

        assertEquals("foo", map.get("destinationName"));
        assertEquals("true", map.get("allowNullBody"));
        assertEquals("false", map.get("deliveryPersistent"));
    }

    @Test
    public void testEndpointPropertiesAtom() throws Exception {
        Map<String, String> map = catalog.endpointProperties("atom:file:src/test/data/feed.atom");
        assertNotNull(map);
        assertEquals(1, map.size());

        assertEquals("file:src/test/data/feed.atom", map.get("feedUri"));

        map = catalog.endpointProperties("atom:file:src/test/data/feed.atom?splitEntries=false&delay=5000");
        assertNotNull(map);
        assertEquals(3, map.size());

        assertEquals("file:src/test/data/feed.atom", map.get("feedUri"));
        assertEquals("false", map.get("splitEntries"));
        assertEquals("5000", map.get("delay"));
    }

    @Test
    public void testEndpointPropertiesMultiValued() throws Exception {
        Map<String, String> map
                = catalog.endpointProperties("http:helloworld?httpClientOptions=httpClient.foo=123&httpClient.bar=456");
        assertNotNull(map);
        assertEquals(2, map.size());

        assertEquals("helloworld", map.get("httpUri"));
        assertEquals("httpClient.foo=123&httpClient.bar=456", map.get("httpClientOptions"));
    }

    @Test
    public void testEndpointPropertiesSshWithUserInfo() throws Exception {
        Map<String, String> map = catalog.endpointProperties("ssh:localhost:8101?username=scott&password=tiger");
        assertNotNull(map);
        assertEquals(4, map.size());
        assertEquals("8101", map.get("port"));
        assertEquals("localhost", map.get("host"));
        assertEquals("scott", map.get("username"));
        assertEquals("tiger", map.get("password"));

        map = catalog.endpointProperties("ssh://scott:tiger@localhost:8101");
        assertNotNull(map);
        assertEquals(4, map.size());
        assertEquals("8101", map.get("port"));
        assertEquals("localhost", map.get("host"));
        assertEquals("scott", map.get("username"));
        assertEquals("tiger", map.get("password"));
    }

    @Test
    public void validateActiveMQProperties() {
        // add activemq as known component
        catalog.addComponent("activemq", "org.apache.camel.component.activemq.ActiveMQComponent");

        // activemq
        EndpointValidationResult result = catalog.validateEndpointProperties("activemq:temp-queue:cheese?jmsMessageType=Bytes");
        assertTrue(result.isSuccess());
        result = catalog.validateEndpointProperties("activemq:temp-queue:cheese?jmsMessageType=Bytes");
        assertTrue(result.isSuccess());
        result = catalog.validateEndpointProperties("activemq:temp-queue:cheese?jmsMessageType=Bytes", false, true, false);
        assertTrue(result.isSuccess());
        result = catalog.validateEndpointProperties("activemq:temp-queue:cheese?jmsMessageType=Bytes", false, false, true);
        assertTrue(result.isSuccess());

        // connection factory
        result = catalog.validateEndpointProperties(
                "activemq:Consumer.Baz.VirtualTopic.FooRequest?connectionFactory=#pooledJmsConnectionFactory");
        assertTrue(result.isSuccess());
    }

    @Test
    public void validateJmsProperties() {
        // jms
        EndpointValidationResult result = catalog.validateEndpointProperties("jms:temp-queue:cheese?jmsMessageType=Bytes");
        assertTrue(result.isSuccess());
        result = catalog.validateEndpointProperties("jms:temp-queue:cheese?jmsMessageType=Bytes");
        assertTrue(result.isSuccess());
        result = catalog.validateEndpointProperties("jms:temp-queue:cheese?jmsMessageType=Bytes", false, true, false);
        assertTrue(result.isSuccess());
        result = catalog.validateEndpointProperties("jms:temp-queue:cheese?jmsMessageType=Bytes", false, false, true);
        assertTrue(result.isSuccess());
    }

    @Test
    public void validateEndpointPropertiesResultNamesTheUri() {
        String uri = "log:mylog?level=WARN&foo=bar";
        EndpointValidationResult result = catalog.validateEndpointProperties(uri);
        assertFalse(result.isSuccess());
        // the result names the endpoint, not only its scheme
        assertEquals(uri, result.getUri());
        assertTrue(result.summaryErrorMessage(false).contains("\t" + uri + "\n"));
    }

    @Test
    public void validateProperties() {
        // valid
        EndpointValidationResult result = catalog.validateEndpointProperties("log:mylog");
        assertTrue(result.isSuccess());

        // unknown
        result = catalog.validateEndpointProperties("log:mylog?level=WARN&foo=bar");
        assertFalse(result.isSuccess());
        assertTrue(result.getUnknown().contains("foo"));
        assertEquals(1, result.getNumberOfErrors());

        // enum
        result = catalog.validateEndpointProperties("jms:unknown:myqueue");
        assertFalse(result.isSuccess());
        assertEquals("unknown", result.getInvalidEnum().get("destinationType"));
        assertEquals("queue", result.getDefaultValues().get("destinationType"));
        assertEquals(1, result.getNumberOfErrors());

        // reference okay
        result = catalog.validateEndpointProperties("jms:queue:myqueue?jmsKeyFormatStrategy=#key");
        assertTrue(result.isSuccess());
        assertEquals(0, result.getNumberOfErrors());

        // reference
        result = catalog.validateEndpointProperties("jms:queue:myqueue?jmsKeyFormatStrategy=foo");
        assertFalse(result.isSuccess());
        assertEquals("foo", result.getInvalidEnum().get("jmsKeyFormatStrategy"));
        assertEquals(1, result.getNumberOfErrors());

        // okay
        result = catalog.validateEndpointProperties(
                "yammer:MESSAGES?accessToken=aaa&consumerKey=bbb&consumerSecret=ccc&useJson=true&initialDelay=500");
        assertTrue(result.isSuccess());

        // unknown component
        result = catalog.validateEndpointProperties("foo:bar?me=you");
        assertTrue(result.isSuccess());
        assertTrue(result.hasWarnings());
        assertEquals("foo", result.getUnknownComponent());
        assertEquals(0, result.getNumberOfErrors());
        assertEquals(1, result.getNumberOfWarnings());

        // invalid boolean but default value
        result = catalog.validateEndpointProperties("log:output?showAll=ggg");
        assertFalse(result.isSuccess());
        assertEquals("ggg", result.getInvalidBoolean().get("showAll"));
        assertEquals(1, result.getNumberOfErrors());

        // dataset
        result = catalog.validateEndpointProperties("dataset:foo?minRate=50");
        assertTrue(result.isSuccess());

        // time pattern
        result = catalog.validateEndpointProperties("timer://foo?fixedRate=true&delay=0&period=2000");
        assertTrue(result.isSuccess());

        // reference lookup
        result = catalog.validateEndpointProperties("timer://foo?fixedRate=#fixed&delay=#myDelay");
        assertTrue(result.isSuccess());

        // consumer. prefix is only optional for a few options
        result = catalog.validateEndpointProperties("file:inbox?consumer.delay=5000&consumer.greedy=true");
        assertFalse(result.isSuccess());
        result = catalog.validateEndpointProperties("file:inbox?consumer.bridgeErrorHandler=true");
        assertFalse(result.isSuccess());
        result = catalog.validateEndpointProperties("file:inbox?consumer.exceptionHandler=#myHandler");
        assertTrue(result.isSuccess());

        // optional without consumer. prefix
        result = catalog.validateEndpointProperties("file:inbox?delay=5000&greedy=true");
        assertTrue(result.isSuccess());

        // mixed optional without consumer. prefix
        result = catalog.validateEndpointProperties("file:inbox?delay=5000&consumer.greedy=true");
        assertFalse(result.isSuccess());

        // prefix
        result = catalog.validateEndpointProperties("file:inbox?delay=5000&scheduler.foo=123&scheduler.bar=456");
        assertTrue(result.isSuccess());

        // stub
        result = catalog.validateEndpointProperties("stub:foo?me=123&you=456");
        assertTrue(result.isSuccess());

        // lenient on
        result = catalog.validateEndpointProperties("dataformat:string:marshal?foo=bar");
        assertTrue(result.isSuccess());

        // lenient off
        result = catalog.validateEndpointProperties("dataformat:string:marshal?foo=bar", true);
        assertFalse(result.isSuccess());
        assertTrue(result.getUnknown().contains("foo"));

        // lenient off consumer only
        result = catalog.validateEndpointProperties("undertow:http://myserver?foo=bar", false, true, false);
        assertFalse(result.isSuccess());
        // consumer should still fail because we cannot use lenient option in consumer mode
        assertEquals("foo", result.getUnknown().iterator().next());
        assertNull(result.getLenient());
        // lenient off producer only
        result = catalog.validateEndpointProperties("undertow:http://myserver?foo=bar", false, false, true);
        assertTrue(result.isSuccess());
        // foo is the lenient option
        assertEquals(1, result.getLenient().size());
        assertEquals("foo", result.getLenient().iterator().next());

        // lenient on consumer only
        result = catalog.validateEndpointProperties("undertow:http://myserver?foo=bar", true, true, false);
        assertFalse(result.isSuccess());
        // consumer should still fail because we cannot use lenient option in consumer mode
        assertEquals("foo", result.getUnknown().iterator().next());
        assertNull(result.getLenient());
        // lenient on producer only
        result = catalog.validateEndpointProperties("undertow:http://myserver?foo=bar", true, false, true);
        assertFalse(result.isSuccess());
        assertEquals("foo", result.getUnknown().iterator().next());
        assertNull(result.getLenient());

        // lenient on rss consumer only
        result = catalog.validateEndpointProperties(
                "rss:file:src/test/data/rss20.xml?splitEntries=true&sortEntries=true&delay=50&foo=bar", false, true,
                false);
        assertTrue(result.isSuccess());
        assertEquals("foo", result.getLenient().iterator().next());

        // data format
        result = catalog.validateEndpointProperties("dataformat:zipDeflater:marshal?compressionLevel=2", true);
        assertTrue(result.isSuccess());

        // 2 slash after component name
        result = catalog.validateEndpointProperties("atmos://put?remotePath=/dummy.txt");
        assertTrue(result.isSuccess());

        // userinfo in authority with username and password
        result = catalog.validateEndpointProperties("ssh://karaf:karaf@localhost:8101");
        assertTrue(result.isSuccess());

        // userinfo in authority without password
        result = catalog.validateEndpointProperties(
                "ssh://scott@localhost:8101?certResource=classpath:test_rsa&useFixedDelay=true&delay=5000&pollCommand=features:list%0A");
        assertTrue(result.isSuccess());

        // userinfo with both user and password and placeholder
        result = catalog.validateEndpointProperties("ssh://smx:smx@localhost:8181?timeout=3000");
        assertTrue(result.isSuccess());
        // and should also work when port is using a placeholder
        result = catalog.validateEndpointProperties("ssh://smx:smx@localhost:{{port}}?timeout=3000");
        assertTrue(result.isSuccess());

        // placeholder for a bunch of optional options
        result = catalog.validateEndpointProperties("aws-swf://activity?{{options}}");
        assertTrue(result.isSuccess());

        // incapable to parse
        result = catalog.validateEndpointProperties("{{getFtpUrl}}?recursive=true");
        assertTrue(result.isSuccess());
        assertTrue(result.hasWarnings());
        assertNotNull(result.getIncapable());
    }

    @Test
    public void validatePropertiesSummary() {
        EndpointValidationResult result = catalog.validateEndpointProperties(
                "file:foo?blah=yada");
        assertFalse(result.isSuccess());
        String reason = result.summaryErrorMessage(true);
        LOG.info(reason);

        result = catalog.validateEndpointProperties("jms:unknown:myqueue");
        assertFalse(result.isSuccess());
        reason = result.summaryErrorMessage(false);
        LOG.info(reason);
    }

    @Test
    public void validateTimePattern() {
        assertTrue(catalog.validateTimePattern("0"));
        assertTrue(catalog.validateTimePattern("500"));
        assertTrue(catalog.validateTimePattern("10000"));
        assertTrue(catalog.validateTimePattern("5s"));
        assertTrue(catalog.validateTimePattern("5sec"));
        assertTrue(catalog.validateTimePattern("5secs"));
        assertTrue(catalog.validateTimePattern("3m"));
        assertTrue(catalog.validateTimePattern("3min"));
        assertTrue(catalog.validateTimePattern("3minutes"));
        assertTrue(catalog.validateTimePattern("5m15s"));
        assertTrue(catalog.validateTimePattern("1h"));
        assertTrue(catalog.validateTimePattern("1hour"));
        assertTrue(catalog.validateTimePattern("2hours"));
        // the same patterns as the runtime accepts
        assertTrue(catalog.validateTimePattern("1d"));
        assertTrue(catalog.validateTimePattern("500ms"));
        assertTrue(catalog.validateTimePattern("1h 30m"));
        assertTrue(catalog.validateTimePattern("PT5S"));

        assertFalse(catalog.validateTimePattern(""));
        assertFalse(catalog.validateTimePattern("5x"));
        assertFalse(catalog.validateTimePattern("bla"));
        assertFalse(catalog.validateTimePattern("2year"));
        assertFalse(catalog.validateTimePattern("60darn"));
    }

    @Test
    public void testEndpointComponentName() {
        String name = catalog.endpointComponentName("jms:queue:foo");
        assertEquals("jms", name);
    }

    @Test
    public void testListComponentsAsJson() throws Exception {
        String json = catalog.listComponentsAsJson();
        assertNotNull(json);

        // validate we can parse the json
        ObjectMapper mapper = new ObjectMapper();
        JsonNode tree = mapper.readTree(json);
        assertNotNull(tree);
    }

    @Test
    public void testListDataFormatsAsJson() throws Exception {
        String json = catalog.listDataFormatsAsJson();
        assertNotNull(json);

        // validate we can parse the json
        ObjectMapper mapper = new ObjectMapper();
        JsonNode tree = mapper.readTree(json);
        assertNotNull(tree);
    }

    @Test
    public void testListLanguagesAsJson() throws Exception {
        String json = catalog.listLanguagesAsJson();
        assertNotNull(json);

        // validate we can parse the json
        ObjectMapper mapper = new ObjectMapper();
        JsonNode tree = mapper.readTree(json);
        assertNotNull(tree);
    }

    @Test
    public void testListTransformersAsJson() throws Exception {
        String json = catalog.listTransformersAsJson();
        assertNotNull(json);

        // validate we can parse the json
        ObjectMapper mapper = new ObjectMapper();
        JsonNode tree = mapper.readTree(json);
        assertNotNull(tree);
    }

    @Test
    public void testListDevConsolesAsJson() throws Exception {
        String json = catalog.listDevConsolesAsJson();
        assertNotNull(json);

        // validate we can parse the json
        ObjectMapper mapper = new ObjectMapper();
        JsonNode tree = mapper.readTree(json);
        assertNotNull(tree);
    }

    @Test
    public void testListModelsAsJson() throws Exception {
        String json = catalog.listModelsAsJson();
        assertNotNull(json);

        // validate we can parse the json
        ObjectMapper mapper = new ObjectMapper();
        JsonNode tree = mapper.readTree(json);
        assertNotNull(tree);
    }

    @Test
    public void testListOthersAsJson() throws Exception {
        String json = catalog.listOthersAsJson();
        assertNotNull(json);

        // validate we can parse the json
        ObjectMapper mapper = new ObjectMapper();
        JsonNode tree = mapper.readTree(json);
        assertNotNull(tree);
    }

    @Test
    public void testListBeansAsJson() throws Exception {
        String json = catalog.listBeansAsJson();
        assertNotNull(json);

        // validate we can parse the json
        ObjectMapper mapper = new ObjectMapper();
        JsonNode tree = mapper.readTree(json);
        assertNotNull(tree);
    }

    @Test
    public void testSummaryAsJson() throws Exception {
        String json = catalog.summaryAsJson();
        assertNotNull(json);

        // validate we can parse the json
        ObjectMapper mapper = new ObjectMapper();
        JsonNode tree = mapper.readTree(json);
        assertNotNull(tree);
    }

    @Test
    public void testAddComponent() throws Exception {
        catalog.addComponent("dummy", "org.foo.camel.DummyComponent");

        assertTrue(catalog.findComponentNames().contains("dummy"));

        String json = catalog.componentJSonSchema("dummy");
        assertNotNull(json);

        // validate we can parse the json
        ObjectMapper mapper = new ObjectMapper();
        JsonNode tree = mapper.readTree(json);
        assertNotNull(tree);
    }

    @Test
    public void testAddComponentWithJson() throws Exception {
        String json = loadText(new FileInputStream("src/test/resources/org/foo/camel/dummy.json"));
        assertNotNull(json);
        catalog.addComponent("dummy", "org.foo.camel.DummyComponent", json);

        assertTrue(catalog.findComponentNames().contains("dummy"));

        json = catalog.componentJSonSchema("dummy");
        assertNotNull(json);

        // validate we can parse the json
        ObjectMapper mapper = new ObjectMapper();
        JsonNode tree = mapper.readTree(json);
        assertNotNull(tree);
    }

    @Test
    public void testAddComponentWithPrettyJson() throws Exception {
        String json = loadText(new FileInputStream("src/test/resources/org/foo/camel/dummy-pretty.json"));
        assertNotNull(json);
        catalog.addComponent("dummy", "org.foo.camel.DummyComponent", json);

        assertTrue(catalog.findComponentNames().contains("dummy"));

        json = catalog.componentJSonSchema("dummy");
        assertNotNull(json);

        // validate we can parse the json
        ObjectMapper mapper = new ObjectMapper();
        JsonNode tree = mapper.readTree(json);
        assertNotNull(tree);
    }

    @Test
    public void testAddDataFormat() throws Exception {
        catalog.addDataFormat("dummyformat", "org.foo.camel.DummyDataFormat");

        assertTrue(catalog.findDataFormatNames().contains("dummyformat"));

        String json = catalog.dataFormatJSonSchema("dummyformat");
        assertNotNull(json);

        // validate we can parse the json
        ObjectMapper mapper = new ObjectMapper();
        JsonNode tree = mapper.readTree(json);
        assertNotNull(tree);
    }

    @Test
    public void testAddDataFormatWithJSon() throws Exception {
        String json = loadText(new FileInputStream("src/test/resources/org/foo/camel/dummyformat.json"));
        assertNotNull(json);
        catalog.addDataFormat("dummyformat", "org.foo.camel.DummyDataFormat", json);

        assertTrue(catalog.findDataFormatNames().contains("dummyformat"));

        json = catalog.dataFormatJSonSchema("dummyformat");
        assertNotNull(json);

        // validate we can parse the json
        ObjectMapper mapper = new ObjectMapper();
        JsonNode tree = mapper.readTree(json);
        assertNotNull(tree);
    }

    @Test
    public void testAddDataFormatWithPrettyJSon() throws Exception {
        String json = loadText(new FileInputStream("src/test/resources/org/foo/camel/dummyformat-pretty.json"));
        assertNotNull(json);
        catalog.addDataFormat("dummyformat", "org.foo.camel.DummyDataFormat", json);

        assertTrue(catalog.findDataFormatNames().contains("dummyformat"));

        json = catalog.dataFormatJSonSchema("dummyformat");
        assertNotNull(json);

        // validate we can parse the json
        ObjectMapper mapper = new ObjectMapper();
        JsonNode tree = mapper.readTree(json);
        assertNotNull(tree);
    }

    @Test
    public void testSimpleExpression() {
        LanguageValidationResult result = catalog.validateLanguageExpression(null, "simple", "${body}");
        assertTrue(result.isSuccess());
        assertEquals("${body}", result.getText());

        result = catalog.validateLanguageExpression(null, "simple", "${body");
        assertFalse(result.isSuccess());
        assertEquals("${body", result.getText());
        LOG.info(result.getError());
        assertTrue(result.getError().startsWith("expected symbol functionEnd but was eol"));
        assertTrue(result.getError().contains("missing } to close the function at location 5"));
        assertTrue(result.getShortError().startsWith("expected symbol functionEnd but was eol"));
        assertEquals(5, result.getIndex());

        result = catalog.validateLanguageExpression(null, "simple", "${bodyxxx}");
        assertFalse(result.isSuccess());
        assertEquals("${bodyxxx}", result.getText());
        LOG.info(result.getError());
        assertEquals("Unknown function: bodyxxx (did you mean ${body}?)", result.getShortError());
        assertEquals(0, result.getIndex());
    }

    @Test
    public void testSimplePredicate() {
        LanguageValidationResult result = catalog.validateLanguagePredicate(null, "simple", "${body} == 'abc'");
        assertTrue(result.isSuccess());
        assertEquals("${body} == 'abc'", result.getText());

        result = catalog.validateLanguagePredicate(null, "simple", "${body} > ${header.size");
        assertFalse(result.isSuccess());
        assertEquals("${body} > ${header.size", result.getText());
        LOG.info(result.getError());
        assertTrue(result.getError().startsWith("expected symbol functionEnd but was eol"));
        assertTrue(result.getError().contains("missing } to close the function at location 22"));
        assertTrue(result.getShortError().startsWith("expected symbol functionEnd but was eol"));
        assertEquals(22, result.getIndex());
    }

    @Test
    public void testSimpleBeanFunctionIsNotALookupAtValidationTime() {
        // the bean is only known at runtime; the validator has no registry and must not report it as missing
        LanguageValidationResult result = catalog.validateLanguageExpression(null, "simple", "${bean:myBean.count}");
        assertTrue(result.isSuccess(), result.getError());
        result = catalog.validateLanguagePredicate(null, "simple", "${bean:myBean?method=isReady} == true");
        assertTrue(result.isSuccess(), result.getError());
        // a real syntax error next to it is still reported
        result = catalog.validateLanguageExpression(null, "simple", "${bean:myBean.count");
        assertFalse(result.isSuccess());
    }

    @Test
    public void testPredicatePlaceholder() {
        LanguageValidationResult result = catalog.validateLanguagePredicate(null, "simple", "${body} contains '{{danger}}'");
        assertTrue(result.isSuccess());
        assertEquals("${body} contains '{{danger}}'", result.getText());

        result = catalog.validateLanguagePredicate(null, "simple", "${bdy} contains '{{danger}}'");
        assertFalse(result.isSuccess());
        assertEquals("${bdy} contains '{{danger}}'", result.getText());
        LOG.info(result.getError());
        assertTrue(result.getError().startsWith("Unknown function: bdy (did you mean ${body}?) at location 0"));
        assertTrue(result.getError().contains("'{{danger}}'"));
        assertEquals("Unknown function: bdy (did you mean ${body}?)", result.getShortError());
        assertEquals(0, result.getIndex());
    }

    @Test
    public void testPredicatePlaceholderAsOperand() {
        // CAMEL-24692: a placeholder used as a bare operand of a binary operator is valid at runtime,
        // as the placeholder is resolved before the predicate is parsed
        LanguageValidationResult result = catalog.validateLanguagePredicate(null, "simple", "${body} >= {{hot.threshold}}");
        assertTrue(result.isSuccess(), result.getError());
        assertEquals("${body} >= {{hot.threshold}}", result.getText());

        result = catalog.validateLanguagePredicate(null, "simple", "${header.level} == {{level}}");
        assertTrue(result.isSuccess(), result.getError());

        result = catalog.validateLanguagePredicate(null, "simple", "${body} in {{list}}");
        assertTrue(result.isSuccess(), result.getError());

        result = catalog.validateLanguagePredicate(null, "simple", "${body} range {{range}}");
        assertTrue(result.isSuccess(), result.getError());

        result = catalog.validateLanguagePredicate(null, "simple", "${body} regex {{pattern}}");
        assertTrue(result.isSuccess(), result.getError());

        // the placeholder can also be the entire predicate
        result = catalog.validateLanguagePredicate(null, "simple", "{{hot.threshold}}");
        assertTrue(result.isSuccess(), result.getError());
        assertEquals("{{hot.threshold}}", result.getText());
    }

    @Test
    public void testPredicateMultiplePlaceholders() {
        // CAMEL-24692: each placeholder must be replaced on its own and not as one greedy match
        LanguageValidationResult result
                = catalog.validateLanguagePredicate(null, "simple", "${body} == {{a}} && ${header.x} == {{b}}");
        assertTrue(result.isSuccess(), result.getError());
        assertEquals("${body} == {{a}} && ${header.x} == {{b}}", result.getText());

        // mixing a quoted and a bare placeholder
        result = catalog.validateLanguagePredicate(null, "simple", "${body} == '{{a}}' && ${body} != {{b}}");
        assertTrue(result.isSuccess(), result.getError());

        // and the placeholders must be restored in the error message
        result = catalog.validateLanguagePredicate(null, "simple", "${bdy} == {{a}} && ${header.x} == {{b}}");
        assertFalse(result.isSuccess());
        assertTrue(result.getError().contains("{{a}}"), result.getError());
        assertTrue(result.getError().contains("{{b}}"), result.getError());
    }

    @Test
    public void testExpressionPlaceholder() {
        LanguageValidationResult result = catalog.validateLanguageExpression(null, "simple", "{{greeting}}");
        assertTrue(result.isSuccess(), result.getError());
        assertEquals("{{greeting}}", result.getText());

        result = catalog.validateLanguageExpression(null, "simple", "Hello {{name}} how are you");
        assertTrue(result.isSuccess(), result.getError());

        result = catalog.validateLanguageExpression(null, "simple", "${body} and {{suffix}}");
        assertTrue(result.isSuccess(), result.getError());
    }

    @Test
    public void testValidateLanguage() {
        LanguageValidationResult result = catalog.validateLanguageExpression(null, "simple", "${body}");
        assertTrue(result.isSuccess());
        assertEquals("${body}", result.getText());

        result = catalog.validateLanguageExpression(null, "header", "foo");
        assertTrue(result.isSuccess());
        assertEquals("foo", result.getText());

        result = catalog.validateLanguagePredicate(null, "simple", "${body} > 10");
        assertTrue(result.isSuccess());
        assertEquals("${body} > 10", result.getText());

        result = catalog.validateLanguagePredicate(null, "header", "bar");
        assertTrue(result.isSuccess());
        assertEquals("bar", result.getText());

        result = catalog.validateLanguagePredicate(null, "foobar", "bar");
        assertFalse(result.isSuccess());
        assertEquals("Unknown language foobar", result.getError());

        result = catalog.validateLanguagePredicate(null, "simple", "${body.length} =!= 12");
        assertFalse(result.isSuccess());
        assertTrue(result.getShortError().startsWith("Unknown operator =!=: did you mean !=?"), result.getShortError());

        result = catalog.validateLanguageExpression(null, "simple", "${int:body}");
        assertTrue(result.isSuccess());
        assertEquals("${int:body}", result.getText());

        result = catalog.validateLanguageExpression(null, "simple", "${unknown:body}");
        assertFalse(result.isSuccess());
        assertEquals("${unknown:body}", result.getText());
        assertTrue(result.getShortError().startsWith("Unknown function: unknown:body"), result.getShortError());
    }

    @Test
    public void testValidateJSonPathLanguage() {
        LanguageValidationResult result = catalog.validateLanguageExpression(null, "jsonpath", "$.store.book[?(@.price < 10)]");
        assertTrue(result.isSuccess());
        assertEquals("$.store.book[?(@.price < 10)]", result.getText());

        result = catalog.validateLanguageExpression(null, "jsonpath", "$.store.book[?(@.price ^^^ 10)]");
        assertFalse(result.isSuccess());
        assertEquals("$.store.book[?(@.price ^^^ 10)]", result.getText());
        assertEquals("Expected character: )", result.getError());

        // just to call via a configuration option
        result = catalog.validateLanguageExpression(null, "jsonpath?unpackArray=true", "$.store.book[?(@.price < 10)]");
        assertTrue(result.isSuccess());
        assertEquals("$.store.book[?(@.price < 10)]", result.getText());
    }

    @Test
    public void testValidateSimpleJSonPathFunction() {
        // CAMEL-24585: a simple expression that delegates to the jsonpath language must validate
        // even though the tooling uses a bare CamelContext without a type converter
        LanguageValidationResult result = catalog.validateLanguageExpression(null, "simple", "${jsonpath($.foo)}");
        assertTrue(result.isSuccess());
        assertEquals("${jsonpath($.foo)}", result.getText());

        result = catalog.validateLanguagePredicate(null, "simple", "${jsonpath($.store.book[?(@.price < 10)])} != null");
        assertTrue(result.isSuccess());
    }

    @Test
    public void testValidateJQLanguage() {
        LanguageValidationResult result = catalog.validateLanguagePredicate(null, "jq", ".foo == \"bar\"");
        assertTrue(result.isSuccess());
        assertEquals(".foo == \"bar\"", result.getText());

        result = catalog.validateLanguageExpression(null, "jq", ". ^^+ [{\"array\": body()}]");
        assertFalse(result.isSuccess());
        assertEquals(". ^^+ [{\"array\": body()}]", result.getText());
        assertTrue(result.getError().startsWith("Lexical error at line 1, column 3."), result.getError());
    }

    @Test
    public void testValidateGroovyLanguage() {
        LanguageValidationResult result = catalog.validateLanguageExpression(null, "groovy", "4 * 3");
        assertTrue(result.isSuccess());
        assertEquals("4 * 3", result.getText());

        var code = """
                var a = 123;
                println a */ 2;
                """;
        result = catalog.validateLanguageExpression(null, "groovy", code);
        assertFalse(result.isSuccess());
        assertEquals(code, result.getText());
        assertEquals(23, result.getIndex());
        assertEquals("Unexpected input: '*' @ line 2, column 11.", result.getShortError());
    }

    @Test
    public void testValidateGroovyLanguagePlaceholder() {
        // CAMEL-24692: the groovy validation uses the same placeholder replacement as simple
        LanguageValidationResult result
                = catalog.validateLanguageExpression(null, "groovy", "request.body >= {{hot.threshold}}");
        assertTrue(result.isSuccess(), result.getError());
        assertEquals("request.body >= {{hot.threshold}}", result.getText());

        result = catalog.validateLanguageExpression(null, "groovy", "{{hot.threshold}}");
        assertTrue(result.isSuccess(), result.getError());

        result = catalog.validateLanguageExpression(null, "groovy", "request.body == '{{name}}'");
        assertTrue(result.isSuccess(), result.getError());
    }

    @Test
    public void testSpringCamelContext() {
        String xml = catalog.springSchemaAsXml();
        assertNotNull(xml);

        assertTrue(xml.contains("CamelContext using XML configuration"));
    }

    @Test
    public void testTransactedAndPolicyNoOutputs() {
        String json = catalog.modelJSonSchema("transacted");
        assertNotNull(json);
        assertTrue(json.contains("\"output\": false"));
        assertFalse(json.contains("\"outputs\":"));

        json = catalog.modelJSonSchema("policy");
        assertNotNull(json);
        assertTrue(json.contains("\"output\": false"));
        assertFalse(json.contains("\"outputs\":"));
    }

    @Test
    public void testValidateEndpointTwitterSpecial() {
        String uri = "twitter-search://java?{{%s}}";

        EndpointValidationResult result = catalog.validateEndpointProperties(uri);
        assertTrue(result.isSuccess());
    }

    @Test
    public void testValidateEndpointAlibabaFc() {
        String uri = "alibaba-fc:invokeFunction?endpoint=12345.cn-hangzhou.fc.aliyuncs.com";
        EndpointValidationResult result = catalog.validateEndpointProperties(uri);
        assertTrue(result.isSuccess(), result.summaryErrorMessage(false));

        uri = "alibaba-fc:invokeFunction?region=cn-hangzhou";
        result = catalog.validateEndpointProperties(uri);
        assertFalse(result.isSuccess());
        assertEquals("endpoint", result.getRequired().iterator().next());

        ComponentModel model = catalog.componentModel("alibaba-fc");
        assertTrue(model.getEndpointHeaders().stream().anyMatch(h -> "CamelAlibabaFcOperation".equals(h.getName())));
    }

    @Test
    public void testValidateEndpointAlibabaMns() {
        // only the producer uses operation and topicName
        String uri = "alibaba-mns:myQueue?region=cn-hangzhou&accountEndpoint=https://123456.mns.cn-hangzhou.aliyuncs.com"
                     + "&operation=sendMessage&topicName=myTopic";
        EndpointValidationResult result = catalog.validateEndpointProperties(uri, false, false, true);
        assertTrue(result.isSuccess(), result.summaryErrorMessage(false));

        result = catalog.validateEndpointProperties(uri, false, true, false);
        assertFalse(result.isSuccess());

        assertEquals(2, result.getNotConsumerOnly().size());
        assertTrue(result.getNotConsumerOnly().contains("operation"));
        assertTrue(result.getNotConsumerOnly().contains("topicName"));

        // only the consumer uses waitSeconds
        uri = "alibaba-mns:myQueue?region=cn-hangzhou&accountEndpoint=https://123456.mns.cn-hangzhou.aliyuncs.com"
              + "&waitSeconds=10";
        result = catalog.validateEndpointProperties(uri, false, true, false);
        assertTrue(result.isSuccess(), result.summaryErrorMessage(false));

        result = catalog.validateEndpointProperties(uri, false, false, true);
        assertFalse(result.isSuccess());

        assertEquals(1, result.getNotProducerOnly().size());
        assertTrue(result.getNotProducerOnly().contains("waitSeconds"));

        // both sides use the priority header
        Map<String, String> groups = new HashMap<>();
        catalog.componentModel("alibaba-mns").getEndpointHeaders().forEach(h -> groups.put(h.getName(), h.getGroup()));
        assertEquals("common", groups.get("CamelAlibabaMnsPriority"));
    }

    @Test
    public void testValidateApiEndpoint() {
        // there is a type converter that converts from and to to phone number
        String uri = "twilio:call/create?applicationSid=123&from=#555&to=#999";
        EndpointValidationResult result = catalog.validateEndpointProperties(uri);
        assertTrue(result.isSuccess());

        // there is a type converter that converts from and to to phone number
        uri = "twilio:call/create?applicationSid=123&from=#555&to=#999&unknown=true";
        result = catalog.validateEndpointProperties(uri);
        assertFalse(result.isSuccess());
        assertTrue(result.getUnknown().contains("unknown"));

        // call/fetcher does not have from and to parameters
        uri = "twilio:Call/Fetch?applicationSid=123&from=#555&to=#999";
        result = catalog.validateEndpointProperties(uri);
        assertFalse(result.isSuccess());
        assertTrue(result.getUnknown().contains("from"));
        assertTrue(result.getUnknown().contains("to"));

        uri = "zendesk:getTopicsByUser?user_id=123";
        result = catalog.validateEndpointProperties(uri);
        assertTrue(result.isSuccess());

        uri = "zendesk:GET_TOPICS_BY_USER?user_id=123";
        result = catalog.validateEndpointProperties(uri);
        assertTrue(result.isSuccess());

        uri = "zendesk:get-topics-by-user?user_id=123&unknown=true";
        result = catalog.validateEndpointProperties(uri);
        assertFalse(result.isSuccess());
        assertTrue(result.getUnknown().contains("unknown"));

        uri = "twilio:account/fetch";
        result = catalog.validateEndpointProperties(uri);
        assertTrue(result.isSuccess());
        uri = "twilio:account/fetch?pathSid=123";
        result = catalog.validateEndpointProperties(uri);
        assertTrue(result.isSuccess());

        uri = "twilio:account/update";
        result = catalog.validateEndpointProperties(uri);
        assertTrue(result.isSuccess());
        uri = "twilio:account/update?pathSid=123";
        result = catalog.validateEndpointProperties(uri);
        assertTrue(result.isSuccess());
        uri = "twilio:account/insert";
        result = catalog.validateEndpointProperties(uri);
        assertFalse(result.isSuccess());
        assertEquals(4, result.getEnumChoices("methodName").size());
        assertTrue(result.getEnumChoices("methodName").contains("create"));
        assertTrue(result.getEnumChoices("methodName").contains("fetch"));
        assertTrue(result.getEnumChoices("methodName").contains("read"));
        assertTrue(result.getEnumChoices("methodName").contains("update"));

        uri = "twilio:account/read?pathSid=123";
        result = catalog.validateEndpointProperties(uri);
        assertFalse(result.isSuccess());
    }

    @Test
    public void testValidateEndpointTimerDuration() {
        String uri = "timer:foo?period=5s";
        EndpointValidationResult result = catalog.validateEndpointProperties(uri);
        assertTrue(result.isSuccess());

        uri = "timer:foo?period=5p";
        result = catalog.validateEndpointProperties(uri);
        assertFalse(result.isSuccess());
        assertEquals("5p", result.getInvalidDuration().get("period"));
    }

    @Test
    public void testValidateEndpointAlibabaEventBridge() {
        String uri = "alibaba-eventbridge:putEvents?endpoint=12345.eventbridge.cn-hangzhou.aliyuncs.com";
        EndpointValidationResult result = catalog.validateEndpointProperties(uri);
        assertTrue(result.isSuccess(), result.summaryErrorMessage(false));

        uri = "alibaba-eventbridge:putEvents?region=cn-hangzhou";
        result = catalog.validateEndpointProperties(uri);
        assertFalse(result.isSuccess());
        assertEquals("endpoint", result.getRequired().iterator().next());

        ComponentModel model = catalog.componentModel("alibaba-eventbridge");
        assertTrue(model.getEndpointHeaders().stream().anyMatch(h -> "CamelAlibabaEventBridgeOperation".equals(h.getName())));
    }

    @Test
    public void testValidateEndpointHttpPropertyPlaceholder() {
        String uri = "http://api.openweathermap.org/data/2.5/weather?{{property.weatherUri}}";
        EndpointValidationResult result = catalog.validateEndpointProperties(uri);
        assertTrue(result.isSuccess());
        result = catalog.validateEndpointProperties(uri, true);
        assertTrue(result.isSuccess());

        // use incorrect style using ${ } as placeholder
        uri = "http://api.openweathermap.org/data/2.5/weather?${property.weatherUri}";
        result = catalog.validateEndpointProperties(uri);
        assertTrue(result.isSuccess());
        result = catalog.validateEndpointProperties(uri, true);
        assertFalse(result.isSuccess());
        assertEquals("${property.weatherUri}", result.getUnknown().iterator().next());
    }

    @Test
    public void testValidateEndpointJmsDefault() {
        String uri = "jms:cheese?maxMessagesPerTask=-1";

        EndpointValidationResult result = catalog.validateEndpointProperties(uri);
        assertTrue(result.isSuccess());
        assertEquals(1, result.getDefaultValues().size());
        assertEquals("-1", result.getDefaultValues().get("maxMessagesPerTask"));
    }

    @Test
    public void testValidateEndpointAlibabaSms() {
        String uri = "alibaba-sms:sendSms?endpoint=dysmsapi.aliyuncs.com";
        EndpointValidationResult result = catalog.validateEndpointProperties(uri);
        assertTrue(result.isSuccess(), result.summaryErrorMessage(false));

        uri = "alibaba-sms:sendSms?region=cn-hangzhou";
        result = catalog.validateEndpointProperties(uri);
        assertTrue(result.isSuccess(), result.summaryErrorMessage(false));

        ComponentModel model = catalog.componentModel("alibaba-sms");
        assertTrue(model.getEndpointHeaders().stream().anyMatch(h -> "CamelAlibabaSmsOperation".equals(h.getName())));
    }

    @Test
    public void testValidateEndpointAlibabaOss() {
        // a client that is set replaces the region and the AccessKey pair
        String uri = "alibaba-oss:myBucket?ossClient=#ossClient";
        EndpointValidationResult result = catalog.validateEndpointProperties(uri);
        assertTrue(result.isSuccess(), result.summaryErrorMessage(false));

        // serviceKeys replaces accessKey and secretKey
        uri = "alibaba-oss:myBucket?region=cn-hangzhou&serviceKeys=#serviceKeys";
        result = catalog.validateEndpointProperties(uri);
        assertTrue(result.isSuccess(), result.summaryErrorMessage(false));

        // the producer uses prefix and maxKeys for listObjects
        uri = "alibaba-oss:myBucket?operation=listObjects&prefix=logs/&maxKeys=100&ossClient=#ossClient";
        result = catalog.validateEndpointProperties(uri, false, false, true);
        assertTrue(result.isSuccess(), result.summaryErrorMessage(false));

        // the consumer uses prefix, but neither objectName nor maxKeys
        uri = "alibaba-oss:myBucket?prefix=logs/&objectName=a.txt&maxKeys=100&ossClient=#ossClient";
        result = catalog.validateEndpointProperties(uri, false, true, false);
        assertFalse(result.isSuccess());

        assertEquals(2, result.getNotConsumerOnly().size());
        assertTrue(result.getNotConsumerOnly().contains("objectName"));
        assertTrue(result.getNotConsumerOnly().contains("maxKeys"));

        // only the producer reads these six headers, and both sides set the key of the object
        Map<String, String> groups = new HashMap<>();
        catalog.componentModel("alibaba-oss").getEndpointHeaders().forEach(h -> groups.put(h.getName(), h.getGroup()));
        for (String name : List.of("Operation", "ObjectName", "SourceBucketName", "SourceObjectName", "Prefix", "MaxKeys")) {
            assertEquals("producer", groups.get("CamelAlibabaOss" + name), name);
        }
        assertEquals("common", groups.get("CamelAlibabaOssObjectKey"));
    }

    @Test
    public void testValidateEndpointConsumerOnly() {
        String uri = "file:inbox?bufferSize=4096&readLock=changed&delete=true";
        EndpointValidationResult result = catalog.validateEndpointProperties(uri, false, true, false);
        assertTrue(result.isSuccess());

        uri = "file:inbox?bufferSize=4096&readLock=changed&delete=true&fileExist=Append";
        result = catalog.validateEndpointProperties(uri, false, true, false);
        assertFalse(result.isSuccess());

        assertEquals("fileExist", result.getNotConsumerOnly().iterator().next());
    }

    @Test
    public void testValidateEndpointProducerOnly() {
        String uri = "file:outbox?bufferSize=4096&fileExist=Append";
        EndpointValidationResult result = catalog.validateEndpointProperties(uri, false, false, true);
        assertTrue(result.isSuccess());

        uri = "file:outbox?bufferSize=4096&fileExist=Append&delete=true";
        result = catalog.validateEndpointProperties(uri, false, false, true);
        assertFalse(result.isSuccess());

        assertEquals("delete", result.getNotProducerOnly().iterator().next());
    }

    @Test
    public void testValidateEndpointCxfSynchronous() {
        // the consumer and the producer of cxf use synchronous
        String uri = "cxf:bean:orderEndpoint?synchronous=true";
        EndpointValidationResult result = catalog.validateEndpointProperties(uri, false, true, false);
        assertTrue(result.isSuccess(), result.summaryErrorMessage(false));

        result = catalog.validateEndpointProperties(uri, false, false, true);
        assertTrue(result.isSuccess(), result.summaryErrorMessage(false));

        // only the producer uses defaultOperationName
        uri = "cxf:bean:orderEndpoint?synchronous=true&defaultOperationName=getOrder";
        result = catalog.validateEndpointProperties(uri, false, true, false);
        assertFalse(result.isSuccess());

        assertEquals(1, result.getNotConsumerOnly().size());
        assertTrue(result.getNotConsumerOnly().contains("defaultOperationName"));

        // the consumer and the producer of cxfrs use synchronous too
        uri = "cxfrs:bean:rsServer?synchronous=true";
        result = catalog.validateEndpointProperties(uri, false, true, false);
        assertTrue(result.isSuccess(), result.summaryErrorMessage(false));

        result = catalog.validateEndpointProperties(uri, false, false, true);
        assertTrue(result.isSuccess(), result.summaryErrorMessage(false));

        // the component options have the group advanced, with no side
        Map<String, String> groups = new HashMap<>();
        catalog.componentModel("cxf").getComponentOptions().forEach(o -> groups.put(o.getName(), o.getGroup()));
        assertEquals("advanced", groups.get("synchronous"));

        groups.clear();
        catalog.componentModel("cxfrs").getComponentOptions().forEach(o -> groups.put(o.getName(), o.getGroup()));
        assertEquals("advanced", groups.get("synchronous"));
    }

    @Test
    public void testValidateEndpointSpringWsConsumerOptions() {
        String uri = "spring-ws:action:http://example.com/GetFoo?endpointMapping=#wsaEndpointMapping"
                     + "&outputAction=http://example.com/GetFooResponse&faultAction=http://example.com/GetFooFault";
        EndpointValidationResult result = catalog.validateEndpointProperties(uri, false, true, false);
        assertTrue(result.isSuccess(), result.summaryErrorMessage(false));

        uri = "spring-ws:http://example.com/ws?outputAction=http://example.com/GetFooResponse"
              + "&faultAction=http://example.com/GetFooFault";
        result = catalog.validateEndpointProperties(uri, false, false, true);
        assertFalse(result.isSuccess());

        assertEquals(2, result.getNotProducerOnly().size());
        assertTrue(result.getNotProducerOnly().contains("outputAction"));
        assertTrue(result.getNotProducerOnly().contains("faultAction"));
    }

    @Test
    public void testValidateEndpointSpringWsLabelsAndType() {
        // both sides use messageSender
        String uri = "spring-ws:action:http://example.com/GetFoo?endpointMapping=#wsaEndpointMapping"
                     + "&messageSender=#messageSender";
        EndpointValidationResult result = catalog.validateEndpointProperties(uri, false, true, false);
        assertTrue(result.isSuccess(), result.summaryErrorMessage(false));

        // only the producer uses sslContextParameters
        uri = "spring-ws:action:http://example.com/GetFoo?endpointMapping=#wsaEndpointMapping"
              + "&sslContextParameters=#sslContextParameters";
        result = catalog.validateEndpointProperties(uri, false, true, false);
        assertFalse(result.isSuccess());

        assertEquals(1, result.getNotConsumerOnly().size());
        assertTrue(result.getNotConsumerOnly().contains("sslContextParameters"));

        uri = "spring-ws:http://example.com/ws?messageSender=#messageSender&sslContextParameters=#sslContextParameters";
        result = catalog.validateEndpointProperties(uri, false, false, true);
        assertTrue(result.isSuccess(), result.summaryErrorMessage(false));

        // the consumer sets the SOAP header too
        Map<String, String> groups = new HashMap<>();
        catalog.componentModel("spring-ws").getEndpointHeaders().forEach(h -> groups.put(h.getName(), h.getGroup()));
        assertEquals("common", groups.get("CamelSpringWebserviceSoapHeader"));

        // the endpoint uri takes the type soapaction, which is not the name of the enum constant
        uri = "spring-ws:soapaction:urn:GetFoo?endpointMapping=#endpointMapping";
        result = catalog.validateEndpointProperties(uri);
        assertTrue(result.isSuccess(), result.summaryErrorMessage(false));
    }

    @Test
    public void testSpringWsEndpointPropertiesConsumer() throws Exception {
        // a path that starts with a type prefix is the type and the lookupKey (the rest, which may contain colons)
        Map<String, String> map = catalog.endpointProperties("spring-ws:soapaction:urn:GetFoo");
        assertEquals(2, map.size());
        assertEquals("soapaction", map.get("type"));
        assertEquals("urn:GetFoo", map.get("lookupKey"));

        map = catalog.endpointProperties("spring-ws:beanname:myDispatcher");
        assertEquals(2, map.size());
        assertEquals("beanname", map.get("type"));
        assertEquals("myDispatcher", map.get("lookupKey"));

        map = catalog.endpointProperties("spring-ws:rootqname:{http://example.com/}GetFoo?endpointMapping=#m");
        assertEquals(3, map.size());
        assertEquals("rootqname", map.get("type"));
        assertEquals("{http://example.com/}GetFoo", map.get("lookupKey"));
        assertEquals("#m", map.get("endpointMapping"));

        map = catalog.endpointProperties("spring-ws:action:http://example.com/GetFoo?endpointMapping=#m");
        assertEquals("action", map.get("type"));
        assertEquals("http://example.com/GetFoo", map.get("lookupKey"));
        assertNull(map.get("webServiceEndpointUri"));

        map = catalog.endpointProperties("spring-ws:xpathresult:abc?expression=//foo&endpointMapping=#m");
        assertEquals("xpathresult", map.get("type"));
        assertEquals("abc", map.get("lookupKey"));
        assertEquals("//foo", map.get("expression"));

        // the type prefix is case-insensitive, as in the component
        map = catalog.endpointProperties("spring-ws:SoapAction:urn:GetFoo");
        assertEquals("SoapAction", map.get("type"));
        assertEquals("urn:GetFoo", map.get("lookupKey"));

        // a placeholder in the lookupKey
        map = catalog.endpointProperties("spring-ws:uripath:{{env:WS_PATH:/ws/foo}}");
        assertEquals("uripath", map.get("type"));
        assertEquals("{{env:WS_PATH:/ws/foo}}", map.get("lookupKey"));
    }

    @Test
    public void testSpringWsEndpointPropertiesProducer() throws Exception {
        // a path that does not start with a type prefix is the address of the producer
        Map<String, String> map = catalog.endpointProperties("spring-ws:http://localhost/ws");
        assertEquals(1, map.size());
        assertEquals("http://localhost/ws", map.get("webServiceEndpointUri"));

        map = catalog.endpointProperties("spring-ws:http://localhost:8080/ws");
        assertEquals(1, map.size());
        assertEquals("http://localhost:8080/ws", map.get("webServiceEndpointUri"));

        map = catalog.endpointProperties("spring-ws:https://host:8443/a/b?soapAction=x");
        assertEquals(2, map.size());
        assertEquals("https://host:8443/a/b", map.get("webServiceEndpointUri"));
        assertEquals("x", map.get("soapAction"));

        map = catalog.endpointProperties("spring-ws:{{env:WS_URL:http://localhost:8080/ws}}");
        assertEquals(1, map.size());
        assertEquals("{{env:WS_URL:http://localhost:8080/ws}}", map.get("webServiceEndpointUri"));
    }

    @Test
    public void testSpringWsValidateEndpointProperties() {
        // the port of the address is not taken as the lookupKey, and the scheme of the address not as the type
        EndpointValidationResult result = catalog.validateEndpointProperties("spring-ws:http://localhost:8080/ws");
        assertTrue(result.isSuccess(), result.summaryErrorMessage(false));

        result = catalog.validateEndpointProperties("spring-ws:https://host:8443/a/b?soapAction=x", false, false, true);
        assertTrue(result.isSuccess(), result.summaryErrorMessage(false));

        result = catalog.validateEndpointProperties("spring-ws:rootqname:{http://example.com/}GetFoo?endpointMapping=#m",
                false, true, false);
        assertTrue(result.isSuccess(), result.summaryErrorMessage(false));

        result = catalog.validateEndpointProperties("spring-ws:beanname:myDispatcher", false, true, false);
        assertTrue(result.isSuccess(), result.summaryErrorMessage(false));

        // a producer option on a consumer uri is still reported
        result = catalog.validateEndpointProperties("spring-ws:soapaction:urn:GetFoo?endpointMapping=#m&soapAction=x",
                false, true, false);
        assertFalse(result.isSuccess());
        assertTrue(result.getNotConsumerOnly().contains("soapAction"));
    }

    @Test
    public void testSpringWsAsEndpointUriRoundTrip() throws Exception {
        String[] uris = {
                "spring-ws:rootqname:{http://example.com/}GetFoo?endpointMapping=#m",
                "spring-ws:soapaction:urn:GetFoo",
                "spring-ws:beanname:myDispatcher",
                "spring-ws:xpathresult:abc?expression=//foo&endpointMapping=#m",
                "spring-ws:action:http://example.com/GetFoo?endpointMapping=#m",
                "spring-ws:http://localhost/ws",
                "spring-ws:http://localhost:8080/ws",
                "spring-ws:https://host:8443/a/b?soapAction=x" };
        for (String uri : uris) {
            Map<String, String> map = catalog.endpointProperties(uri);
            assertEquals(uri, catalog.asEndpointUri("spring-ws", map, false));
        }

        // build from the options
        Map<String, String> map = new LinkedHashMap<>();
        map.put("type", "soapaction");
        map.put("lookupKey", "urn:GetFoo");
        map.put("endpointMapping", "#m");
        assertEquals("spring-ws:soapaction:urn:GetFoo?endpointMapping=#m", catalog.asEndpointUri("spring-ws", map, false));

        map = new LinkedHashMap<>();
        map.put("webServiceEndpointUri", "http://localhost:8080/ws");
        map.put("soapAction", "x");
        assertEquals("spring-ws:http://localhost:8080/ws?soapAction=x", catalog.asEndpointUri("spring-ws", map, false));
    }

    @Test
    public void testNettyHttpDynamicToIssue() throws Exception {
        String uri = "netty-http:http://10.192.1.10:8080/client/alerts/summary?throwExceptionOnFailure=false";
        Map<String, String> params = catalog.endpointProperties(uri);
        params.remove("path");
        params.remove("throwExceptionOnFailure");

        String resolved = catalog.asEndpointUri("netty-http", params, false);
        assertEquals("netty-http:http://10.192.1.10:8080", resolved);

        // another example with dash in hostname
        uri = "netty-http:http://a-b-c.hostname.tld:8080/anything";
        params = catalog.endpointProperties(uri);
        resolved = catalog.asEndpointUri("netty-http", params, false);
        assertEquals("netty-http:http://a-b-c.hostname.tld:8080/anything", resolved);
    }

    @Test
    public void testValidateMultiEnum() {
        // CAMEL-25739: an option that takes several of its enum values, separated by comma
        EndpointValidationResult result = catalog.validateEndpointProperties("ehcache:orders?eventTypes=CREATED,UPDATED");
        assertTrue(result.isSuccess(), result.summaryErrorMessage(false));
        result = catalog.validateEndpointProperties("jcache:orders?filteredEvents=CREATED,REMOVED");
        assertTrue(result.isSuccess(), result.summaryErrorMessage(false));
        result = catalog.validateEndpointProperties("coap://localhost:5683/orders?coapMethodRestrict=GET,POST");
        assertTrue(result.isSuccess(), result.summaryErrorMessage(false));

        // the value that is not one of them is reported
        result = catalog.validateEndpointProperties("ehcache:orders?eventTypes=CREATED,FOO");
        assertFalse(result.isSuccess());
        assertEquals("FOO", result.getInvalidEnum().get("eventTypes"));

        // an option that takes one value does not take a list
        result = catalog.validateEndpointProperties("consul:kv?action=PUT,GET_VALUE");
        assertFalse(result.isSuccess());
        assertEquals("PUT,GET_VALUE", result.getInvalidEnum().get("action"));

        // spaces around the commas are allowed
        ConfigurationPropertiesValidationResult config
                = catalog.validateConfigurationProperty("camel.component.ehcache.event-types=CREATED, UPDATED");
        assertTrue(config.isSuccess(), config.summaryErrorMessage(false, false, false));
        config = catalog.validateConfigurationProperty("camel.component.ehcache.event-types=CREATED, FOO");
        assertFalse(config.isSuccess());
        assertEquals("FOO", config.getInvalidEnum().get("camel.component.ehcache.event-types"));
    }

    @Test
    public void testValidateConfigurationPropertyComponent() {
        String text = "camel.component.seda.queueSize=1234";
        ConfigurationPropertiesValidationResult result = catalog.validateConfigurationProperty(text);
        assertTrue(result.isSuccess());

        text = "camel.component.seda.queue-size=1234";
        result = catalog.validateConfigurationProperty(text);
        assertTrue(result.isSuccess());

        text = "camel.component.seda.queuesize=1234";
        result = catalog.validateConfigurationProperty(text);
        assertTrue(result.isSuccess());

        text = "camel.component.seda.queueSize=abc";
        result = catalog.validateConfigurationProperty(text);
        assertFalse(result.isSuccess());
        assertEquals("abc", result.getInvalidInteger().get("camel.component.seda.queueSize"));

        text = "camel.component.seda.foo=abc";
        result = catalog.validateConfigurationProperty(text);
        assertFalse(result.isSuccess());
        assertTrue(result.getUnknown().contains("camel.component.seda.foo"));

        text = "camel.component.jms.acknowledgementModeName=abc";
        result = catalog.validateConfigurationProperty(text);
        assertFalse(result.isSuccess());
        assertEquals("abc", result.getInvalidEnum().get("camel.component.jms.acknowledgementModeName"));
        List<String> list = result.getEnumChoices("camel.component.jms.acknowledgementModeName");
        assertEquals(4, list.size());
        assertEquals("SESSION_TRANSACTED", list.get(0));
        assertEquals("CLIENT_ACKNOWLEDGE", list.get(1));
        assertEquals("AUTO_ACKNOWLEDGE", list.get(2));
        assertEquals("DUPS_OK_ACKNOWLEDGE", list.get(3));
    }

    @Test
    public void testValidateConfigurationPropertyLanguage() {
        // the options of the language itself, not of its expressions
        String text = "camel.language.quickjs.engineMaxMemory=134217728";
        ConfigurationPropertiesValidationResult result = catalog.validateConfigurationProperty(text);
        assertTrue(result.isSuccess());

        text = "camel.language.quickjs.engine-max-evaluations=100000";
        result = catalog.validateConfigurationProperty(text);
        assertTrue(result.isSuccess());

        text = "camel.language.quickjs.engineMaxMemory=abc";
        result = catalog.validateConfigurationProperty(text);
        assertFalse(result.isSuccess());
        assertEquals("abc", result.getInvalidInteger().get("camel.language.quickjs.engineMaxMemory"));

        text = "camel.language.jsonpath.options=SUPPRESS_EXCEPTIONS,ALWAYS_RETURN_LIST";
        result = catalog.validateConfigurationProperty(text);
        assertTrue(result.isSuccess());

        text = "camel.language.jsonpath.options=SUPPRESS_EXCEPTIONS,NO_SUCH_OPTION";
        result = catalog.validateConfigurationProperty(text);
        assertFalse(result.isSuccess());
        assertTrue(result.getInvalidEnum().containsKey("camel.language.jsonpath.options"));

        text = "camel.language.xpath.resultQName=NUMBER";
        result = catalog.validateConfigurationProperty(text);
        assertTrue(result.isSuccess());

        text = "camel.language.xpath.xpathFactory=#myFactory";
        result = catalog.validateConfigurationProperty(text);
        assertTrue(result.isSuccess());

        // an option of an expression cannot be set on the language, and fails at startup
        text = "camel.language.simple.trim=false";
        result = catalog.validateConfigurationProperty(text);
        assertFalse(result.isSuccess());
        assertTrue(result.getUnknown().contains("camel.language.simple.trim"));

        text = "camel.language.tokenize.token=;";
        result = catalog.validateConfigurationProperty(text);
        assertFalse(result.isSuccess());
        assertTrue(result.getUnknown().contains("camel.language.tokenize.token"));

        text = "camel.language.quickjs.resultType=java.lang.String";
        result = catalog.validateConfigurationProperty(text);
        assertFalse(result.isSuccess());
        assertTrue(result.getUnknown().contains("camel.language.quickjs.resultType"));

        text = "camel.language.quickjs.foo=abc";
        result = catalog.validateConfigurationProperty(text);
        assertFalse(result.isSuccess());
        assertTrue(result.getUnknown().contains("camel.language.quickjs.foo"));
    }

    @Test
    public void testValidateConfigurationPropertyDataformat() {
        String text = "camel.dataformat.bindyCsv.type=csv";
        ConfigurationPropertiesValidationResult result = catalog.validateConfigurationProperty(text);
        assertTrue(result.isSuccess());

        text = "camel.dataformat.bindyCsv.locale=us";
        result = catalog.validateConfigurationProperty(text);
        assertTrue(result.isSuccess());

        text = "camel.dataformat.bindyCsv.allowEmptyStream=abc";
        result = catalog.validateConfigurationProperty(text);
        assertFalse(result.isSuccess());
        assertEquals("abc", result.getInvalidBoolean().get("camel.dataformat.bindyCsv.allowEmptyStream"));

        text = "camel.dataformat.bindyCsv.foo=abc";
        result = catalog.validateConfigurationProperty(text);
        assertFalse(result.isSuccess());
        assertTrue(result.getUnknown().contains("camel.dataformat.bindyCsv.foo"));

        text = "camel.dataformat.bindyCsv.type=abc";
        result = catalog.validateConfigurationProperty(text);
        assertFalse(result.isSuccess());
        assertEquals("abc", result.getInvalidEnum().get("camel.dataformat.bindyCsv.type"));
        List<String> list = result.getEnumChoices("camel.dataformat.bindyCsv.type");
        assertEquals(3, list.size());
        assertEquals("Csv", list.get(0));
        assertEquals("Fixed", list.get(1));
        assertEquals("KeyValue", list.get(2));
    }

    @Test
    public void testValidateConfigurationPropertyComponentQuartz() {
        String text = "camel.component.quartz.auto-start-scheduler=true";
        ConfigurationPropertiesValidationResult result = catalog.validateConfigurationProperty(text);
        assertTrue(result.isSuccess());

        text = "camel.component.quartz.properties=#myProp";
        result = catalog.validateConfigurationProperty(text);
        assertTrue(result.isSuccess());

        text = "camel.component.quartz.properties=123";
        result = catalog.validateConfigurationProperty(text);
        assertFalse(result.isSuccess());

        text = "camel.component.quartz.properties.foo=123";
        result = catalog.validateConfigurationProperty(text);
        assertTrue(result.isSuccess());

        text = "camel.component.quartz.properties.bar=true";
        result = catalog.validateConfigurationProperty(text);
        assertTrue(result.isSuccess());

        text = "camel.component.quartz.properties[0]=yes";
        result = catalog.validateConfigurationProperty(text);
        assertTrue(result.isSuccess());

        text = "camel.component.quartz.properties[1]=no";
        result = catalog.validateConfigurationProperty(text);
        assertTrue(result.isSuccess());

        text = "camel.component.quartz.properties[foo]=abc";
        result = catalog.validateConfigurationProperty(text);
        assertTrue(result.isSuccess());

        text = "camel.component.quartz.properties[foo].beer=yes";
        result = catalog.validateConfigurationProperty(text);
        assertTrue(result.isSuccess());

        text = "camel.component.quartz.properties[foo].drink=no";
        result = catalog.validateConfigurationProperty(text);
        assertTrue(result.isSuccess());
    }

    @Test
    public void testValidateConfigurationPropertyMain() {
        String text = "camel.main.allow-use-original-message=true";
        ConfigurationPropertiesValidationResult result = catalog.validateConfigurationProperty(text);
        assertTrue(result.isSuccess());

        // spaces around
        text = "camel.main.allow-use-original-message = true";
        result = catalog.validateConfigurationProperty(text);
        assertTrue(result.isSuccess());
        text = "camel.main.allow-use-original-message= true";
        result = catalog.validateConfigurationProperty(text);
        assertTrue(result.isSuccess());
        text = "camel.main.allow-use-original-message =true";
        result = catalog.validateConfigurationProperty(text);
        assertTrue(result.isSuccess());
        text = "camel.main.allow-use-original-message  =   true";
        result = catalog.validateConfigurationProperty(text);
        assertTrue(result.isSuccess());

        text = "camel.main.allow-use-original-message=abc";
        result = catalog.validateConfigurationProperty(text);
        assertFalse(result.isSuccess());
        assertEquals("abc", result.getInvalidBoolean().get("camel.main.allow-use-original-message"));

        text = "camel.main.foo=abc";
        result = catalog.validateConfigurationProperty(text);
        assertFalse(result.isSuccess());
        assertTrue(result.getUnknown().contains("camel.main.foo"));

        text = "camel.resilience4j.minimum-number-of-calls=123";
        result = catalog.validateConfigurationProperty(text);
        assertTrue(result.isSuccess());

        text = "camel.resilience4j.minimum-number-of-calls=abc";
        result = catalog.validateConfigurationProperty(text);
        assertFalse(result.isSuccess());
        assertEquals("abc", result.getInvalidInteger().get("camel.resilience4j.minimum-number-of-calls"));

        text = "camel.resilience4j.slow-call-rate-threshold=12.5";
        result = catalog.validateConfigurationProperty(text);
        assertTrue(result.isSuccess());

        text = "camel.resilience4j.slow-call-rate-threshold=12x5";
        result = catalog.validateConfigurationProperty(text);
        assertFalse(result.isSuccess());
        assertEquals("12x5", result.getInvalidNumber().get("camel.resilience4j.slow-call-rate-threshold"));

        text = "camel.faulttolerance.timeoutDuration=5000";
        result = catalog.validateConfigurationProperty(text);
        assertTrue(result.isSuccess());

        text = "camel.lra.coordinatorUrl=foobar";
        result = catalog.validateConfigurationProperty(text);
        assertTrue(result.isSuccess());

        text = "camel.threadpool.maxQueueSize=123";
        result = catalog.validateConfigurationProperty(text);
        assertTrue(result.isSuccess());

        text = "camel.threadpool.maxQueueSize=12x5";
        result = catalog.validateConfigurationProperty(text);
        assertFalse(result.isSuccess());
        assertEquals("12x5", result.getInvalidInteger().get("camel.threadpool.maxQueueSize"));

        text = "camel.health.routesEnabled=abc";
        result = catalog.validateConfigurationProperty(text);
        assertFalse(result.isSuccess());
        assertEquals("abc", result.getInvalidBoolean().get("camel.health.routesEnabled"));
    }

    @Test
    public void testValidateConfigurationPropertyMainMap() {
        String text = "camel.rest.api-properties=#foo";
        ConfigurationPropertiesValidationResult result = catalog.validateConfigurationProperty(text);
        assertTrue(result.isSuccess());

        text = "camel.rest.api-properties=bar";
        result = catalog.validateConfigurationProperty(text);
        assertFalse(result.isSuccess());
        assertEquals("bar", result.getInvalidMap().get("camel.rest.api-properties"));

        text = "camel.rest.api-properties.foo=abc";
        result = catalog.validateConfigurationProperty(text);
        assertTrue(result.isSuccess());

        text = "camel.rest.api-properties.bar=123";
        result = catalog.validateConfigurationProperty(text);
        assertTrue(result.isSuccess());

        text = "camel.rest.api-properties.beer=yes";
        result = catalog.validateConfigurationProperty(text);
        assertTrue(result.isSuccess());

        text = "camel.rest.api-properties[drink]=no";
        result = catalog.validateConfigurationProperty(text);
        assertTrue(result.isSuccess());
    }

    @Test
    public void testValidateConfigurationPropertyNestedGroup() {
        // camel.vault.aws.* is a nested group (3-segment prefix) — the catalog
        // must recognise the group and validate the option name after the third dot.
        String text = "camel.vault.aws.accessKey=AKIA1234";
        ConfigurationPropertiesValidationResult result = catalog.validateConfigurationProperty(text);
        assertTrue(result.isSuccess());
        assertTrue(result.isAccepted());

        text = "camel.vault.aws.region=us-east-1";
        result = catalog.validateConfigurationProperty(text);
        assertTrue(result.isSuccess());
        assertTrue(result.isAccepted());

        // invented option under the nested group must be accepted (group is known) but invalid
        text = "camel.vault.aws.inventedOption=foo";
        result = catalog.validateConfigurationProperty(text);
        assertFalse(result.isSuccess());
        assertTrue(result.isAccepted());
        assertTrue(result.getUnknown().contains("camel.vault.aws.inventedOption"));
    }

    @Test
    public void testValidateConfigurationPropertyNestedGroupInGroup() {
        // camel.security.jasypt.* is a group nested in the group camel.security, so the most specific group is used
        String text = "camel.security.jasypt.password=sysenv:CAMEL_ENCRYPTION_PASSWORD";
        ConfigurationPropertiesValidationResult result = catalog.validateConfigurationProperty(text);
        assertTrue(result.isSuccess());
        assertTrue(result.isAccepted());

        text = "camel.security.jasypt.random-iv-generator-algorithm=SHA1PRNG";
        result = catalog.validateConfigurationProperty(text);
        assertTrue(result.isSuccess());

        text = "camel.security.jasypt.earlyDecryptionEnabled=abc";
        result = catalog.validateConfigurationProperty(text);
        assertFalse(result.isSuccess());
        assertEquals("abc", result.getInvalidBoolean().get("camel.security.jasypt.earlyDecryptionEnabled"));

        text = "camel.security.jasypt.pasword=secret";
        result = catalog.validateConfigurationProperty(text);
        assertFalse(result.isSuccess());
        assertTrue(result.isAccepted());
        assertTrue(result.getUnknown().contains("camel.security.jasypt.pasword"));

        // the options of camel.security itself
        text = "camel.security.policy=fail";
        result = catalog.validateConfigurationProperty(text);
        assertTrue(result.isSuccess());

        text = "camel.security.inventedOption=foo";
        result = catalog.validateConfigurationProperty(text);
        assertFalse(result.isSuccess());
        assertTrue(result.getUnknown().contains("camel.security.inventedOption"));
    }

    @Test
    public void testValidateConfigurationPropertyDashedGroupName() {
        // The metadata group is "camel.errorRegistry" — the dashed form
        // "camel.error-registry" must be accepted and validated.
        String text = "camel.error-registry.enabled=true";
        ConfigurationPropertiesValidationResult result = catalog.validateConfigurationProperty(text);
        assertTrue(result.isSuccess());
        assertTrue(result.isAccepted());

        text = "camel.error-registry.maximumEntries=100";
        result = catalog.validateConfigurationProperty(text);
        assertTrue(result.isSuccess());
        assertTrue(result.isAccepted());

        text = "camel.ai-observability.enabled=true";
        result = catalog.validateConfigurationProperty(text);
        assertTrue(result.isSuccess());
        assertTrue(result.isAccepted());
    }

    @Test
    public void testValidateConfigurationPropertyServerInventedOption() {
        // camel.server.* is a known group — a real option must pass,
        // and an invented option must fail validation.
        String text = "camel.server.port=9999";
        ConfigurationPropertiesValidationResult result = catalog.validateConfigurationProperty(text);
        assertTrue(result.isSuccess());
        assertTrue(result.isAccepted());

        text = "camel.server.inventedOption=foo";
        result = catalog.validateConfigurationProperty(text);
        assertFalse(result.isSuccess());
        assertTrue(result.isAccepted());
        assertTrue(result.getUnknown().contains("camel.server.inventedOption"));
    }

    @Test
    public void validateEnvVariableInSyntax() {
        EndpointValidationResult result
                = catalog.validateEndpointProperties("ftp:foo-bar.{{env:NAMESPACE}}.svc.cluster.local/samples");
        assertTrue(result.isSuccess());

        result = catalog.validateEndpointProperties("ftp:foo-bar/samples?connectTimeout={{env:TIMEOUT}}");
        assertTrue(result.isSuccess());
    }

    @Test
    public void modelFromMavenGAV() {
        ArtifactModel<?> am = catalog.modelFromMavenGAV("org.apache.camel", "camel-ftp", catalog.getCatalogVersion());
        Assertions.assertInstanceOf(ComponentModel.class, am);
        Assertions.assertEquals("Upload files to and download files from FTP servers.", am.getDescription());

        am = catalog.modelFromMavenGAV("org.apache.camel", "camel-jq", catalog.getCatalogVersion());
        Assertions.assertInstanceOf(LanguageModel.class, am);
        Assertions.assertEquals("Evaluates a JQ expression against a JSON message body", am.getDescription());

        am = catalog.modelFromMavenGAV("org.apache.camel", "camel-bindy", catalog.getCatalogVersion());
        Assertions.assertInstanceOf(DataFormatModel.class, am);
        Assertions.assertEquals("Marshal and unmarshal between POJOs and Comma separated values (CSV) format using Camel Bindy",
                am.getDescription());

        am = catalog.modelFromMavenGAV("org.apache.camel", "camel-unknown", catalog.getCatalogVersion());
        Assertions.assertNull(am);

        am = catalog.modelFromMavenGAV("org.apache.camel", "camel-jms", null);
        Assertions.assertInstanceOf(ComponentModel.class, am);
        Assertions.assertEquals("Send and receive messages to/from JMS message brokers.", am.getDescription());
    }

    @Test
    public void loadFooResourceWithBarKind() throws IOException {
        InputStream is = catalog.loadResource("bar", "foo.txt");
        Assertions.assertNotNull(is);

        String content = new String(is.readAllBytes(), StandardCharsets.UTF_8);
        Assertions.assertEquals("Hello Camel", content);
    }

    @Test
    public void loadNotExistingResource() {
        InputStream is = catalog.loadResource("bar", "not_exists");
        Assertions.assertNull(is);
    }

    @Test
    public void camelReleases() {
        List<ReleaseModel> list = catalog.camelReleases();
        Assertions.assertTrue(list.size() > 100);

        ReleaseModel rel = list.stream().filter(r -> r.getVersion().equals("3.20.1")).findFirst().orElse(null);
        Assertions.assertNotNull(rel);
        Assertions.assertEquals("3.20.1", rel.getVersion());
        Assertions.assertEquals("2023-01-07", rel.getDate());
        Assertions.assertEquals("2023-12-21", rel.getEol());
        Assertions.assertEquals("lts", rel.getKind());

        rel = list.get(0);
        Assertions.assertEquals("1.0.0", rel.getVersion());
        Assertions.assertEquals("2007-07-02", rel.getDate());
        Assertions.assertEquals("legacy", rel.getKind());
        Assertions.assertEquals("1.5", rel.getJdk());
    }

    @Test
    public void camelQuarkusReleases() {
        List<ReleaseModel> list = catalog.camelQuarkusReleases();
        Assertions.assertTrue(list.size() > 20);

        ReleaseModel rel = list.stream().filter(r -> r.getVersion().equals("2.13.2")).findFirst().orElse(null);
        Assertions.assertNotNull(rel);
        Assertions.assertEquals("2.13.2", rel.getVersion());
        Assertions.assertEquals("2022-12-16", rel.getDate());
        Assertions.assertEquals("2023-07-06", rel.getEol());
        Assertions.assertEquals("lts", rel.getKind());
        Assertions.assertEquals("11", rel.getJdk());
    }

    @Test
    public void camelSecurityAdvisories() {
        List<SecurityAdvisoryModel> list = catalog.camelSecurityAdvisories();
        Assertions.assertTrue(list.size() > 70);

        // oldest advisory first
        SecurityAdvisoryModel advisory = list.get(0);
        Assertions.assertEquals("CVE-2013-4330", advisory.getCve());
        Assertions.assertEquals("CRITICAL", advisory.getSeverity());

        advisory = list.stream().filter(a -> a.getCve().equals("CVE-2025-27636")).findFirst().orElse(null);
        Assertions.assertNotNull(advisory);
        Assertions.assertEquals("MEDIUM", advisory.getSeverity());
        Assertions.assertTrue(advisory.getAffected().contains("4.10.0 before 4.10.2"));
        Assertions.assertTrue(advisory.getFixed().contains("4.10.2"));
        Assertions.assertEquals("https://camel.apache.org/security/CVE-2025-27636.html", advisory.getUrl());
        Assertions.assertTrue(advisory.getComponents().contains("camel-bean"));
    }

    @Test
    public void camelUpgradeGuideEntries() {
        List<UpgradeGuideEntryModel> list = catalog.camelUpgradeGuideEntries();
        Assertions.assertTrue(list.size() > 2500);
        // the oldest guide first
        Assertions.assertEquals("4.1", list.get(0).getGuide());
        Assertions.assertEquals(list.size(), list.stream().map(UpgradeGuideEntryModel::getId).distinct().count());

        String id = "4.21/camel-github2-producer-header-names-renamed";
        UpgradeGuideEntryModel entry = list.stream().filter(e -> id.equals(e.getId())).findFirst().orElse(null);
        Assertions.assertNotNull(entry);
        Assertions.assertEquals(id, entry.getChange());
        Assertions.assertEquals("4.20", entry.getFrom());
        Assertions.assertEquals("4.21", entry.getTo());
        Assertions.assertEquals(List.of("camel-github2"), entry.getComponents());
        Assertions.assertEquals("change", entry.getKind());
        Assertions.assertEquals("breaking", entry.getImpact());
        Assertions.assertTrue(entry.isBreaking());
        Assertions.assertTrue(entry.getText().contains("| Constant | Previous value | New value |"));
        Assertions.assertTrue(entry.getUrl().endsWith("#_camel_github2_producer_header_names_renamed"));

        // each change of a backport is an entry of the catalog
        Set<String> ids = list.stream().map(UpgradeGuideEntryModel::getId).collect(Collectors.toSet());
        Assertions.assertTrue(list.stream().allMatch(e -> ids.contains(e.getChange())));
    }

    @Test
    public void chaosModel() {
        String json = catalog.chaosModelJSon();
        Assertions.assertNotNull(json);

        JsonObject chaos = JsonMapper.deserialize(json).getJsonObject("chaos");
        Assertions.assertNotNull(chaos);
        Assertions.assertFalse(chaos.getCollection("faults").isEmpty());
        Assertions.assertFalse(chaos.getCollection("recipes").isEmpty());
    }

    @Test
    public void patternRecipesResource() {
        String json = catalog.patternRecipesJSon();
        assertNotNull(json, "Pattern recipes must be available through CamelCatalog");

        JsonObject patternRecipes = JsonMapper.deserialize(json);
        assertNotNull(patternRecipes);
        assertEquals("1", String.valueOf(patternRecipes.get("schemaVersion")));
        assertNotNull(patternRecipes.getString("description"));

        Collection<?> recipes = patternRecipes.getCollection("recipes");
        assertNotNull(recipes);
        assertFalse(recipes.isEmpty(), "The recipes catalog must not be empty");

        Set<String> ids = new HashSet<>();
        for (Object value : recipes) {
            assertTrue(value instanceof JsonObject, "Each recipe must be a JSON object");

            JsonObject recipe = (JsonObject) value;
            String id = recipe.getString("id");

            assertNotNull(id, "Each recipe must have an id");
            assertTrue(ids.add(id), "Duplicate recipe id: " + id);
            assertNotNull(recipe.getString("name"), id + " needs a name");
            assertNotNull(recipe.getString("problem"), id + " needs a problem statement");

            assertNotNull(recipe.getCollection("components"), id + " needs components");
            assertNotNull(recipe.getCollection("eips"), id + " needs EIPs");
            assertNotNull(recipe.getCollection("recommendedOptions"), id + " needs recommendedOptions");
            assertNotNull(recipe.getCollection("pitfalls"), id + " needs pitfalls");
            Object rawExamples = recipe.get("examples");
            assertTrue(rawExamples == null || rawExamples instanceof Collection<?>,
                    id + " examples must be an array when present");
            if (rawExamples instanceof Collection<?> examples && !examples.isEmpty()) {
                for (Object exampleValue : examples) {
                    assertTrue(exampleValue instanceof JsonObject, id + " example entries must be objects");
                    JsonObject example = (JsonObject) exampleValue;
                    assertNotNull(example.getString("repository"), id + " example needs repository");
                    assertNotNull(example.getString("path"), id + " example needs path");
                    assertNotNull(example.getString("url"), id + " example needs url");
                    assertNotNull(example.getString("coverage"), id + " example needs coverage");
                    if (example.get("note") != null) {
                        assertTrue(example.get("note") instanceof String, id + " example note must be a string");
                    }
                }
            } else {
                assertNotNull(recipe.getString("exampleAvailability"),
                        id + " needs examples or an exampleAvailability explanation");
            }
            if (recipe.get("exampleAvailability") != null) {
                assertTrue(recipe.get("exampleAvailability") instanceof String,
                        id + " exampleAvailability must be a string");
            }

            Object primaryEip = recipe.get("primaryEip");
            if (primaryEip != null) {
                assertTrue(primaryEip instanceof String, id + " primaryEip must be a string");
                assertNotNull(catalog.eipModel((String) primaryEip),
                        id + " primaryEip must resolve through the Camel Catalog");
            }

            Object adaptationGuidance = recipe.get("adaptationGuidance");
            if (adaptationGuidance != null) {
                assertTrue(adaptationGuidance instanceof Collection<?>,
                        id + " adaptationGuidance must be an array");
                for (Object guidance : (Collection<?>) adaptationGuidance) {
                    assertTrue(guidance instanceof String, id + " adaptationGuidance entries must be strings");
                }
            }

            Object transportVariants = recipe.get("transportVariants");
            if (transportVariants != null) {
                assertTrue(transportVariants instanceof Collection<?>,
                        id + " transportVariants must be an array");
                for (Object variantValue : (Collection<?>) transportVariants) {
                    assertTrue(variantValue instanceof JsonObject, id + " transport variants must be objects");
                    JsonObject variant = (JsonObject) variantValue;
                    assertNotNull(variant.getString("id"), id + " transport variant needs id");
                    assertNotNull(variant.getString("component"), id + " transport variant needs component");
                    assertNotNull(variant.getString("description"), id + " transport variant needs description");
                    Object variantRoute = variant.get("exampleRoute");
                    if (variantRoute != null) {
                        assertTrue(variantRoute instanceof JsonObject,
                                id + " transport variant exampleRoute must be an object");
                        JsonObject route = (JsonObject) variantRoute;
                        assertNotNull(route.getString("dsl"), id + " transport variant route needs dsl");
                        String routeSource = route.getString("source");
                        assertNotNull(routeSource, id + " transport variant route needs source");
                        assertFalse(routeSource.isBlank(), id + " transport variant route source must not be empty");
                    }
                }
            }

            JsonObject route = recipe.getJsonObject("exampleRoute");
            assertNotNull(route, id + " needs exampleRoute");
            assertEquals("yaml", route.getString("dsl"), id + " must use YAML DSL");

            String source = route.getString("source");
            assertNotNull(source, id + " needs YAML source");
            assertFalse(source.isBlank(), id + " YAML source must not be empty");
            Collection<?> referenceDocs = recipe.getCollection("referenceDocs");
            if (referenceDocs != null) {
                for (Object reference : referenceDocs) {
                    assertTrue(reference instanceof String, id + " reference docs must be catalog names");
                    String name = (String) reference;
                    assertFalse(name.startsWith("http"),
                            id + " reference docs must be version-neutral catalog names");
                    assertTrue(catalog.eipModel(name) != null || catalog.componentModel(name) != null,
                            id + " reference doc must resolve through camel_catalog_doc: " + name);
                }
            }
        }
    }

    @Test
    public void devConsolesOpenApiSpec() {
        String json = catalog.devConsolesOpenApiSpec();
        Assertions.assertNotNull(json);

        JsonObject doc = JsonMapper.deserialize(json);
        Assertions.assertEquals("3.0.3", doc.getString("openapi"));

        JsonObject paths = doc.getJsonObject("paths");
        Assertions.assertNotNull(paths);

        JsonObject context = paths.getJsonObject("/q/dev/context");
        Assertions.assertNotNull(context);
        Assertions.assertNotNull(context.getJsonObject("get"));
        Assertions.assertNull(context.get("post"));

        JsonObject route = paths.getJsonObject("/q/dev/route");
        Assertions.assertNotNull(route);
        Assertions.assertNull(route.get("get"));
        JsonObject post = route.getJsonObject("post");
        Assertions.assertNotNull(post);
        Assertions.assertNotNull(post.getJsonObject("requestBody"));

        // a console migrated to an authoritative typed Response record has a real response schema
        JsonObject circuitBreaker = paths.getJsonObject("/q/dev/circuit-breaker");
        JsonObject cbSchema = circuitBreaker.getJsonObject("get").getJsonObject("responses").getJsonObject("200")
                .getJsonObject("content").getJsonObject("application/json").getJsonObject("schema");
        Assertions.assertNotNull(cbSchema);
        Assertions.assertEquals("object", cbSchema.getString("type"));
        Assertions.assertNotNull(cbSchema.getJsonObject("properties").getJsonObject("circuitBreakers"));

        // api is intentionally never migrated - its response IS a full OpenAPI document dynamically
        // assembled from every registered console's model, not a fixed shape to describe, so it's a
        // stable example of the empty placeholder
        JsonObject api = paths.getJsonObject("/q/dev/api");
        JsonObject apiContent = api.getJsonObject("get").getJsonObject("responses").getJsonObject("200")
                .getJsonObject("content").getJsonObject("application/json");
        Assertions.assertTrue(apiContent.isEmpty());
    }

    @Test
    public void testFindPojoBeanNames() {
        List<String> names = catalog.findBeansNames();

        assertTrue(names.contains("GroupedBodyAggregationStrategy"));
        assertTrue(names.contains("ZipAggregationStrategy"));
    }

    @Test
    public void testPojoBeanModel() {
        PojoBeanModel model = catalog.pojoBeanModel("ZipAggregationStrategy");
        assertNotNull(model);

        assertEquals(Kind.bean, model.getKind());
        assertEquals("ZipAggregationStrategy", model.getName());
        assertEquals("org.apache.camel.processor.aggregate.zipfile.ZipAggregationStrategy", model.getJavaType());
        assertEquals(7, model.getOptions().size());
    }

    private static Stream<Arguments> securityBeans() {
        return Stream.of(
                Arguments.of("OpaSecurityPolicy", "org.apache.camel.component.opa.security.OpaSecurityPolicy", "camel-opa",
                        "org.apache.camel.spi.AuthorizationPolicy", "policyPath"),
                Arguments.of("OpenFgaSecurityPolicy", "org.apache.camel.component.openfga.security.OpenFgaSecurityPolicy",
                        "camel-openfga", "org.apache.camel.spi.AuthorizationPolicy", "storeId"),
                Arguments.of("SpiffeSecurityPolicy", "org.apache.camel.component.spiffe.SpiffeSecurityPolicy",
                        "camel-spiffe", "org.apache.camel.spi.AuthorizationPolicy", "acceptedSpiffeIds"),
                Arguments.of("SpiffeSSLContextParameters", "org.apache.camel.component.spiffe.SpiffeSSLContextParameters",
                        "camel-spiffe", "org.apache.camel.support.jsse.SSLContextParameters", "acceptedSpiffeIds"),
                Arguments.of("KeycloakSecurityPolicy", "org.apache.camel.component.keycloak.security.KeycloakSecurityPolicy",
                        "camel-keycloak", "org.apache.camel.spi.AuthorizationPolicy", "realm"),
                Arguments.of("ShiroSecurityPolicy", "org.apache.camel.component.shiro.security.ShiroSecurityPolicy",
                        "camel-shiro", "org.apache.camel.spi.AuthorizationPolicy", "passPhrase"));
    }

    // camel run looks up a bean class it cannot load by its simple name here, to find the jar to download
    @ParameterizedTest
    @MethodSource("securityBeans")
    void testSecurityBeanNamesItsComponent(
            String name, String javaType, String artifactId, String interfaceType, String option) {
        PojoBeanModel model = catalog.pojoBeanModel(name);
        assertNotNull(model, name);

        assertEquals(javaType, model.getJavaType());
        assertEquals("org.apache.camel", model.getGroupId());
        assertEquals(artifactId, model.getArtifactId());
        assertEquals(interfaceType, model.getInterfaceType());
        assertTrue(model.getOptions().stream().anyMatch(o -> option.equals(o.getName())), option);
    }

    @Test
    public void testFindApiReferenceNames() {
        List<String> names = catalog.findApiReferenceNames();

        assertTrue(names.contains("Exchange"));
        assertTrue(names.contains("Message"));
        assertTrue(names.contains("CamelContext"));
        assertTrue(names.contains("Registry"));
        assertTrue(names.contains("AggregationStrategy"));
        assertEquals(names, catalog.findNames(Kind.api));
    }

    @Test
    public void testApiReferenceModel() {
        ApiReferenceModel model = catalog.apiReferenceModel("Exchange");
        assertNotNull(model);

        assertEquals(Kind.api, model.getKind());
        assertEquals("Exchange", model.getName());
        assertEquals("org.apache.camel.Exchange", model.getJavaType());
        assertEquals("camel-api", model.getArtifactId());
        // the Camel 4 changes for models trained on older Camel
        assertTrue(model.getDescription().contains("getOut() is deprecated"));

        var getMessage = model.getOptions().stream().filter(o -> o.getName().equals("getMessage")).findFirst().orElseThrow();
        assertTrue(getMessage.isImportant());
        assertEquals("org.apache.camel.Message", getMessage.getJavaType());
        assertTrue(getMessage.getSignatures().contains("Message getMessage()"));
        assertTrue(getMessage.getSignatures().contains("<T> T getMessage(Class<T> type)"));
        assertTrue(getMessage.getExamples().contains("exchange.getMessage().getBody(String.class)"));
        // the overloads of an annotated method come from the compiled class, so they cannot drift
        var getProperty = model.getOptions().stream().filter(o -> o.getName().equals("getProperty")).findFirst().orElseThrow();
        assertTrue(getProperty.getSignatures().contains("<T> T getProperty(String name, Object defaultValue, Class<T> type)"));
        // a deprecated method is not listed
        assertTrue(model.getOptions().stream().noneMatch(o -> o.getName().equals("getOut")));

        // the first-call rule of the aggregation strategy
        ApiReferenceModel as = catalog.apiReferenceModel("AggregationStrategy");
        assertNotNull(as);
        assertTrue(as.getDescription().contains("oldExchange is null"));
        assertEquals(Kind.api, catalog.model(Kind.api, "AggregationStrategy").getKind());

        // inherited methods are part of the card (Registry extends BeanRepository)
        ApiReferenceModel registry = catalog.apiReferenceModel("Registry");
        assertNotNull(registry);
        assertTrue(registry.getOptions().stream().anyMatch(o -> o.getName().equals("lookupByName")));
        assertTrue(registry.getOptions().stream().anyMatch(o -> o.getName().equals("bind")));

        assertNull(catalog.apiReferenceModel("Unknown"));
    }

    @Test
    public void testSimpleFunctions() {
        LanguageModel model = catalog.languageModel("simple");
        assertNotNull(model);

        assertTrue(model.getFunctions().size() > 80);

        var f = model.getFunctions().stream().filter(m -> m.getConstantName().equals("body")).findFirst().orElseThrow();
        assertEquals("body", f.getConstantName());
        assertEquals("${", f.getPrefix());
        assertEquals("}", f.getSuffix());
        assertEquals("The message body", f.getDescription());

        f = model.getFunctions().stream().filter(m -> m.getConstantName().equals("pretty(exp)")).findFirst().orElseThrow();
        assertEquals("pretty(exp)", f.getConstantName());
        assertEquals("${", f.getPrefix());
        assertEquals("}", f.getSuffix());
        assertEquals(
                "Converts the expression to a String, and attempts to pretty print if JSon or XML, otherwise the expression is returned as the String value.",
                f.getDescription());
    }

    @Test
    public void testDefaultCatalogVersionMatchesLoadedVersion() {
        // Default catalog: getCatalogVersion() and getLoadedVersion() should return the same value
        CamelCatalog cat = new DefaultCamelCatalog();
        String catalogVersion = cat.getCatalogVersion();
        String loadedVersion = cat.getLoadedVersion();
        assertNotNull(catalogVersion);
        assertNotNull(loadedVersion);
        assertEquals(catalogVersion, loadedVersion);
    }

    @Test
    public void testCatalogVersionRespectsCustomVersionManager() {
        // When a custom VersionManager reports a different loaded version,
        // getCatalogVersion() should return that version (not the built-in one)
        CamelCatalog cat = new DefaultCamelCatalog();
        String builtInVersion = cat.getCatalogVersion();

        cat.setVersionManager(new VersionManager() {
            @Override
            public void setClassLoader(ClassLoader classLoader) {
            }

            @Override
            public ClassLoader getClassLoader() {
                return CamelCatalogTest.class.getClassLoader();
            }

            @Override
            public String getLoadedVersion() {
                return "4.10.0";
            }

            @Override
            public boolean loadVersion(String version) {
                return "4.10.0".equals(version);
            }

            @Override
            public String getRuntimeProviderLoadedVersion() {
                return null;
            }

            @Override
            public boolean loadRuntimeProviderVersion(String groupId, String artifactId, String version) {
                return false;
            }

            @Override
            public InputStream getResourceAsStream(String name) {
                return CamelCatalogTest.class.getClassLoader().getResourceAsStream(name);
            }
        });

        assertEquals("4.10.0", cat.getCatalogVersion());
        assertEquals("4.10.0", cat.getLoadedVersion());
        // Sanity: verify we're not accidentally matching the built-in version
        assertFalse("4.10.0".equals(builtInVersion), "Test is only meaningful if 4.10.0 differs from built-in version");
    }

    @Test
    public void testSummaryJsonUsesLoadedVersion() {
        // summaryAsJson() uses getLoadedVersion() — verify it reflects the custom version
        CamelCatalog cat = new DefaultCamelCatalog();

        cat.setVersionManager(new VersionManager() {
            @Override
            public void setClassLoader(ClassLoader classLoader) {
            }

            @Override
            public ClassLoader getClassLoader() {
                return CamelCatalogTest.class.getClassLoader();
            }

            @Override
            public String getLoadedVersion() {
                return "99.0.0-test";
            }

            @Override
            public boolean loadVersion(String version) {
                return "99.0.0-test".equals(version);
            }

            @Override
            public String getRuntimeProviderLoadedVersion() {
                return null;
            }

            @Override
            public boolean loadRuntimeProviderVersion(String groupId, String artifactId, String version) {
                return false;
            }

            @Override
            public InputStream getResourceAsStream(String name) {
                return CamelCatalogTest.class.getClassLoader().getResourceAsStream(name);
            }
        });

        String json = cat.summaryAsJson();
        assertNotNull(json);
        assertTrue(json.contains("99.0.0-test"), "summaryAsJson should contain the custom version");
    }

    @Test
    public void testSimpleValidatorJsExists() throws Exception {
        try (InputStream is = getClass().getClassLoader()
                .getResourceAsStream("org/apache/camel/catalog/simple/camel-simple-validator.js")) {
            assertNotNull(is, "camel-simple-validator.js should exist in catalog");
            String js = new String(is.readAllBytes(), StandardCharsets.UTF_8);

            // Verify catalog data sections are present
            assertTrue(js.contains("const FUNCTIONS = {"), "JS should contain FUNCTIONS object");
            assertTrue(js.contains("const OPERATORS = {"), "JS should contain OPERATORS object");

            // Verify key functions are present (from simple.json)
            assertTrue(js.contains("'body': true"), "JS should contain body function");
            assertTrue(js.contains("'header': true"), "JS should contain header function");
            assertTrue(js.contains("'exchangeProperty': true"), "JS should contain exchangeProperty function");

            // Verify operators are present
            assertTrue(js.contains("'==':"), "JS should contain == operator");
            assertTrue(js.contains("'contains':"), "JS should contain contains operator");
            assertTrue(js.contains("'regex':"), "JS should contain regex operator");

            // Verify API functions are present
            assertTrue(js.contains("function validate("), "JS should contain validate function");
            assertTrue(js.contains("function complete("), "JS should contain complete function");

            // Verify the function count matches simple.json
            String langJson = catalog.languageJSonSchema("simple");
            assertNotNull(langJson, "simple language JSON should exist");
            LanguageModel model = JsonMapper.generateLanguageModel(langJson);
            long expectedFunctions = model.getFunctions().stream()
                    .map(f -> {
                        String name = f.getName();
                        for (char ch : new char[] { '(', '.', ':' }) {
                            int pos = name.indexOf(ch);
                            if (pos != -1) {
                                name = name.substring(0, pos);
                            }
                        }
                        return name;
                    })
                    .distinct()
                    .count();
            long actualFunctions = js.lines()
                    .filter(line -> line.matches("\\s+'[^']+': true.*"))
                    .count();
            assertEquals(expectedFunctions, actualFunctions,
                    "JS FUNCTIONS count should match unique base names from simple.json");
        }
    }

    @Test
    public void testSimpleValidatorHtmlExists() throws Exception {
        try (InputStream is = getClass().getClassLoader()
                .getResourceAsStream("org/apache/camel/catalog/simple/camel-simple-validator.html")) {
            assertNotNull(is, "camel-simple-validator.html should exist in catalog");
            String html = new String(is.readAllBytes(), StandardCharsets.UTF_8);
            assertTrue(html.contains("Simple Language Validator"), "HTML should contain title");
            assertTrue(html.contains("camel-simple-validator.js"), "HTML should reference the JS file");
        }
    }

    @Test
    void testFindDocNames() {
        List<String> names = catalog.findDocNames();
        assertNotNull(names);
        assertFalse(names.isEmpty());
        assertTrue(names.contains("kafka-component"));
        assertTrue(names.contains("split-eip"));
        assertTrue(names.contains("simple-language"));
        assertTrue(names.contains("jackson2-dataformat"));
    }

    @Test
    void testAsciiDoc() {
        String doc = catalog.asciiDoc("kafka-component");
        assertNotNull(doc);
        assertTrue(doc.contains("Kafka Component"));
        assertTrue(doc.contains("kafka:topic"));
    }

    @Test
    void testAsciiDocNotFound() {
        String doc = catalog.asciiDoc("unknown-xyz");
        assertNull(doc);
    }

    @Test
    void testComponentAsciiDoc() {
        String doc = catalog.componentAsciiDoc("kafka");
        assertNotNull(doc);
        assertTrue(doc.contains("Kafka Component"));
    }

    @Test
    void testModelAsciiDoc() {
        String doc = catalog.modelAsciiDoc("split-eip");
        assertNotNull(doc);
        assertTrue(doc.contains("Split"));
    }

    @Test
    void testLanguageAsciiDoc() {
        String doc = catalog.languageAsciiDoc("simple");
        assertNotNull(doc);
        assertTrue(doc.contains("Simple"));
    }

    @Test
    void testDataFormatAsciiDoc() {
        String doc = catalog.dataFormatAsciiDoc("jackson2");
        assertNotNull(doc);
        assertTrue(doc.contains("Jackson"));
    }

    @Test
    void testOtherAsciiDoc() {
        String doc = catalog.otherAsciiDoc("yaml-dsl");
        assertNotNull(doc);
        assertTrue(doc.contains("YAML"));
    }

    @Test
    void testWordpressEndpointSyntax() throws Exception {
        EndpointValidationResult validWithoutDetail = catalog.validateEndpointProperties(
                "wordpress:post?url=http://mysite.com");
        assertTrue(validWithoutDetail.isSuccess());

        EndpointValidationResult validWithDetail = catalog.validateEndpointProperties(
                "wordpress:post:delete?id=1&url=http://mysite.com");
        assertTrue(validWithDetail.isSuccess());

        Map<String, String> props = catalog.endpointProperties("wordpress:post:delete?id=1&url=http://mysite.com");
        assertEquals("post", props.get("operation"));
        assertEquals("delete", props.get("operationDetail"));
        assertEquals("1", props.get("id"));
        assertEquals("http://mysite.com", props.get("url"));

        assertEquals("wordpress:post?url=http://mysite.com",
                catalog.asEndpointUri("wordpress", Map.of("operation", "post", "url", "http://mysite.com"), false));
        assertEquals("wordpress:post:delete?id=1&url=http://mysite.com",
                catalog.asEndpointUri("wordpress",
                        Map.of("operation", "post", "operationDetail", "delete", "id", "1", "url", "http://mysite.com"),
                        false));
    }

}
