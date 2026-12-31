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
package org.apache.camel.component.infinispan.cluster;

import java.util.UUID;

import org.apache.camel.support.cluster.AbstractCamelClusterService;
import org.apache.camel.util.ObjectHelper;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

public abstract class InfinispanClusterService extends AbstractCamelClusterService<InfinispanClusterView> {
    public static final String LEADER_KEY = "__camel_leader";

    private static final Logger LOG = LoggerFactory.getLogger(InfinispanClusterService.class);

    @Override
    protected void doInit() throws Exception {
        super.doInit();

        if (ObjectHelper.isEmpty(getId())) {
            // not the UUID generator of the CamelContext, as the simple one is a counter: the same id for each member
            setId(UUID.randomUUID().toString());
            LOG.info("The Infinispan cluster service has no id: this cluster member uses the generated id {}", getId());
        }
    }
}
