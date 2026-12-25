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
package org.apache.camel.component.quartz;

import org.apache.camel.test.junit6.CamelTestSupport;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * The endpoint option prefixJobNameWithEndpointId applies to that endpoint only, and the component option is the
 * default of the endpoints.
 */
public class QuartzPrefixJobNameWithEndpointIdTest extends CamelTestSupport {

    @Test
    public void testEndpointOptionDoesNotChangeComponent() throws Exception {
        QuartzEndpoint prefixed
                = context.getEndpoint("quartz://myGroup/first?prefixJobNameWithEndpointId=true", QuartzEndpoint.class);
        QuartzEndpoint other = context.getEndpoint("quartz://myGroup/second", QuartzEndpoint.class);

        assertEquals(prefixed.getId() + "_first", prefixed.getTriggerKey().getName());
        assertTrue(prefixed.isPrefixJobNameWithEndpointId());
        assertEquals("second", other.getTriggerKey().getName());
        assertFalse(other.isPrefixJobNameWithEndpointId());
        assertFalse(context.getComponent("quartz", QuartzComponent.class).isPrefixJobNameWithEndpointId());
    }

    @Test
    public void testComponentOptionIsDefault() throws Exception {
        QuartzComponent quartz = context.getComponent("quartz", QuartzComponent.class);
        quartz.setPrefixJobNameWithEndpointId(true);

        QuartzEndpoint prefixed = context.getEndpoint("quartz://myGroup/third", QuartzEndpoint.class);
        QuartzEndpoint notPrefixed
                = context.getEndpoint("quartz://myGroup/fourth?prefixJobNameWithEndpointId=false", QuartzEndpoint.class);
        QuartzEndpoint prefixedAgain = context.getEndpoint("quartz://myGroup/fifth", QuartzEndpoint.class);

        assertEquals(prefixed.getId() + "_third", prefixed.getTriggerKey().getName());
        assertTrue(prefixed.isPrefixJobNameWithEndpointId());
        assertEquals("fourth", notPrefixed.getTriggerKey().getName());
        assertFalse(notPrefixed.isPrefixJobNameWithEndpointId());
        assertEquals(prefixedAgain.getId() + "_fifth", prefixedAgain.getTriggerKey().getName());
        assertTrue(quartz.isPrefixJobNameWithEndpointId());
    }
}
