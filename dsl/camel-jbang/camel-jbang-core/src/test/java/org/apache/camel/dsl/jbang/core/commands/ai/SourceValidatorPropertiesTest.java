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
package org.apache.camel.dsl.jbang.core.commands.ai;

import java.util.List;

import org.apache.camel.catalog.CamelCatalog;
import org.apache.camel.catalog.ConfigurationPropertiesValidationResult;
import org.apache.camel.catalog.DefaultCamelCatalog;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assumptions.assumeThat;

/**
 * CAMEL-24698: a camel.component/dataformat/language key for a name the catalog does not know is reported (camel run
 * fails on it with "Cannot auto create component"), with the closest real name.
 */
public class SourceValidatorPropertiesTest {

    private final CamelCatalog catalog = new DefaultCamelCatalog();

    @Test
    void unknownComponentInAKeyIsReportedWithTheClosestName() {
        List<String> msgs = SourceValidator.validateProperties("""
                camel.main.name=x
                camel.component.logger.level=INFO
                camel.dataformat.jacksn.prettyPrint=true
                """, catalog, null);
        assertThat(msgs).hasSize(2);
        assertThat(msgs.get(0)).startsWith("Line 2: logger    Unknown component").contains("did you mean log?");
        assertThat(msgs.get(1)).startsWith("Line 3: jacksn    Unknown dataformat").contains("did you mean jackson");
    }

    /**
     * CAMEL-24856: a nested segment under an option group is not a property; the options are global or in the route.
     */
    @Test
    void aNestedKeyUnderAnOptionGroupIsReported() {
        List<String> msgs = SourceValidator.validateProperties("""
                camel.resilience4j.circuitbreaker.supplierCircuitBreaker.slidingWindowSize=4
                camel.resilience4j.slidingWindowSize=4
                camel.faulttolerance.bulkhead.myPool.enabled=true
                """, catalog, null);
        assertThat(msgs).hasSize(2);
        assertThat(msgs.get(0))
                .startsWith("Line 1: circuitbreaker    Unknown option (camel.resilience4j has no nested settings")
                .contains("camel.resilience4j.slidingWindowSize=...")
                .contains("circuitBreaker: {resilience4jConfiguration: {slidingWindowSize: ...}}");
        assertThat(msgs.get(1)).startsWith("Line 3: bulkhead    Unknown option (camel.faulttolerance has no nested settings")
                .contains("the options are");
    }

    /**
     * CAMEL-28871: the camel-jasypt options are a group nested in camel.security, known to the catalog.
     */
    @Test
    void jasyptOptionsAreKnown() {
        List<String> msgs = SourceValidator.validateProperties("""
                camel.security.jasypt.password=sysenv:CAMEL_ENCRYPTION_PASSWORD
                camel.security.jasypt.random-iv-generator-algorithm=SHA1PRNG
                camel.security.policy=warn
                camel.security.jasypt.algoritm=PBEWITHHMACSHA256ANDAES_256
                """, catalog, null);
        assertThat(msgs).hasSize(1);
        assertThat(msgs.get(0)).startsWith("Line 4:").contains("algoritm");
    }

    @Test
    void wrongMainKeyGetsTheClosestOption() {
        List<String> msgs = SourceValidator.validateProperties("""
                camel.main.duration=3600s
                camel.main.stream-caching-enabled=true
                camel.main.streamCaching=true
                """, catalog, null);
        // camel.main.duration is an option since CAMEL-24706 (3600s is a valid value)
        assertThat(msgs).hasSize(1);
        assertThat(msgs.get(0)).contains("streamCaching").contains("did you mean").contains("camel.main.streamCachingEnabled");
    }

    @Test
    void optionOfAnotherGroupIsPointedToThatGroup() {
        // a REST binding mode set on the HTTP component, or on camel.main: both fail at startup
        List<String> msgs = SourceValidator.validateProperties("""
                camel.component.platform-http.binding-mode=json
                camel.main.binding-mode=json
                """, catalog, null);
        assertThat(msgs).hasSize(2);
        assertThat(msgs.get(0)).startsWith("Line 1: binding-mode").contains("Unknown option")
                .contains("did you mean camel.rest.bindingMode?")
                .contains("binding-mode is an option of camel.rest, not of the camel.component.platform-http key");
        assertThat(msgs.get(1)).startsWith("Line 2:").contains("did you mean camel.rest.bindingMode?");
    }

    @Test
    void anOptionOfSeveralGroupsNamesTheLikelyOneFirst() {
        List<String> msgs = SourceValidator.validateProperties("""
                camel.component.platform-http.port=8080
                """, catalog, null);
        assertThat(msgs).hasSize(1);
        assertThat(msgs.get(0)).contains("did you mean camel.rest.port?")
                .contains("port is an option of camel.rest, camel.server or camel.management");
    }

    @Test
    void proseAfterThePropertiesIsNamed() {
        List<String> msgs = SourceValidator.validateProperties("""
                camel.main.name=demo

                == How to run ==

                bash
                camel run demo.camel.yaml

                The route fires once and exits.
                """, catalog, null);
        assertThat(msgs).hasSize(3);
        assertThat(msgs.get(0)).startsWith("Line 3 is not a property (\"== How to run ==\")").contains("# comment");
        assertThat(msgs.get(1)).startsWith("Line 6 is not a property (\"camel run demo.camel.yaml\")");
        assertThat(msgs.get(2)).startsWith("Line 8 is not a property (\"The route fires once and exits.\")");
    }

    @Test
    void inventedMainKeyGetsTheOptionsThatStartWithTheSameWord() {
        List<String> msgs = SourceValidator.validateProperties("""
                camel.main.duration-style=seconds
                """, catalog, null);
        assertThat(msgs).hasSize(1);
        // since CAMEL-24706 the closest option is the camel.main.duration alias itself
        assertThat(msgs.get(0)).contains("duration-style").contains("did you mean camel.main.duration");
    }

    @Test
    void aLongExplanationIsReportedAsThreeLinesAndACount() {
        List<String> msgs = SourceValidator.validateProperties("""
                camel.main.name=demo

                **How to run:**
                1. Place all three files in the same directory
                2. Run from that directory
                **What this example does:**
                - Timer trigger fires every 5 seconds
                - Bean definition declares the processor
                """, catalog, null);
        assertThat(msgs).hasSize(4);
        assertThat(msgs.get(3)).startsWith("Line 6 and the lines after it: more text that is not a property");
    }

    @Test
    void aLogLevelUnderCamelMainPointsToLoggingLevel() {
        List<String> msgs = SourceValidator.validateProperties("""
                camel.main.loggingLevel=INFO
                camel.main.log-level=DEBUG
                """, catalog, null);
        assertThat(msgs).hasSize(2);
        assertThat(msgs.get(0)).contains("logging.level.root=INFO").doesNotContain("camel.debug");
        assertThat(msgs.get(1)).contains("logging.level.root=INFO");
    }

    @Test
    void aGroupNameFoldedIntoAMainOptionPointsToTheGroup() {
        List<String> msgs = SourceValidator.validateProperties("""
                camel.main.restComponent=undertow
                camel.main.rest-port=8080
                """, catalog, null);
        assertThat(msgs).hasSize(2);
        assertThat(msgs.get(0)).contains("did you mean camel.rest.component?").contains("camel.rest.* keys");
        assertThat(msgs.get(1)).contains("did you mean camel.rest.port?");
    }

    @Test
    void aRootLevelAboveInfoSaysTheRouteLogsAreHiddenToo() {
        List<String> msgs = SourceValidator.validateProperties("""
                logging.level.root=WARN
                logging.level.org.apache.camel=INFO
                """, catalog, null);
        assertThat(msgs).hasSize(1);
        assertThat(msgs.get(0)).startsWith("Line 1: logging.level.root=WARN also hides the route's own log steps");
    }

    @Test
    void anInventedDurationSwitchSaysThereIsNone() {
        List<String> msgs = SourceValidator.validateProperties("""
                camel.main.duration-strict-check=false
                camel.main.durationLoggingEnabled=true
                """, catalog, null);
        assertThat(msgs).hasSize(2);
        assertThat(msgs.get(0)).contains("there is no such switch").contains("remove the line");
        assertThat(msgs.get(1)).contains("there is no such switch");
    }

    @Test
    void anEnabledSwitchOnAGroupWithoutOneSaysSo() {
        List<String> msgs = SourceValidator.validateProperties("""
                camel.resilience4j.enabled=true
                """, catalog, null);
        assertThat(msgs).hasSize(1);
        assertThat(msgs.get(0)).contains("camel.resilience4j has no enabled switch").contains("bulkheadEnabled");
    }

    @Test
    void anEndpointOptionSetOnTheComponentSaysUri() {
        List<String> msgs = SourceValidator.validateProperties("""
                camel.component.timer.period=1000
                """, catalog, null);
        assertThat(msgs).hasSize(1);
        assertThat(msgs.get(0)).contains("Unknown option").contains("period is an endpoint option of timer")
                .contains("timer:name?period=...");
    }

    /**
     * CAMEL-26960: a key of a group Camel does not have, which camel-main drops without a word, with the key that was
     * meant.
     */
    @Test
    void aKeyOfAGroupCamelDoesNotHaveSaysWhichKeyWasMeant() {
        List<String> msgs = SourceValidator.validateProperties("""
                camel.tracing.enabled=true
                camel.profile=production
                camel.metrics-enabled=true
                camel.kafka.brokers=localhost:9092
                camel.mian.name=orders
                camel.opentelemtry.enabled=true
                """, catalog, null);
        assertThat(msgs).hasSize(6);
        assertThat(msgs.get(0)).isEqualTo("Line 1: tracing    Unknown option (camel.tracing is not a group of Camel"
                                          + " options; did you mean camel.trace.enabled?)");
        assertThat(msgs.get(1)).endsWith("did you mean camel.main.profile?)");
        assertThat(msgs.get(2)).endsWith("did you mean camel.metrics.enabled?)");
        assertThat(msgs.get(3)).endsWith("did you mean camel.component.kafka.brokers?)");
        assertThat(msgs.get(4)).endsWith("did you mean camel.main.name?)");
        assertThat(msgs.get(5)).endsWith("did you mean camel.opentelemetry.enabled?)");
    }

    @Test
    void aLogLevelOfACamelLoggingKeyPointsToLoggingLevel() {
        // CAMEL-26960: near no Camel key, so the near-key hints of a group Camel does not have say nothing
        List<String> msgs = SourceValidator.validateProperties("""
                camel.logging.level=INFO
                camel.log-level=DEBUG
                camel.logging.pattern=%d %m%n
                """, catalog, null);
        assertThat(msgs).hasSize(2);
        assertThat(msgs.get(0)).isEqualTo("Line 1: logging    Unknown option (camel.logging is not a group of Camel"
                                          + " options; the log level is set with logging.level.root=INFO, or"
                                          + " logging.level.<package>=DEBUG for one package)");
        assertThat(msgs.get(1)).startsWith("Line 2: log-level    Unknown option").contains("logging.level.root=INFO");
    }

    @Test
    void theKeysCamelReadsBesidesItsGroupsAndTheKeysOfTheUserAreLeftAlone() {
        assertThat(SourceValidator.validateProperties("""
                camel.beans.orderIds=#class:org.apache.camel.support.processor.idempotent.MemoryIdempotentRepository
                camel.variable.greeting=Hello
                camel.kamelet.my-source.period=5000
                camel.route-template[0].template-id=myTemplate
                camel.jbang.dependencies=org.example:orders:1.0
                camel.mcp.security.redaction.enabled=true
                camel.tui.theme=light
                camel.routeController.enabled=true
                camel.kubernetes-config.mount-path-secrets=/etc/camel/secrets/
                camel.threads.virtual.enabled=true
                camel.servlet.mapping.context-path=/api
                camel.kafka.topic.logs=otlp_logs
                camel.myapp.greeting=hello
                """, catalog, null)).isEmpty();
    }

    @Test
    void aSpringBootStarterOptionIsNotAnError() {
        String line = "camel.metrics.uriTagEnabled=true";
        assertThat(SourceValidator.validatePropertyLine(line, catalog, null, false)).contains("uriTagEnabled");
        assertThat(SourceValidator.validatePropertyLine(line, catalog, null, true)).isNull();
    }

    @Test
    void aSpringBootTypoInAnOriginalGroupIsStillAnError() {
        for (String line : List.of("camel.main.streamCachngEnabled=true", "camel.thread-pool.poolSiz=1",
                "camel.component.kafka.brokerz=localhost:9092", "camel.fault-tolerance.timeoutEnabledz=true")) {
            assertThat(SourceValidator.validatePropertyLine(line, catalog, null, true)).as(line).isNotNull();
        }
    }

    @Test
    void theReportAccountsForEveryLineAndHidesValues() {
        String content = "server.port=8080\ncamel.main.streamCachngEnabled=true\n# comment\n"
                         + "camel.main.name=demo\ncamel.metrics.uriTagEnabled=s3cr3t\n";
        SourceValidator.PropertiesReport r = SourceValidator.propertiesReport(content, catalog, null, true);
        assertThat(r.total()).isEqualTo(4);
        assertThat(r.valid()).isEqualTo(1);
        assertThat(r.errors()).isEqualTo(1);
        assertThat(r.unchecked()).isEqualTo(2);
        assertThat(r.notChecked()).containsExactly(
                "Line 1: server.port (not a Camel property)",
                "Line 5: camel.metrics.uriTagEnabled (Spring Boot starter option)");
        assertThat(String.join(" ", r.notChecked()) + r.notes()).doesNotContain("s3cr3t", "8080");
    }

    @Test
    void aKeyOfAnInventedGroupIsNotChecked() {
        SourceValidator.PropertiesReport r = SourceValidator.propertiesReport(
                "camel.invented.completely.unknown=foo\n", catalog, null, false);
        assertThat(r.valid()).isZero();
        assertThat(r.errors()).isZero();
        assertThat(r.notChecked())
                .containsExactly("Line 1: camel.invented.completely.unknown (not checked by the catalog)");
    }

    @Test
    void aDeprecatedOptionIsANote() {
        var deprecated = catalog.mainModel().getOptions().stream()
                .filter(o -> o.getName().startsWith("camel.main.") && o.isDeprecated() && "boolean".equals(o.getType()))
                .findFirst();
        assumeThat(deprecated).isPresent();
        String key = deprecated.get().getName();

        SourceValidator.PropertiesReport r
                = SourceValidator.propertiesReport(key + "=true", catalog, null, false);

        assertThat(r.notes()).containsExactly("Line 1: " + key + " is deprecated");
        assertThat(r.valid()).isEqualTo(1);
        assertThat(r.errors()).isZero();
    }

    /** The cases of the removed camel_configuration_validate tool (CAMEL-28346). */
    @Test
    void validLinesHaveNoMessage() {
        for (String line : List.of("camel.main.streamCachingEnabled=true",
                "camel.main.streamCachingEnabled={{myCacheEnabled}}",
                "camel.main.durationMaxSeconds={{myDurationSeconds}}",
                "camel.main.uuidGenerator={{myUuidGenerator}}",
                "camel.main.streamCachingEnabled=${my.cache.enabled}",
                "camel.server.port=9999",
                "camel.management.enabled=true",
                "camel.vault.aws.accessKey=AKIA1234",
                "camel.error-registry.enabled=true")) {
            assertThat(SourceValidator.validatePropertyLine(line, catalog, null, false)).as(line).isNull();
        }
    }

    @Test
    void invalidLinesHaveAMessage() {
        for (String line : List.of("camel.main.streamCachingEnabled=notabool", "camel.server.bindPort=9999",
                "camel.vault.aws.inventedOption=foo")) {
            assertThat(SourceValidator.validatePropertyLine(line, catalog, null, false)).as(line).isNotNull();
        }
        assertThat(SourceValidator.validatePropertyLine("camel.main.streamCachngEnabled=true", catalog, null, false))
                .contains("streamCachingEnabled");
    }

    /**
     * camel_validate_source takes the errors of a .properties file from the report, so the report must find the same
     * problems as validate, the lines of text that are not properties included.
     */
    @Test
    void theReportHasTheProblemsThatValidateFinds() {
        String content = "camel.main.name=demo\ncamel.main.streamCachngEnabled=true\ncamel.component.logger.level=INFO\n"
                         + "server.port=8080\nthis is an explanation\nand another one\nand a third\nand a fourth\n"
                         + "and a fifth\n";

        SourceValidator.PropertiesReport r = SourceValidator.propertiesReport(content, catalog, null, false);

        assertThat(r.problems()).isNotEmpty()
                .isEqualTo(SourceValidator.validate("application.properties", content, catalog, null, null, null,
                        false, false));
        assertThat(r.errors()).isEqualTo(7);
    }

    /** One pass: the catalog checks each line once, not once for the errors and again for the summary. */
    @Test
    void theReportAsksTheCatalogOncePerLine() {
        int[] calls = new int[1];
        CamelCatalog counting = new DefaultCamelCatalog() {
            @Override
            public ConfigurationPropertiesValidationResult validateConfigurationProperty(String line) {
                calls[0]++;
                return super.validateConfigurationProperty(line);
            }
        };

        SourceValidator.PropertiesReport r = SourceValidator.propertiesReport(
                "camel.main.name=demo\ncamel.main.streamCachingEnabled=true\nserver.port=8080\n", counting, null, false);

        assertThat(r.total()).isEqualTo(3);
        assertThat(calls[0]).isEqualTo(3);
    }

    /** A line whose only separator is escaped has no key to check: the report counts it, it does not fail. */
    @Test
    void aLineWithOnlyAnEscapedSeparatorIsNotChecked() {
        SourceValidator.PropertiesReport r
                = SourceValidator.propertiesReport("my\\=key\ncamel.main.name=demo\n", catalog, null, false);
        assertThat(r.valid()).isEqualTo(1);
        assertThat(r.notChecked()).hasSize(1);
        assertThat(r.notChecked().get(0)).startsWith("Line 1");
    }
}
