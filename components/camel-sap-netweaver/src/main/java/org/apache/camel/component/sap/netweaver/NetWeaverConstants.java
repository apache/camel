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
package org.apache.camel.component.sap.netweaver;

import org.apache.camel.Exchange;
import org.apache.camel.spi.Metadata;

public final class NetWeaverConstants {

    /**
     * The OData command to read: a resource path relative to the url of the endpoint, such as
     * FlightCollection(carrid='AA',connid='0017',fldate=datetime'2016-04-20T00%3A00%3A00'), optionally followed by a
     * query string with OData system query options such as $filter or $top. The producer appends it to the url and
     * sends an HTTP GET request; the message body is not sent.
     */
    @Metadata(description = """
            The OData command to read: a resource path relative to the url of the endpoint, such as
            FlightCollection(carrid='AA',connid='0017',fldate=datetime'2016-04-20T00%3A00%3A00'), optionally followed by a
            query string with OData system query options such as $filter or $top. The producer appends it to the url and
            sends an HTTP GET request; the message body is not sent.""",
              javaType = "String", required = true)
    public static final String COMMAND = "CamelNetWeaverCommand";
    /**
     * Not read from the message: the producer sets this header on its own HTTP request to the value of the
     * CamelNetWeaverCommand header, so that the command is appended to the path of the url.
     */
    @Metadata(description = "Not read from the message: the producer sets this header on its own HTTP request to the"
                            + " value of the CamelNetWeaverCommand header, so that the command is appended to the path of"
                            + " the url.",
              javaType = "String")
    public static final String HTTP_PATH = Exchange.HTTP_PATH;
    /**
     * Not read from the message: the producer sets this HTTP header on its own HTTP request to application/json when
     * the json option is true.
     */
    @Metadata(description = "Not read from the message: the producer sets this HTTP header on its own HTTP request to"
                            + " application/json when the json option is true.",
              javaType = "String")
    public static final String ACCEPT = "Accept";

    private NetWeaverConstants() {
    }
}
