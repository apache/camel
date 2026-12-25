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
package org.apache.camel.component.github2.consumer;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.List;
import java.util.Queue;

import org.apache.camel.Exchange;
import org.apache.camel.Processor;
import org.apache.camel.component.github2.GitHub2Endpoint;
import org.kohsuke.github.GHTag;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

public class TagConsumer extends AbstractGitHub2Consumer {

    private static final Logger LOG = LoggerFactory.getLogger(TagConsumer.class);

    private final List<String> tagNames = new ArrayList<>();

    public TagConsumer(GitHub2Endpoint endpoint, Processor processor) {
        super(endpoint, processor);
    }

    @Override
    protected void doStart() throws Exception {
        // start from clean, and index before super.doStart() starts the scheduler, so no poll runs before the index
        tagNames.clear();
        if (!getEndpoint().isStartFromBeginning()) {
            LOG.info("GitHub TagConsumer: Indexing current tags...");
            for (GHTag tag : getRepository().listTags()) {
                tagNames.add(tag.getName());
            }
        }
        super.doStart();
    }

    @Override
    protected int poll() throws Exception {
        // In the end, we want tags oldest to newest
        ArrayDeque<GHTag> newTags = new ArrayDeque<>();
        for (GHTag tag : getRepository().listTags()) {
            if (!tagNames.contains(tag.getName())) {
                newTags.push(tag);
            }
        }

        Queue<Object> exchanges = new ArrayDeque<>();
        while (!newTags.isEmpty()) {
            GHTag newTag = newTags.pop();
            Exchange e = createExchange(true);
            e.getIn().setBody(newTag);
            exchanges.add(e);
        }
        return processBatch(exchanges);
    }

    @Override
    protected void onRouting(Exchange exchange) {
        tagNames.add(exchange.getIn().getBody(GHTag.class).getName());
    }
}
