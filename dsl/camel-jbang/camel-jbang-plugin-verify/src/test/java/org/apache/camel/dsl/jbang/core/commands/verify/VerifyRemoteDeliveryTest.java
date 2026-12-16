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
package org.apache.camel.dsl.jbang.core.commands.verify;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;

import org.apache.camel.dsl.jbang.core.commands.CamelJBangMain;
import org.apache.camel.dsl.jbang.core.common.CommandLineTestHelper;
import org.apache.camel.dsl.jbang.run.common.StringPrinter;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * The options of a send to kafka, jms or sjms that decide what its return means, as {@code camel verify} reads them:
 * from the URI, from the options of the component in the properties, and with the exchange pattern of the send. The
 * bounds have no crash, so a verdict that fails comes from the options of the send.
 */
class VerifyRemoteDeliveryTest {

    private StringPrinter printer;

    private int verify(Path dir, String route, String... args) throws Exception {
        Path file = dir.resolve("R.java");
        Files.writeString(file, """
                import org.apache.camel.ExchangePattern;
                import org.apache.camel.builder.RouteBuilder;

                public class R extends RouteBuilder {
                    @Override
                    public void configure() {
                        %s;
                    }
                }
                """.formatted(route));
        List<String> all = new ArrayList<>(List.of(file.toString()));
        all.addAll(List.of(args));
        return run(all.toArray(String[]::new));
    }

    private int run(String... args) throws Exception {
        List<String> all = new ArrayList<>(List.of(args));
        all.addAll(List.of("--messages=1", "--crashes=0"));
        printer = new StringPrinter();
        VerifyCommand cmd = new CamelJBangMain().withPrinter(printer).command(new VerifyCommand());
        CommandLineTestHelper.parse(cmd, all.toArray(String[]::new));
        return cmd.doCall();
    }

    private String output() {
        return printer.getOutput();
    }

    /** The output with every run of white space as one space, so that a sentence is found however it is wrapped. */
    private String flat() {
        return output().replaceAll("\\s+", " ");
    }

    @Test
    void readsTheOptionsOfAKafkaSendOnItsUri(@TempDir Path dir) throws Exception {
        assertThat(verify(dir, "from(\"file:in\").to(\"kafka:orders?requestRequiredAcks=1&enableIdempotence=false\")"))
                .isEqualTo(1);
        assertThat(output()).contains("Models   file (Camel")
                .contains("kafka:orders is a remote send")
                .contains("kafka:orders requestRequiredAcks=1, enableIdempotence=false: a record can be lost")
                .contains("NoLoss              FAILED")
                .contains("kafka:orders lost A after the send to it returned, and no step meant to drop it.");
        // with the defaults the record is kept
        assertThat(verify(dir, "from(\"file:in\").to(\"kafka:orders\")")).isZero();
        assertThat(output()).contains(
                "Assumed  kafka:orders requestRequiredAcks=all (default), enableIdempotence=true (default): a record is kept");
    }

    @Test
    void readsTheOptionsOfTheKafkaComponentInTheProperties(@TempDir Path dir) throws Exception {
        String route = "from(\"file:in\").to(\"kafka:orders\")";
        // the relaxed names of Camel Main too
        assertThat(verify(dir, route, "--prop=camel.component.kafka.requestRequiredAcks=0",
                "--prop=camel.component.kafka.enable-idempotence=false")).isEqualTo(1);
        assertThat(output()).contains("kafka:orders requestRequiredAcks=0, enableIdempotence=false: a record can be lost")
                .doesNotContain("Limits");
        // the URI wins over the component
        assertThat(verify(dir, "from(\"file:in\").to(\"kafka:orders?requestRequiredAcks=all\")",
                "--prop=camel.component.kafka.requestRequiredAcks=0",
                "--prop=camel.component.kafka.enableIdempotence=false")).isEqualTo(1);
        assertThat(output()).contains("kafka:orders requestRequiredAcks=all, enableIdempotence=false: a record is kept")
                .contains("NoLoss              ok");
        // the additional properties of the component are given to the Kafka client last
        assertThat(verify(dir, route, "--prop=camel.component.kafka.additionalProperties[acks]=0",
                "--prop=camel.component.kafka.enableIdempotence=false")).isEqualTo(1);
        assertThat(output()).contains("additionalProperties.acks=0, enableIdempotence=false: a record can be lost");
        // with the default idempotence the client refuses acks=1, so the route is not checked
        assertThat(verify(dir, route, "--prop=camel.component.kafka.requestRequiredAcks=1")).isZero();
        assertThat(output()).contains("Limits   kafka:orders: requestRequiredAcks=1 with enableIdempotence=true (default):"
                                      + " the Kafka client refuses it");
    }

    @Test
    void resolvesThePlaceholdersOfTheOptions(@TempDir Path dir) throws Exception {
        String route = "from(\"file:in\").to(\"kafka:orders?requestRequiredAcks={{acks}}&enableIdempotence=false\")";
        assertThat(verify(dir, route, "--prop=acks=0")).isEqualTo(1);
        assertThat(output()).contains("kafka:orders requestRequiredAcks=0, enableIdempotence=false: a record can be lost");
        // one that does not resolve leaves the send as kept, which the Assumed line says
        assertThat(verify(dir, route)).isZero();
        assertThat(output()).contains("Assumed  kafka:orders keeps a record once the send to it returns, which verify"
                                      + " cannot check:")
                .contains("requestRequiredAcks={{acks}} is not a value it can read");
    }

    @Test
    void readsTheDeliveryModeAndThePatternOfAJmsSend(@TempDir Path dir) throws Exception {
        assertThat(verify(dir, "from(\"file:in\").to(\"jms:queue:orders?deliveryPersistent=false\")")).isEqualTo(1);
        assertThat(flat()).contains("jms:queue:orders deliveryPersistent=false: a NON_PERSISTENT message can be lost")
                .contains("NoLoss FAILED");
        // of the component
        assertThat(verify(dir, "from(\"file:in\").to(\"jms:queue:orders\")",
                "--prop=camel.component.jms.deliveryPersistent=false")).isEqualTo(1);
        // a send InOut waits for the reply
        assertThat(verify(dir,
                "from(\"file:in\").to(ExchangePattern.InOut, \"jms:queue:orders?deliveryPersistent=false\")")).isZero();
        assertThat(flat()).contains("the send waits for the reply (InOut)");
        // the pattern on the URI wins, as in SendProcessor
        assertThat(verify(dir, "from(\"file:in\").to(ExchangePattern.InOut,"
                               + " \"jms:queue:orders?deliveryPersistent=false&exchangePattern=InOnly\")"))
                .isEqualTo(1);
        // the sjms component has no deliveryPersistent of its own, so the key is not one of its options
        assertThat(verify(dir, "from(\"file:in\").to(\"sjms:queue:orders\")",
                "--prop=camel.component.sjms.deliveryPersistent=false")).isZero();
        assertThat(flat()).contains("sjms:queue:orders keeps a message once the send to it returns, which verify"
                                    + " cannot check:")
                .contains("camel.component.sjms.deliveryPersistent in the properties or on the URI: a key that is none");
        assertThat(verify(dir, "from(\"file:in\").toD(\"sjms:queue:orders?deliveryMode=1\")")).isEqualTo(1);
    }

    @Test
    void readsTheOptionsOfTheComponentInEverySpellingOfCamelMain(@TempDir Path dir) throws Exception {
        // in the nested configuration of the component
        assertThat(verify(dir, "from(\"file:in\").to(\"jms:queue:orders\")",
                "--prop=camel.component.jms.configuration.delivery-persistent=false")).isEqualTo(1);
        assertThat(flat()).contains("jms:queue:orders deliveryPersistent=false: a NON_PERSISTENT message can be lost");
        // with dots between the words, in another case, and next to an option that does not decide the delivery
        assertThat(verify(dir, "from(\"file:in\").to(\"kafka:orders\")",
                "--prop=camel.component.kafka.request.required.acks=1",
                "--prop=camel.component.kafka.ENABLE-IDEMPOTENCE=false",
                "--prop=camel.component.kafka.brokers=localhost:9092")).isEqualTo(1);
        assertThat(flat()).contains("kafka:orders requestRequiredAcks=1, enableIdempotence=false: a record can be lost");
        // one option in two spellings with two values: which one Camel Main binds last is not read
        assertThat(verify(dir, "from(\"file:in\").to(\"jms:queue:orders\")",
                "--prop=camel.component.jms.deliveryPersistent=true",
                "--prop=camel.component.jms.configuration.delivery-persistent=false")).isZero();
        assertThat(flat()).contains("which verify cannot check:")
                .contains("camel.component.jms.configuration.delivery-persistent,")
                .contains("camel.component.jms.deliveryPersistent in the");
        // a key that is none of the options of the component
        assertThat(verify(dir, "from(\"file:in\").to(\"kafka:orders?requestRequiredAcks=0&enableIdempotence=false\")",
                "--prop=camel.component.kafka.configuration.no-such-option=1")).isZero();
        assertThat(flat()).contains("which verify cannot check:")
                .contains("camel.component.kafka.configuration.no-such-option in the properties or on the URI: a key");
    }

    @Test
    void theAdditionalPropertiesOfKafkaAsABeanAreNotRead(@TempDir Path dir) throws Exception {
        String route = "from(\"file:in\").to(\"kafka:orders\")";
        // on the URI, as an option of the component, and in its nested configuration
        assertThat(verify(dir, "from(\"file:in\").to(\"kafka:orders?additionalProperties=#myProps\")")).isZero();
        assertThat(flat()).contains("which verify cannot check:").contains("additionalProperties is a bean");
        assertThat(verify(dir, route, "--prop=camel.component.kafka.additional-properties=#myProps")).isZero();
        assertThat(flat()).contains("which verify cannot check:").contains("additionalProperties is a bean");
        assertThat(verify(dir, route, "--prop=camel.component.kafka.configuration.additional-properties=#bean:myProps"))
                .isZero();
        assertThat(flat()).contains("which verify cannot check:").contains("additionalProperties is a bean");
        // a key of the map in the nested configuration is read as the others
        assertThat(verify(dir, route, "--prop=camel.component.kafka.configuration.additionalProperties[acks]=0",
                "--prop=camel.component.kafka.enableIdempotence=false")).isEqualTo(1);
        assertThat(flat()).contains("additionalProperties.acks=0, enableIdempotence=false: a record can be lost");
        // a value that is a bean or a placeholder that does not resolve
        assertThat(verify(dir, route, "--prop=camel.component.kafka.additionalProperties[acks]=#bean:acks")).isZero();
        assertThat(flat()).contains("which verify cannot check:").contains("additionalProperties.acks is a bean");
        assertThat(verify(dir, route, "--prop=camel.component.kafka.request-required-acks={{acks}}")).isZero();
        assertThat(flat()).contains("which verify cannot check:")
                .contains("requestRequiredAcks={{acks}} is not a value it can");
    }

    @Test
    void aBeanThatCamelMayAutowireIntoTheComponentIsNamed(@TempDir Path dir) throws Exception {
        Path java = dir.resolve("Beans.java");
        Files.writeString(java, """
                import org.apache.camel.BindToRegistry;
                import org.apache.camel.builder.RouteBuilder;
                import org.apache.camel.component.kafka.DefaultKafkaClientFactory;
                import org.apache.camel.component.kafka.KafkaClientFactory;

                public class Beans extends RouteBuilder {
                    @BindToRegistry("kcf")
                    public KafkaClientFactory kcf() {
                        return new DefaultKafkaClientFactory();
                    }

                    @Override
                    public void configure() {
                        from("file:in").to("kafka:orders");
                    }
                }
                """);
        assertThat(run(java.toString())).isZero();
        assertThat(flat()).contains("which verify cannot check:")
                .contains("the bean kcf (org.apache.camel.component.kafka.DefaultKafkaClientFactory) may be the")
                .contains("KafkaClientFactory that Camel autowires into the kafka component");
        // not when autowiring is off
        assertThat(run(java.toString(), "--prop=camel.main.autowired-enabled=false")).isZero();
        assertThat(flat()).contains("enableIdempotence=true (default): a record is kept");
        assertThat(run(java.toString(), "--prop=camel.component.kafka.autowiredEnabled=false")).isZero();
        assertThat(flat()).contains("enableIdempotence=true (default): a record is kept");

        // an XML bean of a class of the project, which may be of any type, and a String, which is not autowired
        Path xml = dir.resolve("beans.xml");
        Files.writeString(xml, """
                <camel xmlns="http://camel.apache.org/schema/xml-io">
                    <bean name="thing" type="com.example.Thing"/>
                    <bean name="greeting" type="java.lang.String"/>
                    <route>
                        <from uri="file:in"/>
                        <to uri="kafka:orders"/>
                    </route>
                </camel>
                """);
        assertThat(run(xml.toString())).isZero();
        assertThat(flat()).contains("the bean thing (com.example.Thing) may be a").doesNotContain("greeting");
        Files.writeString(xml, Files.readString(xml).replace("<bean name=\"thing\" type=\"com.example.Thing\"/>", ""));
        assertThat(run(xml.toString())).isZero();
        assertThat(flat()).contains("enableIdempotence=true (default): a record is kept");
    }

    @Test
    void aConnectionFactoryThatSendsAsynchronouslyIsNamed(@TempDir Path dir) throws Exception {
        Path xml = dir.resolve("jms.xml");
        Files.writeString(xml, """
                <camel xmlns="http://camel.apache.org/schema/xml-io">
                    <bean name="cf" type="org.apache.activemq.ActiveMQConnectionFactory">
                        <properties>
                            <property key="brokerURL" value="tcp://broker:61616?jms.useAsyncSend=true"/>
                        </properties>
                    </bean>
                    <route>
                        <from uri="file:in"/>
                        <to uri="jms:queue:orders"/>
                    </route>
                </camel>
                """);
        assertThat(run(xml.toString())).isZero();
        assertThat(flat()).contains("which verify cannot check:").contains("useAsyncSend=true)")
                .contains("makes a connection factory send asynchronously");
        // the connection factory that jms autowires
        Files.writeString(xml, Files.readString(xml).replace("?jms.useAsyncSend=true", ""));
        assertThat(run(xml.toString())).isZero();
        assertThat(flat()).contains("the bean cf (org.apache.activemq.ActiveMQConnectionFactory) may be the")
                .contains("ConnectionFactory that Camel autowires into the jms component");
        // without that lookup, verify cannot tell the class from a DestinationResolver, which jms looks up too
        // jms looks it up whatever autowiring says
        assertThat(run(xml.toString(), "--prop=camel.main.autowired-enabled=false",
                "--prop=camel.component.jms.autowired-enabled=false")).isZero();
        assertThat(flat()).contains("the bean cf (org.apache.activemq.ActiveMQConnectionFactory) may be the");
        assertThat(run(xml.toString(), "--prop=camel.component.jms.allow-auto-wired-connection-factory=false")).isZero();
        assertThat(flat()).contains("may be a DestinationResolver that Camel autowires into the jms component");
        assertThat(run(xml.toString(), "--prop=camel.component.jms.allow-auto-wired-connection-factory=false",
                "--prop=camel.component.jms.allow-auto-wired-destination-resolver=false")).isZero();
        assertThat(flat()).contains("deliveryPersistent=true (default): a message is kept");
        // in the properties, with dashes, or as a placeholder that may resolve to true
        assertThat(run(xml.toString(), "--prop=broker.use-async-send=true")).isZero();
        assertThat(flat()).contains("broker.use-async-send makes a connection factory send asynchronously");
        Files.writeString(xml, Files.readString(xml).replace("<property key=\"brokerURL\"",
                "<property key=\"useAsyncSend\" value=\"{{async}}\"/><property key=\"brokerURL\""));
        assertThat(run(xml.toString())).isZero();
        assertThat(flat()).contains("(useAsyncSend\" value=\"{{async}}) makes a connection factory send asynchronously");
        // a NON_PERSISTENT send is still a loss, and names the setting too
        Files.writeString(xml, Files.readString(xml).replace("jms:queue:orders", "jms:queue:orders?deliveryPersistent=false"));
        assertThat(run(xml.toString())).isEqualTo(1);
        assertThat(flat()).contains("; what else may happen, verify cannot check:");
    }

    @Test
    void readsTheOptionsOfTheUriInAnyCase(@TempDir Path dir) throws Exception {
        // Camel binds the options of an endpoint ignoring case
        assertThat(verify(dir, "from(\"file:in\").to(\"kafka:orders?requestrequiredacks=1&ENABLEIDEMPOTENCE=false\")"))
                .isEqualTo(1);
        assertThat(flat()).contains("kafka:orders requestRequiredAcks=1, enableIdempotence=false: a record can be lost");
        assertThat(verify(dir, "from(\"file:in\").to(\"jms:queue:orders?deliverypersistent=false\")")).isEqualTo(1);
        assertThat(flat()).contains("jms:queue:orders deliveryPersistent=false: a NON_PERSISTENT message can be lost");
        assertThat(verify(dir, "from(\"file:in\").to(\"jms:queue:orders?DeliveryMode=1\")")).isEqualTo(1);
        assertThat(verify(dir, "from(\"file:in\").to(\"kafka:orders?AdditionalProperties.acks=0&enableidempotence=false\")"))
                .isEqualTo(1);
        assertThat(flat()).contains("additionalProperties.acks=0, enableIdempotence=false: a record can be lost");
        // the pattern too: InOut from a file waits for the reply
        assertThat(verify(dir, "from(\"file:in\").to(\"jms:queue:orders?deliveryPersistent=false&exchangepattern=InOut\")"))
                .isZero();
        assertThat(flat()).contains("the send waits for the reply (InOut)");
        // one option in two spellings with two values: which one Camel binds is not read
        assertThat(verify(dir, "from(\"file:in\").to(\"kafka:orders?requestRequiredAcks=all&requestrequiredacks=0"
                               + "&enableIdempotence=false\")"))
                .isZero();
        assertThat(flat()).contains("which verify cannot check: requestRequiredAcks, requestrequiredacks in the properties or"
                                    + " on the URI");
    }

    @Test
    void readsTheOptionsOfTheUriInEverySpellingThatCamelBinds(@TempDir Path dir) throws Exception {
        // Camel binds the options of an endpoint without dashes, and the map of additionalProperties also in brackets
        for (String[] spelling : List.of(
                new String[] { "request-required-acks=1&enable-idempotence=false", "requestRequiredAcks=1" },
                new String[] { "Request-Required-ACKS=1&enableIdempotence=false", "requestRequiredAcks=1" },
                new String[] { "additional-properties.acks=1&enableIdempotence=false", "additionalProperties.acks=1" },
                new String[] { "additionalProperties[acks]=1&enableIdempotence=false", "additionalProperties.acks=1" })) {
            assertThat(verify(dir, "from(\"file:in\").to(\"kafka:orders?" + spelling[0] + "\")")).as(spelling[0])
                    .isEqualTo(1);
            assertThat(flat()).as(spelling[0]).contains(spelling[1]).contains("a record can be lost")
                    .contains("NoLoss FAILED");
        }
        // a transactional producer in dashes stays an assumption
        assertThat(verify(dir, "from(\"file:in\").to(\"kafka:orders?transactional-id=tx1&request-required-acks=0"
                               + "&enable-idempotence=false\")"))
                .isZero();
        assertThat(flat()).contains("which verify cannot check: with transactionalId=tx1 the records are kept");
        // the key of the client keeps its case, as the Kafka client reads it: ACKS is not acks
        assertThat(verify(dir, "from(\"file:in\").to(\"kafka:orders?additionalProperties.ACKS=0\")")).isZero();
        assertThat(flat()).contains("requestRequiredAcks=all (default)").doesNotContain("ACKS");
        for (String[] spelling : List.of(
                new String[] { "delivery-persistent=false", "deliveryPersistent=false" },
                new String[] { "delivery-mode=1", "deliveryMode=1" })) {
            assertThat(verify(dir, "from(\"file:in\").to(\"jms:queue:orders?" + spelling[0] + "\")")).as(spelling[0])
                    .isEqualTo(1);
            assertThat(flat()).as(spelling[0]).contains(spelling[1]).contains("message can be lost");
        }
        // an InOut send that does not wait for the reply, in dashes
        assertThat(verify(dir, "from(\"file:in\").to(\"jms:queue:orders?exchange-pattern=InOut"
                               + "&delivery-persistent=false&disable-reply-to=true\")"))
                .isEqualTo(1);
        assertThat(flat()).contains("NoLoss FAILED");
        // and one that does
        assertThat(verify(dir, "from(\"file:in\").to(\"jms:queue:orders?exchange-pattern=InOut"
                               + "&delivery-persistent=false\")"))
                .isZero();
        assertThat(flat()).contains("the send waits for the reply (InOut)");
    }

    @Test
    void ignoresTheKeysOfAdditionalPropertiesThatTheModelDoesNotRead(@TempDir Path dir) throws Exception {
        String secret = "${file:/etc/kafka/jaas.properties:sasl.jaas.config}";
        assertThat(verify(dir, "from(\"file:in\").to(\"kafka:orders?additionalProperties.sasl.jaas.config=" + secret
                               + "\")"))
                .isZero();
        assertThat(flat()).contains("enableIdempotence=true (default): a record is kept").doesNotContain("jaas")
                .doesNotContain("cannot check");
        assertThat(verify(dir, "from(\"file:in\").to(\"kafka:orders\")",
                "--prop=camel.component.kafka.additionalProperties[sasl.jaas.config]=" + secret)).isZero();
        assertThat(flat()).contains("enableIdempotence=true (default): a record is kept").doesNotContain("jaas");
        // a read key whose value is not plain text is named by its key only
        assertThat(verify(dir, "from(\"file:in\").to(\"kafka:orders?additionalProperties.acks={{acks}}\")")).isZero();
        assertThat(flat()).contains("which verify cannot check: additionalProperties.acks is not a value it can read")
                .doesNotContain("{{acks}}");
    }

    @Test
    void anExchangePatternThatDoesNotResolveIsNotRead(@TempDir Path dir) throws Exception {
        String route
                = "from(\"platform-http:/orders\").to(\"jms:queue:orders?deliveryPersistent=false&exchangePattern={{mep}}\")";
        assertThat(verify(dir, route)).isZero();
        assertThat(output()).contains("exchangePattern={{mep}} is not a value it can read");
        assertThat(verify(dir, route, "--prop=mep=InOnly")).isEqualTo(1);
        assertThat(output()).contains("NoLoss              FAILED");
        // in the pattern of the to as well
        Path xml = dir.resolve("r.xml");
        Files.writeString(xml, """
                <routes xmlns="http://camel.apache.org/schema/xml-io">
                    <route>
                        <from uri="platform-http:/orders"/>
                        <to uri="jms:queue:orders?deliveryPersistent=false" pattern="{{mep}}"/>
                    </route>
                </routes>
                """);
        assertThat(run(xml.toString())).isZero();
        assertThat(output()).contains("exchangePattern={{mep}} is not a value it can read");
        assertThat(run(xml.toString(), "--prop=mep=InOnly")).isEqualTo(1);
    }

    @Test
    void anotherComponentKeepsTheMessage(@TempDir Path dir) throws Exception {
        // activemq is a JMS component too, but its options are not read yet
        assertThat(verify(dir, "from(\"file:in\").to(\"activemq:queue:orders?deliveryPersistent=false\")")).isZero();
        assertThat(output()).contains("Assumed  activemq:queue:orders keeps a message once the send to it returns (the"
                                      + " options that decide this are read for");
    }
}
