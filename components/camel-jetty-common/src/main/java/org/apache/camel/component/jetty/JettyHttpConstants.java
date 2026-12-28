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
package org.apache.camel.component.jetty;

import org.apache.camel.Exchange;
import org.apache.camel.spi.Metadata;

public final class JettyHttpConstants {

    /**
     * The path of the endpoint that received the request, for example /myapp for jetty:http://0.0.0.0:8080/myapp.
     */
    @Metadata(description = "The path of the endpoint that received the request, for example /myapp for"
                            + " jetty:http://0.0.0.0:8080/myapp.",
              javaType = "String")
    public static final String SERVLET_CONTEXT_PATH = "CamelServletContextPath";
    /**
     * The path of the request without the path of the endpoint (CamelServletContextPath), as received (not
     * URL-decoded), for example /orders/1 for a request to /myapp/orders/1 on the endpoint
     * jetty:http://0.0.0.0:8080/myapp?matchOnUriPrefix=true.
     */
    @Metadata(description = "The path of the request without the path of the endpoint (CamelServletContextPath), as received"
                            + " (not URL-decoded), for example /orders/1 for a request to /myapp/orders/1 on the endpoint"
                            + " jetty:http://0.0.0.0:8080/myapp?matchOnUriPrefix=true.",
              javaType = "String")
    public static final String HTTP_PATH = Exchange.HTTP_PATH;
    /**
     * The number of attachments that a multipart/form-data request is bound to.
     */
    @Metadata(description = "The number of attachments that a multipart/form-data request is bound to.", javaType = "Integer")
    public static final String ATTACHMENTS_SIZE = Exchange.ATTACHMENTS_SIZE;

    private JettyHttpConstants() {
    }
}
