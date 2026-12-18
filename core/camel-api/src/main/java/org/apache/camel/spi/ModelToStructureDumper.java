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
package org.apache.camel.spi;

import java.util.List;
import java.util.Map;

import org.apache.camel.CamelContext;

/**
 * SPI for dumping model definitions into textual structure
 *
 * @since 4.16
 */
public interface ModelToStructureDumper {

    /**
     * Service factory key.
     */
    String FACTORY = "modelstructure-dumper";

    /**
     * Dumps the route (structure only) with source code lines
     *
     * @param  context the CamelContext
     * @param  routeId the route id
     * @param  brief   whether to include fewer details (brief mode)
     * @return         the output in textual structure
     */
    List<ModelDumpLine> dumpStructure(CamelContext context, String routeId, boolean brief) throws Exception;

    /**
     * The error handler of the route, as configured: its type (deadLetterChannel, defaultErrorHandler, noErrorHandler,
     * jtaTransactionErrorHandler, springTransactionErrorHandler or ref), the dead letter uri, the bean it refers to,
     * and the redelivery options that are set, as written.
     *
     * @param  context the CamelContext
     * @param  routeId the route id
     * @return         the error handler, or null when not known
     * @since          4.25
     */
    default Map<String, String> dumpErrorHandler(CamelContext context, String routeId) {
        return null;
    }

    /**
     * Whether the error handler is more than the default one without redelivery: a text view shows its line only then,
     * so a route that sets none gets no line.
     *
     * @since 4.25
     */
    static boolean isErrorHandlerConfigured(Map<String, ?> errorHandler) {
        return errorHandler != null && errorHandler.get("type") != null
                && (!"defaultErrorHandler".equals(String.valueOf(errorHandler.get("type"))) || errorHandler.size() > 1);
    }

    /**
     * The error handler as a line of text, such as {@code dead letter channel to file:failed, 5 redeliveries, 500 ms
     * apart}, from what {@link #dumpErrorHandler(CamelContext, String)} returns.
     *
     * @since 4.25
     */
    static String errorHandlerText(Map<String, ?> errorHandler) {
        if (errorHandler == null || errorHandler.get("type") == null) {
            return null;
        }
        String type = String.valueOf(errorHandler.get("type"));
        StringBuilder sb = new StringBuilder();
        switch (type) {
            case "noErrorHandler" -> sb.append("no error handler: a failure goes back to the caller");
            case "deadLetterChannel" -> sb.append("dead letter channel to ").append(errorHandler.get("deadLetterUri"));
            case "defaultErrorHandler" -> sb.append("default error handler");
            case "ref" -> sb.append("error handler ").append(errorHandler.get("ref"));
            default -> sb.append(type);
        }
        Object redeliveries = errorHandler.get("maximumRedeliveries");
        if (redeliveries != null) {
            sb.append(", ").append(redeliveries)
                    .append("1".equals(String.valueOf(redeliveries)) ? " redelivery" : " redeliveries");
            Object delay = errorHandler.get("redeliveryDelay");
            if (delay != null) {
                sb.append(" ").append(delay).append(String.valueOf(delay).matches("\\d+") ? " ms" : "").append(" apart");
            }
            if ("true".equals(String.valueOf(errorHandler.get("useExponentialBackOff")))) {
                sb.append(", with exponential back off");
            }
        } else if (!"noErrorHandler".equals(type) && errorHandler.get("redeliveryPolicyRef") == null) {
            sb.append(", no redelivery");
        }
        if (errorHandler.get("redeliveryPolicyRef") != null) {
            sb.append(", redelivery policy ").append(errorHandler.get("redeliveryPolicyRef"));
        }
        return sb.toString();
    }

}
