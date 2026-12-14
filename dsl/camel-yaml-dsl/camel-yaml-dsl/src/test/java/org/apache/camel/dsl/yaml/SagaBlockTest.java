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

import org.apache.camel.Exchange;
import org.apache.camel.component.mock.MockEndpoint;
import org.apache.camel.dsl.yaml.support.YamlTestSupport;
import org.apache.camel.saga.InMemorySagaService;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * Since Camel 4.25 a saga only covers its nested steps. In YAML, a saga without steps takes the steps after it (flow
 * mode, as in the Java DSL), so it still covers them, while the steps after a saga with steps run outside the saga.
 */
class SagaBlockTest extends YamlTestSupport {

    @Test
    void sagaWithoutStepsTakesTheStepsAfterIt() throws Exception {
        context.addService(new InMemorySagaService());
        loadRoutes("""
                - route:
                    from:
                      uri: direct:start
                      steps:
                        - saga:
                            compensation: mock:compensate
                        - to: mock:after
                        - throwException:
                            exceptionType: java.lang.IllegalStateException
                            message: after
                """);
        context.start();

        MockEndpoint compensate = withMock("mock:compensate", m -> m.expectedMessageCount(1));
        MockEndpoint after = withMock("mock:after", m -> m.expectedMessageCount(1));

        assertThatThrownBy(() -> withTemplate(t -> t.to("direct:start").withBody("x").request()))
                .hasStackTraceContaining("after");

        // the steps after the saga are its steps, so the failure compensates the saga, as before Camel 4.25
        MockEndpoint.assertIsSatisfied(compensate, after);
        assertThat(after.getReceivedExchanges().get(0).getMessage().getHeader(Exchange.SAGA_LONG_RUNNING_ACTION)).isNotNull();
    }

    @Test
    void stepsAfterTheSagaBlockRunOutsideTheSaga() throws Exception {
        context.addService(new InMemorySagaService());
        loadRoutes("""
                - route:
                    from:
                      uri: direct:start
                      steps:
                        - saga:
                            compensation: mock:compensate
                            completion: mock:complete
                            steps:
                              - to: mock:inside
                        - to: mock:after
                """);
        context.start();

        MockEndpoint complete = withMock("mock:complete", m -> m.expectedMessageCount(1));
        MockEndpoint compensate = withMock("mock:compensate", m -> m.expectedMessageCount(0));
        MockEndpoint inside = withMock("mock:inside", m -> m.expectedMessageCount(1));
        MockEndpoint after = withMock("mock:after", m -> m.expectedMessageCount(1));

        withTemplate(t -> t.to("direct:start").withBody("x").send());

        MockEndpoint.assertIsSatisfied(complete, compensate, inside, after);
        assertThat(inside.getReceivedExchanges().get(0).getMessage().getHeader(Exchange.SAGA_LONG_RUNNING_ACTION)).isNotNull();
        assertThat(after.getReceivedExchanges().get(0).getMessage().getHeader(Exchange.SAGA_LONG_RUNNING_ACTION)).isNull();
    }
}
