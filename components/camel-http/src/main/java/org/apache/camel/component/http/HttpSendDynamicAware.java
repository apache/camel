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
package org.apache.camel.component.http;

import java.util.Map;
import java.util.Set;

import org.apache.camel.Exchange;
import org.apache.camel.spi.annotations.SendDynamic;

@SendDynamic("http,https")
public class HttpSendDynamicAware extends org.apache.camel.http.base.HttpSendDynamicAware {

    // options of the consumers of the other HTTP components: HttpComponent reads and ignores them,
    // and they are not in the catalog of this producer only component
    private static final Set<String> IGNORED_OPTIONS = Set.of("httpBinding", "httpMethodRestrict", "muteException");

    @Override
    public Map<String, Object> endpointLenientProperties(Exchange exchange, String uri) throws Exception {
        Map<String, Object> properties = super.endpointLenientProperties(exchange, uri);
        if (properties != null && !properties.isEmpty()) {
            // must not be sent to the server as query parameters
            properties.keySet().removeAll(IGNORED_OPTIONS);
        }
        return properties;
    }

}
