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
package org.apache.camel.component.iggy;

import java.util.UUID;

import org.apache.camel.builder.RouteBuilder;
import org.apache.camel.support.jsse.SSLContextParameters;
import org.apache.camel.test.junit6.CamelTestSupport;
import org.apache.camel.util.ObjectHelper;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * The Iggy Java client has no option for the TLS settings of an SSLContextParameters, so sslContextParameters fails the
 * endpoint at start. No Iggy server is needed: the endpoint fails before a client is created.
 */
public class IggySslContextParametersNotSupportedTest extends CamelTestSupport {

    private static final String OPTIONS = "streamName=stream&autoCreateStream=false&autoCreateTopic=false";

    @Test
    public void producerWithSslContextParametersFailsToStart() {
        context.getRegistry().bind("ssl", new SSLContextParameters());

        assertRouteFailsToStart(new RouteBuilder() {
            @Override
            public void configure() {
                from("direct:" + UUID.randomUUID()).to("iggy:topic?sslContextParameters=#ssl&" + OPTIONS);
            }
        });
    }

    @Test
    public void consumerWithSslContextParametersFailsToStart() {
        context.getRegistry().bind("ssl", new SSLContextParameters());

        assertRouteFailsToStart(new RouteBuilder() {
            @Override
            public void configure() {
                from("iggy:topic?sslContextParameters=#ssl&consumerGroupName=group&" + OPTIONS).to("mock:result");
            }
        });
    }

    @Test
    public void componentSslContextParametersFailsToStart() {
        context.getComponent("iggy", IggyComponent.class).getConfiguration()
                .setSslContextParameters(new SSLContextParameters());

        assertRouteFailsToStart(new RouteBuilder() {
            @Override
            public void configure() {
                from("direct:" + UUID.randomUUID()).to("iggy:topic?" + OPTIONS);
            }
        });
    }

    @Test
    public void globalSslContextParametersFailsToStart() {
        context.setSSLContextParameters(new SSLContextParameters());
        context.getComponent("iggy", IggyComponent.class).setUseGlobalSslContextParameters(true);

        assertRouteFailsToStart(new RouteBuilder() {
            @Override
            public void configure() {
                from("direct:" + UUID.randomUUID()).to("iggy:topic?" + OPTIONS);
            }
        });
    }

    @Test
    public void globalSslContextParametersNotUsedByDefault() {
        context.setSSLContextParameters(new SSLContextParameters());

        IggyEndpoint endpoint = context.getEndpoint("iggy:topic?" + OPTIONS, IggyEndpoint.class);

        assertTrue(endpoint.isStarted());
        assertNull(endpoint.getConfiguration().getSslContextParameters());
    }

    @Test
    public void endpointWithTlsEnabledStarts() {
        IggyEndpoint endpoint = context.getEndpoint(
                "iggy:topic?tlsEnabled=true&tlsCertificatePath=/path/to/cert.pem&" + OPTIONS, IggyEndpoint.class);

        assertTrue(endpoint.isStarted());
    }

    private void assertRouteFailsToStart(RouteBuilder routeBuilder) {
        Exception e = assertThrows(Exception.class, () -> context.addRoutes(routeBuilder));
        IllegalArgumentException cause = ObjectHelper.getException(IllegalArgumentException.class, e);
        assertNotNull(cause, "IllegalArgumentException expected as cause of " + e);
        assertTrue(cause.getMessage().contains("cannot be applied"), cause.getMessage());
        assertTrue(cause.getMessage().contains("tlsCertificatePath"), cause.getMessage());
    }
}
