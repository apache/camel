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
package org.apache.camel.component.slack;

import java.util.Set;

import org.apache.camel.ResolveEndpointFailedException;
import org.apache.camel.spi.EndpointUriFactory;
import org.apache.camel.test.junit6.CamelTestSupport;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;

public class SlackEndpointOptionsTest extends CamelTestSupport {

    @Test
    public void testMaxResultsIsANumber() {
        SlackEndpoint endpoint = context.getEndpoint("slack:general?maxResults=50", SlackEndpoint.class);
        assertEquals(50, endpoint.getMaxResults());

        assertEquals(10, context.getEndpoint("slack:random", SlackEndpoint.class).getMaxResults());
    }

    @Test
    public void testMaxResultsThatIsNotANumberFailsTheEndpoint() {
        // and not every poll of the consumer
        assertThrows(ResolveEndpointFailedException.class, () -> context.getEndpoint("slack:general?maxResults=ten"));
    }

    @Test
    public void testUsernameIsNotSecret() {
        EndpointUriFactory factory = context.getCamelContextExtension().getEndpointUriFactory("slack");
        Set<String> secrets = factory.secretPropertyNames();

        // the display name of the author of the messages
        assertFalse(secrets.contains("username"), secrets.toString());
    }
}
