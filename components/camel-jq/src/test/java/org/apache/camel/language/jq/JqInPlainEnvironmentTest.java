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
package org.apache.camel.language.jq;

import net.thisptr.jackson.jq.v2.core.Environment;
import net.thisptr.jackson.jq.v2.core.EnvironmentBuilder;
import net.thisptr.jackson.jq.v2.core.version.Versions;
import net.thisptr.jackson.jq.v2.json.impl.jackson3.Jackson3JsonProvider;
import org.apache.camel.BindToRegistry;
import org.apache.camel.builder.RouteBuilder;
import org.apache.camel.component.mock.MockEndpoint;
import org.junit.jupiter.api.Test;
import tools.jackson.databind.JsonNode;

/**
 * IN in an environment that Camel does not build, such as one from a CDI producer: the {@code ServiceLoader} lookup
 * brings it (CAMEL-28469).
 */
public class JqInPlainEnvironmentTest extends JqTestSupport {

    @BindToRegistry
    public Environment<JsonNode> plainEnvironment() {
        return EnvironmentBuilder.withDefaultLoaders(Jackson3JsonProvider.getInstance(), Versions.JQ_1_7).build();
    }

    @Override
    protected RouteBuilder createRouteBuilder() {
        return new RouteBuilder() {
            @Override
            public void configure() {
                from("direct:start")
                        .filter().jq(".country | IN(\"DK\", \"SE\")")
                        .to("mock:result");
            }
        };
    }

    @Test
    public void testIn() throws Exception {
        getMockEndpoint("mock:result").expectedBodiesReceived(node("country", "SE"));

        template.sendBody("direct:start", node("country", "US"));
        template.sendBody("direct:start", node("country", "SE"));

        MockEndpoint.assertIsSatisfied(context);
    }
}
