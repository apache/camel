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
package org.apache.camel.component.lucene;

import java.net.URI;
import java.util.Map;

import org.apache.camel.CamelContext;
import org.apache.camel.Endpoint;
import org.apache.camel.spi.Metadata;
import org.apache.camel.spi.annotations.Component;
import org.apache.camel.support.DefaultComponent;

@Component("lucene")
public class LuceneComponent extends DefaultComponent {

    @Metadata(label = "advanced",
              description = "A shared configuration that each endpoint starts from. The endpoint sets all its options"
                            + " from its URI (an option missing in the URI gets its default), so the values set here are"
                            + " not used.")
    private LuceneConfiguration config;

    public LuceneComponent() {
        config = new LuceneConfiguration();
    }

    public LuceneComponent(CamelContext context) {
        super(context);
        config = new LuceneConfiguration();
    }

    @Override
    protected Endpoint createEndpoint(String uri, String remaining, Map<String, Object> parameters)
            throws Exception {
        // each endpoint parses its URI into its own copy, as the component configuration is shared
        LuceneConfiguration endpointConfig = config.copy();
        endpointConfig.parseURI(new URI(uri), parameters, this);
        LuceneEndpoint luceneEndpoint = new LuceneEndpoint(uri, this, endpointConfig);
        setProperties(luceneEndpoint, parameters);
        return luceneEndpoint;
    }

    public LuceneConfiguration getConfig() {
        return config;
    }

    /**
     * A shared configuration that each endpoint starts from. The endpoint sets all its options from its URI (an option
     * missing in the URI gets its default), so the values set here are not used.
     */
    public void setConfig(LuceneConfiguration config) {
        this.config = config;
    }
}
