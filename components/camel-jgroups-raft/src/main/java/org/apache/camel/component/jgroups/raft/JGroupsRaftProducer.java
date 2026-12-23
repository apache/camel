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
package org.apache.camel.component.jgroups.raft;

import java.util.concurrent.TimeUnit;

import org.apache.camel.Exchange;
import org.apache.camel.support.DefaultProducer;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * Call setX methods on JGroups-raft cluster RaftHandle ({@code org.jgroups.raft.RaftHandle}).
 */
public class JGroupsRaftProducer extends DefaultProducer {

    private static final Logger LOG = LoggerFactory.getLogger(JGroupsRaftProducer.class);

    // Producer settings
    private final JGroupsRaftEndpoint endpoint;
    // whether this producer connected the handle, so that a producer that never started does not disconnect it
    private volatile boolean connected;

    // Constructor
    public JGroupsRaftProducer(JGroupsRaftEndpoint endpoint) {
        super(endpoint);

        this.endpoint = endpoint;
    }

    // Life cycle callbacks
    @Override
    protected void doStart() throws Exception {
        super.doStart();
        endpoint.connect();
        connected = true;
    }

    @Override
    protected void doStop() throws Exception {
        if (connected) {
            connected = false;
            endpoint.disconnect();
        }
        super.doStop();
    }

    // Processing logic
    @Override
    public void process(Exchange exchange) throws Exception {
        //TODO: implement possibility to call CompletableFuture<byte[]> setAsync(byte[] buf, int offset, int length);
        // a body that does not convert to bytes (such as a Map or a POJO) fails, instead of setting nothing
        byte[] body = exchange.getIn().getBody() != null ? exchange.getIn().getMandatoryBody(byte[].class) : null;

        Integer setOffset = exchange.getIn().getHeader(JGroupsRaftConstants.HEADER_JGROUPSRAFT_SET_OFFSET, Integer.class);
        Integer setLength = exchange.getIn().getHeader(JGroupsRaftConstants.HEADER_JGROUPSRAFT_SET_LENGTH, Integer.class);
        Long setTimeout = exchange.getIn().getHeader(JGroupsRaftConstants.HEADER_JGROUPSRAFT_SET_TIMEOUT, Long.class);
        TimeUnit setTimeUnit = exchange.getIn().getHeader(JGroupsRaftConstants.HEADER_JGROUPSRAFT_SET_TIMEUNIT, TimeUnit.class);

        if (body != null) {
            // the offset and the length are used together, else the whole body is set
            int offset = 0;
            int length = body.length;
            if (setOffset != null && setLength != null) {
                offset = setOffset;
                length = setLength;
            }
            byte[] result;
            // the timeout and the time unit are used together, also without the offset and the length
            if (setTimeout != null && setTimeUnit != null) {
                LOG.debug("Calling set(byte[] {}, int {}, int {}, long {}, TimeUnit {}) method on raftHandle.", body, offset,
                        length, setTimeout, setTimeUnit);
                result = endpoint.getResolvedRaftHandle().set(body, offset, length, setTimeout, setTimeUnit);
            } else {
                LOG.debug("Calling set(byte[] {}, int {}, int {}) method on raftHandle.", body, offset, length);
                result = endpoint.getResolvedRaftHandle().set(body, offset, length);
            }
            endpoint.populateJGroupsRaftHeaders(exchange);
            exchange.getIn().setBody(result);
        } else {
            LOG.debug("Body is null, cannot call set method on raftHandle.");
        }
    }

}
