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
package org.apache.camel.component.mvel;

import org.apache.camel.spi.Metadata;

/**
 * Mvel constants
 */
public final class MvelConstants {

    /**
     * The URI of a template that the producer renders in place of the template of resourceUri, in the same form as
     * resourceUri. Only used when allowTemplateFromHeader is true. The producer removes the header and hands the
     * exchange to the mvel endpoint of that URI, with the same options as this endpoint, which renders the text of a
     * CamelMvelTemplate header instead if one is set.
     */
    @Metadata(description = "The URI of a template that the producer renders in place of the template of resourceUri, in the"
                            + " same form as resourceUri. Only used when allowTemplateFromHeader is true. The producer removes"
                            + " the header and hands the exchange to the mvel endpoint of that URI, with the same options as"
                            + " this endpoint, which renders the text of a CamelMvelTemplate header instead if one is set.",
              javaType = "String")
    public static final String MVEL_RESOURCE_URI = "CamelMvelResourceUri";
    /**
     * The text of an MVEL template that the producer renders in place of the template of resourceUri. Only used when
     * allowTemplateFromHeader is true. The producer compiles it on each exchange, as it is not cached, and removes the
     * header after reading it.
     */
    @Metadata(description = "The text of an MVEL template that the producer renders in place of the template of resourceUri."
                            + " Only used when allowTemplateFromHeader is true. The producer compiles it on each exchange, as it"
                            + " is not cached, and removes the header after reading it.",
              javaType = "String")
    public static final String MVEL_TEMPLATE = "CamelMvelTemplate";

    private MvelConstants() {
        // Utility class
    }
}
