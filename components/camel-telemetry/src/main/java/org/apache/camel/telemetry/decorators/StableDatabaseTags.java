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
package org.apache.camel.telemetry.decorators;

import org.apache.camel.Endpoint;
import org.apache.camel.Exchange;
import org.apache.camel.telemetry.Span;
import org.apache.camel.util.ObjectHelper;

/**
 * What the decorators of the databases share to set the tags of the stable
 * <a href="https://opentelemetry.io/docs/specs/semconv/db/">OpenTelemetry semantic conventions for databases</a>.
 */
final class StableDatabaseTags {

    private StableDatabaseTags() {
    }

    /**
     * Whether the producer performs one of these operations. As in the components, the case of the name does not
     * matter.
     *
     * @param header the header that replaces the <tt>operation</tt> option of the endpoint
     */
    static boolean isOperation(Exchange exchange, String header, Endpoint endpoint, String... operations) {
        String operation = getHeaderOrOption(exchange, header, endpoint, "operation");
        if (operation != null) {
            for (String name : operations) {
                if (name.equalsIgnoreCase(operation.trim())) {
                    return true;
                }
            }
        }
        return false;
    }

    /**
     * The value of the header, or the one of the option of the endpoint when there is no such header.
     */
    static String getHeaderOrOption(Exchange exchange, String header, Endpoint endpoint, String option) {
        String answer = exchange.getIn().getHeader(header, String.class);
        return answer != null ? answer : getOption(endpoint, option);
    }

    static String getOption(Endpoint endpoint, String option) {
        Object answer = AbstractSpanDecorator.getOption(endpoint, option);
        return answer != null ? answer.toString() : null;
    }

    static void setTag(Span span, String key, String value) {
        if (ObjectHelper.isNotEmpty(value)) {
            span.setTag(key, value);
        }
    }

}
