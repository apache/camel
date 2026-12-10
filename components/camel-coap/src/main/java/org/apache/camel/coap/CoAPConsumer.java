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
package org.apache.camel.coap;

import java.util.ArrayList;
import java.util.Iterator;
import java.util.List;

import org.apache.camel.Processor;
import org.apache.camel.support.DefaultConsumer;
import org.eclipse.californium.core.server.resources.Resource;

/**
 * The CoAP consumer.
 */
public class CoAPConsumer extends DefaultConsumer {
    private final CoAPEndpoint endpoint;
    // the resources that route the requests to this consumer, and the root of the server they belong to
    private final List<CamelCoapResource> resources = new ArrayList<>();
    private Resource root;

    public CoAPConsumer(final CoAPEndpoint endpoint, final Processor processor) {
        super(endpoint, processor);
        this.endpoint = endpoint;
    }

    public CoAPEndpoint getCoapEndpoint() {
        return endpoint;
    }

    @Override
    protected void doStart() throws Exception {
        super.doStart();
        Resource cr = endpoint.getCoapServer().getRoot();
        if (cr == root && !resources.isEmpty()) {
            // started again after a stop (by a route policy or JMX): route the requests to this consumer again
            for (CamelCoapResource resource : resources) {
                resource.addConsumer(this);
            }
            return;
        }
        resources.clear();
        root = cr;
        Iterator<String> pathSegmentIterator = endpoint.getPathSegmentsFromURI().iterator();
        while (pathSegmentIterator.hasNext()) {
            String pathSegment = pathSegmentIterator.next();
            Resource child = cr.getChild(pathSegment);
            if (child == null) {
                child = new CamelCoapResource(pathSegment, this);
                ((CamelCoapResource) child).setObservable(endpoint.isObservable());
                resources.add((CamelCoapResource) child);
                cr.add(child);
                cr = child;
            } else if (!pathSegmentIterator.hasNext()) {
                ((CamelCoapResource) child).addConsumer(this);
                resources.add((CamelCoapResource) child);
            } else {
                cr = child;
            }
        }
    }

    @Override
    protected void doStop() throws Exception {
        // a stopped consumer no longer gets the requests: the server answers 4.04 (Not Found) for its path, unless
        // another consumer took it
        for (CamelCoapResource resource : resources) {
            resource.removeConsumer(this);
        }
        super.doStop();
    }
}
