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
package org.apache.camel.component.browse;

import java.util.Map;

import org.apache.camel.Endpoint;
import org.apache.camel.spi.Metadata;
import org.apache.camel.spi.annotations.Component;
import org.apache.camel.support.DefaultComponent;

@Component("browse")
public class BrowseComponent extends DefaultComponent {

    @Metadata(label = "advanced",
              description = "The maximum number of messages that each endpoint keeps in memory for browsing, for the"
                            + " endpoints that do not set their own browseLimit. When a new message goes over the limit, the"
                            + " oldest message is removed from the list. Use 0 for no limit.")
    private int browseLimit;

    public BrowseComponent() {
    }

    @Override
    protected Endpoint createEndpoint(String uri, String remaining, Map<String, Object> parameters) throws Exception {
        BrowseEndpoint endpoint = new BrowseEndpoint(uri, this);
        endpoint.setName(remaining);
        endpoint.setBrowseLimit(browseLimit);
        setProperties(endpoint, parameters);
        return endpoint;
    }

    public int getBrowseLimit() {
        return browseLimit;
    }

    /**
     * The maximum number of messages that each endpoint keeps in memory for browsing, for the endpoints that do not set
     * their own browseLimit. When a new message goes over the limit, the oldest message is removed from the list. Use 0
     * for no limit.
     */
    public void setBrowseLimit(int browseLimit) {
        this.browseLimit = browseLimit;
    }
}
