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
package org.apache.camel.component.mllp;

import org.apache.camel.test.junit6.CamelTestSupport;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

public class MllpConfigurationCopyTest extends CamelTestSupport {

    @Test
    public void copyCarriesLenientBindAndBufferSizes() {
        MllpConfiguration source = new MllpConfiguration();
        source.setLenientBind(true);
        source.setMinBufferSize(4096);
        source.setMaxBufferSize(8192);

        MllpConfiguration target = new MllpConfiguration();
        MllpConfiguration.copy(source, target);

        assertTrue(target.isLenientBind());
        assertEquals(4096, target.getMinBufferSize());
        assertEquals(8192, target.getMaxBufferSize());
    }

    @Test
    public void componentConfigurationReachesEndpoint() {
        MllpComponent component = context.getComponent("mllp", MllpComponent.class);
        MllpConfiguration configuration = new MllpConfiguration();
        configuration.setLenientBind(true);
        configuration.setMinBufferSize(4096);
        configuration.setMaxBufferSize(8192);
        configuration.setCharsetName("UTF-8");
        component.setConfiguration(configuration);

        MllpEndpoint endpoint = context.getEndpoint("mllp:localhost:8888", MllpEndpoint.class);

        assertTrue(endpoint.getConfiguration().isLenientBind());
        assertEquals(4096, endpoint.getConfiguration().getMinBufferSize());
        assertEquals(8192, endpoint.getConfiguration().getMaxBufferSize());
        assertEquals("UTF-8", endpoint.getConfiguration().getCharsetName());
    }

    @Test
    public void defaultCharsetAppliesWhenComponentSetsNone() {
        MllpEndpoint endpoint = context.getEndpoint("mllp:localhost:8889", MllpEndpoint.class);

        assertEquals("ISO_8859_1", endpoint.getConfiguration().getCharsetName());
    }

    @Test
    public void uriCharsetNameWinsOverComponent() {
        MllpComponent component = context.getComponent("mllp", MllpComponent.class);
        MllpConfiguration configuration = new MllpConfiguration();
        configuration.setCharsetName("UTF-8");
        component.setConfiguration(configuration);

        MllpEndpoint endpoint = context.getEndpoint("mllp:localhost:8890?charsetName=UTF-16", MllpEndpoint.class);

        assertEquals("UTF-16", endpoint.getConfiguration().getCharsetName());
    }
}
